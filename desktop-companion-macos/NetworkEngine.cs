using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace GlyphixDesktopCompanion
{
    public class NetworkEngine : IDisposable
    {
        public const int UdpPort = 12347;
        public const int DiscoveryPort = 12348;

        private UdpClient? _listener;
        private CancellationTokenSource? _listenerCts;

        private UdpClient? _discoveryResponder;
        private CancellationTokenSource? _responderCts;

        private readonly object _senderLock = new();
        private UdpClient? _sender;
        private IPEndPoint? _senderTarget;
        private long _packetsSent;
        private long _lastSendErrorLogTicks;
        private long _lastSendStatLogTicks;

        public Action<byte[], int, IPEndPoint>? OnAudioDataReceived;
        public Action<string>? OnLog;

        public string LocalIP => GetLocalIPAddress();

        public static string GetLocalIPAddress()
        {
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces().OrderByDescending(n =>
                    n.GetIPProperties().GatewayAddresses.Any(g => LocalPcmPolicy.IsPrivateAddress(g.Address))))
                {
                    if (ni.OperationalStatus != OperationalStatus.Up ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Loopback)
                        continue;

                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (LocalPcmPolicy.IsPrivateAddress(ua.Address) &&
                            !IPAddress.IsLoopback(ua.Address))
                            return ua.Address.ToString();
                    }
                }
            }
            catch { }

            return "127.0.0.1";
        }

        private static HashSet<string> GetAllLocalIPv4Addresses()
        {
            var set = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "127.0.0.1", "0.0.0.0" };
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork)
                            set.Add(ua.Address.ToString());
                    }
                }
            }
            catch { }
            return set;
        }

        public static bool TryParseEndpoint(string rawInput, out string host, out int port) =>
            LocalPcmPolicy.TryParseEndpoint(rawInput, UdpPort, out host, out port);

        public bool StartListener(string? listenAddress = null, int port = UdpPort)
        {
            StopListener();
            try
            {
                if (!LocalPcmPolicy.TryParsePrivateAddress(listenAddress ?? LocalIP, out var local) ||
                    (listenAddress == null && IPAddress.IsLoopback(local)) || port is < 1 or > 65535)
                    return false;
                var client = new UdpClient(AddressFamily.InterNetwork);
                _listener = client;
                client.Client.ReceiveBufferSize = 256 * 1024;
                client.Client.Bind(new IPEndPoint(local, port));
                _listenerCts = new CancellationTokenSource();
                var token = _listenerCts.Token;

                Task.Run(async () =>
                {
                    var sourcePin = new LocalPcmSourcePin();
                    OnLog?.Invoke($"Private LAN listener on UDP port {port}. Waiting for first valid stream...");
                    while (!token.IsCancellationRequested)
                    {
                        try
                        {
                            var result = await client.ReceiveAsync(token);
                            if (!token.IsCancellationRequested && ReferenceEquals(_listener, client) &&
                                sourcePin.Accept(result.RemoteEndPoint, result.Buffer.Length))
                                OnAudioDataReceived?.Invoke(result.Buffer, result.Buffer.Length, result.RemoteEndPoint);
                        }
                        catch (OperationCanceledException) { break; }
                        catch (ObjectDisposedException) { break; }
                        catch (Exception ex)
                        {
                            if (!token.IsCancellationRequested)
                            {
                                OnLog?.Invoke($"Listener error: {ex.Message}");
                                try { await Task.Delay(50, token); } catch { break; }
                            }
                        }
                    }
                }, token);

                return true;
            }
            catch (Exception ex)
            {
                OnLog?.Invoke($"Failed to open UDP port {UdpPort}: {ex.Message}");
                StopListener();
                return false;
            }
        }

        public void StopListener()
        {
            try { _listenerCts?.Cancel(); } catch { }
            try { _listener?.Close(); } catch { }
            try { _listener?.Dispose(); } catch { }
            _listener = null;
            _listenerCts?.Dispose();
            _listenerCts = null;
        }

        public bool StartSender(string host, int port = UdpPort, bool allowLoopbackForTest = false)
        {
            StopSender();
            UdpClient? pendingClient = null;
            try
            {
                if (!LocalPcmPolicy.TryParsePrivateAddress(host, out var ip) ||
                    (IPAddress.IsLoopback(ip) && !allowLoopbackForTest) || port is < 1 or > 65535)
                    return false;

                var client = new UdpClient(AddressFamily.InterNetwork);
                pendingClient = client;
                // No DNS, public hosts or broadcast; an explicit local peer only. Bind to the
                // local route's private interface (loopback fixture remains loopback).
                if (IPAddress.IsLoopback(ip))
                    client.Client.Bind(new IPEndPoint(IPAddress.Loopback, 0));
                else
                {
                    if (!LocalPcmPolicy.TryParsePrivateAddress(LocalIP, out var local) || IPAddress.IsLoopback(local))
                    {
                        return false;
                    }
                    client.Client.Bind(new IPEndPoint(local, 0));
                }
                client.Client.SendBufferSize = 256 * 1024;

                lock (_senderLock)
                {
                    _sender = client;
                    pendingClient = null;
                    _senderTarget = new IPEndPoint(ip, port);
                    _packetsSent = 0;
                    _lastSendErrorLogTicks = 0;
                    _lastSendStatLogTicks = DateTime.UtcNow.Ticks;
                }

                OnLog?.Invoke($"UDP stream sender ready -> {ip}:{port}");
                return true;
            }
            catch (Exception ex)
            {
                OnLog?.Invoke($"Failed to initialize stream target '{host}:{port}': {ex.Message}");
                StopSender();
                return false;
            }
            finally
            {
                pendingClient?.Dispose();
            }
        }

        public void SendAudioChunk(byte[] data)
        {
            UdpClient? client;
            IPEndPoint? target;
            lock (_senderLock)
            {
                client = _sender;
                target = _senderTarget;
            }
            if (client == null || target == null || data == null || !LocalPcmPolicy.ValidPcmLength(data.Length)) return;
            try
            {
                lock (_senderLock)
                {
                    if (!ReferenceEquals(_sender, client)) return;
                    client.Send(data, data.Length, target);
                }
                long sent = Interlocked.Increment(ref _packetsSent);
                long now = DateTime.UtcNow.Ticks;
                if (sent == 1 || now - _lastSendStatLogTicks >= TimeSpan.FromSeconds(5).Ticks)
                {
                    _lastSendStatLogTicks = now;
                    OnLog?.Invoke($"UDP: Sent {sent} audio packets ({data.Length} B each) -> {target}");
                }
            }
            catch (Exception ex)
            {
                long now = DateTime.UtcNow.Ticks;
                if (now - _lastSendErrorLogTicks >= TimeSpan.FromSeconds(4).Ticks)
                {
                    _lastSendErrorLogTicks = now;
                    string code = ex is SocketException se ? $" (SocketError={se.SocketErrorCode})" : "";
                    OnLog?.Invoke($"UDP send error -> {target}: {ex.Message}{code}");
                }
            }
        }

        public void StopSender()
        {
            lock (_senderLock)
            {
                try { _sender?.Close(); } catch { }
                try { _sender?.Dispose(); } catch { }
                _sender = null;
                _senderTarget = null;
            }
        }

        public void StartDiscoveryResponder()
        {
            StopDiscoveryResponder();
            try
            {
                var client = new UdpClient();
                client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                client.EnableBroadcast = true;
                _discoveryResponder = client;
                client.Client.Bind(new IPEndPoint(IPAddress.Any, DiscoveryPort));
                _responderCts = new CancellationTokenSource();
                var token = _responderCts.Token;

                Task.Run(async () =>
                {
                    var localIps = GetAllLocalIPv4Addresses();
                    while (!token.IsCancellationRequested)
                    {
                        try
                        {
                            var result = await client.ReceiveAsync(token);
                            if (!LocalPcmPolicy.IsPrivateAddress(result.RemoteEndPoint.Address) ||
                                result.Buffer.Length == 0 || result.Buffer.Length > 64) continue;
                            string senderIp = result.RemoteEndPoint.Address.ToString();
                            string msg = Encoding.UTF8.GetString(result.Buffer);
                            if (localIps.Contains(senderIp) || !LocalPcmPolicy.IsPhoneRequest(msg)) continue;
                            if (!token.IsCancellationRequested)
                            {
                                string ip = (_listener?.Client.LocalEndPoint as IPEndPoint)?.Address.ToString() ?? "";
                                if (!LocalPcmPolicy.TryParsePrivateAddress(ip, out var advertised) ||
                                    IPAddress.IsLoopback(advertised)) continue;
                                byte[] resp = Encoding.UTF8.GetBytes(LocalPcmPolicy.DesktopDiscoveryResponsePrefix + ip);
                                await client.SendAsync(resp, resp.Length, result.RemoteEndPoint);
                                OnLog?.Invoke($"Discovery: Announced PC ({ip}) to {senderIp}");
                            }
                        }
                        catch (OperationCanceledException) { break; }
                        catch (ObjectDisposedException) { break; }
                        catch
                        {
                            if (!token.IsCancellationRequested)
                            {
                                try { await Task.Delay(500, token); } catch { break; }
                            }
                        }
                    }
                }, token);
            }
            catch (Exception ex)
            {
                OnLog?.Invoke($"Discovery responder unavailable on port {DiscoveryPort}: {ex.Message}");
            }
        }

        public void StopDiscoveryResponder()
        {
            try { _responderCts?.Cancel(); } catch { }
            try { _discoveryResponder?.Close(); } catch { }
            try { _discoveryResponder?.Dispose(); } catch { }
            _discoveryResponder = null;
            _responderCts?.Dispose();
            _responderCts = null;
        }

        public async Task<string?> DiscoverPhoneAsync(CancellationToken ct, string? hintEndpoint = null)
        {
            OnLog?.Invoke("Broadcasting UDP discovery for Nothing Phone...");
            var localIps = GetAllLocalIPv4Addresses();

            if (!LocalPcmPolicy.TryParsePrivateAddress(LocalIP, out var local) || IPAddress.IsLoopback(local))
                return null;
            using var client = new UdpClient(new IPEndPoint(local, 0));
            client.EnableBroadcast = true;

            byte[] msg = Encoding.UTF8.GetBytes(LocalPcmPolicy.DesktopDiscoveryRequest);
            var targets = new HashSet<IPAddress>(GetBroadcastAddresses());
            if (!string.IsNullOrWhiteSpace(hintEndpoint) && TryParseEndpoint(hintEndpoint, out string hintHost, out _) && IPAddress.TryParse(hintHost, out IPAddress? hintIp))
            {
                targets.Add(hintIp);
            }

            if (targets.Count == 0) return null;
            var deadline = DateTime.UtcNow.AddSeconds(8);
            bool loggedSendError = false;
            while (DateTime.UtcNow < deadline && !ct.IsCancellationRequested)
            {
                foreach (var b in targets)
                {
                    try { await client.SendAsync(msg, msg.Length, new IPEndPoint(b, DiscoveryPort)); }
                    catch (Exception ex)
                    {
                        if (!loggedSendError)
                        {
                            loggedSendError = true;
                            OnLog?.Invoke($"Discovery send error -> {b}:{DiscoveryPort}: {ex.Message}");
                        }
                    }
                }

                using var windowCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                windowCts.CancelAfter(350);

                while (!windowCts.Token.IsCancellationRequested)
                {
                    try
                    {
                        var result = await client.ReceiveAsync(windowCts.Token);
                        string senderIp = result.RemoteEndPoint.Address.ToString();
                        if (!LocalPcmPolicy.IsPrivateAddress(result.RemoteEndPoint.Address) ||
                            result.Buffer.Length == 0 || result.Buffer.Length > 64 || localIps.Contains(senderIp)) continue;
                        string resp = Encoding.UTF8.GetString(result.Buffer);
                        if (LocalPcmPolicy.IsPhoneResponse(resp)) return senderIp;
                    }
                    catch { break; }
                }

                try { await Task.Delay(150, ct); } catch (OperationCanceledException) { break; }
            }

            return null;
        }

        private static List<IPAddress> GetBroadcastAddresses()
        {
            var results = new HashSet<IPAddress>();
            string selectedLocalIp = GetLocalIPAddress();
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Loopback)
                        continue;

                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (ua.Address.ToString() != selectedLocalIp || !LocalPcmPolicy.IsPrivateAddress(ua.Address) ||
                            IPAddress.IsLoopback(ua.Address) || ua.IPv4Mask == null)
                            continue;

                        byte[] ipBytes = ua.Address.GetAddressBytes();
                        byte[] maskBytes = ua.IPv4Mask.GetAddressBytes();
                        if (ipBytes.Length != 4 || maskBytes.Length != 4) continue;

                        byte[] bcastBytes = new byte[4];
                        for (int i = 0; i < 4; i++) bcastBytes[i] = (byte)(ipBytes[i] | ~maskBytes[i]);
                        results.Add(new IPAddress(bcastBytes));
                    }
                }
            }
            catch { }

            return results.ToList();
        }

        public void Dispose()
        {
            StopListener();
            StopSender();
            StopDiscoveryResponder();
        }
    }
}
