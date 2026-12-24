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
                using var socket = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, 0);
                socket.Connect("8.8.8.8", 65530);
                if (socket.LocalEndPoint is IPEndPoint endPoint)
                    return endPoint.Address.ToString();
            }
            catch { }

            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Loopback)
                        continue;

                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork &&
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

        public static bool TryParseEndpoint(string rawInput, out string host, out int port)
        {
            host = string.Empty;
            port = UdpPort;
            if (string.IsNullOrWhiteSpace(rawInput)) return false;

            string clean = rawInput.Trim();
            if (clean.StartsWith("http://", StringComparison.OrdinalIgnoreCase)) clean = clean[7..];
            else if (clean.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) clean = clean[8..];

            int slashIdx = clean.IndexOf('/');
            if (slashIdx >= 0) clean = clean[..slashIdx];

            int colonIdx = clean.IndexOf(':');
            if (colonIdx > 0 && clean.LastIndexOf(':') == colonIdx)
            {
                if (int.TryParse(clean[(colonIdx + 1)..].Trim(), out int parsedPort) && parsedPort is > 0 and <= 65535)
                    port = parsedPort;
                clean = clean[..colonIdx].Trim();
            }

            if (string.IsNullOrWhiteSpace(clean)) return false;
            host = clean;
            return true;
        }

        public bool StartListener()
        {
            StopListener();
            try
            {
                var client = new UdpClient();
                client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                client.Client.ReceiveBufferSize = 256 * 1024;
                client.Client.Bind(new IPEndPoint(IPAddress.Any, UdpPort));

                _listener = client;
                _listenerCts = new CancellationTokenSource();
                var token = _listenerCts.Token;

                Task.Run(async () =>
                {
                    OnLog?.Invoke($"Listener active on UDP port {UdpPort}. Waiting for Nothing Phone stream...");
                    while (!token.IsCancellationRequested)
                    {
                        try
                        {
                            var result = await client.ReceiveAsync(token);
                            if (result.Buffer.Length > 0)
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

        public bool StartSender(string host, int port = UdpPort)
        {
            StopSender();
            try
            {
                if (!IPAddress.TryParse(host, out IPAddress? ip))
                {
                    ip = Dns.GetHostAddresses(host).FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork)
                         ?? throw new Exception($"Could not resolve IPv4 address for '{host}'.");
                }

                var client = new UdpClient();
                client.Client.SendBufferSize = 256 * 1024;

                lock (_senderLock)
                {
                    _sender = client;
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
            if (client == null || target == null || data.Length == 0) return;
            try
            {
                client.Send(data, data.Length, target);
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
                client.Client.Bind(new IPEndPoint(IPAddress.Any, DiscoveryPort));

                _discoveryResponder = client;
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
                            if (result.Buffer.Length == 0) continue;

                            string senderIp = result.RemoteEndPoint.Address.ToString();
                            string msg = Encoding.UTF8.GetString(result.Buffer).Trim();

                            if (msg.Contains("RESPONSE", StringComparison.OrdinalIgnoreCase)) continue;
                            if (localIps.Contains(senderIp) && msg.Equals("GLYPHIX_DISCOVERY_REQUEST", StringComparison.OrdinalIgnoreCase))
                                continue;

                            if (msg.Contains("GLYPHIX", StringComparison.OrdinalIgnoreCase) ||
                                msg.Contains("DISCOVERY", StringComparison.OrdinalIgnoreCase))
                            {
                                string ip = LocalIP;
                                byte[] resp = Encoding.UTF8.GetBytes($"GLYPHIX_PC_DISCOVERY_RESPONSE:{ip}");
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

            using var client = new UdpClient();
            client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            client.EnableBroadcast = true;

            byte[] msg = Encoding.UTF8.GetBytes("GLYPHIX_DISCOVERY_REQUEST");
            var targets = new HashSet<IPAddress>(GetBroadcastAddresses());
            if (!string.IsNullOrWhiteSpace(hintEndpoint) && TryParseEndpoint(hintEndpoint, out string hintHost, out _) && IPAddress.TryParse(hintHost, out IPAddress? hintIp))
            {
                targets.Add(hintIp);
            }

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
                        string resp = Encoding.UTF8.GetString(result.Buffer).Trim();

                        if (localIps.Contains(senderIp)) continue;
                        if (resp.Contains("GLYPHIX_PC", StringComparison.OrdinalIgnoreCase)) continue;

                        if (resp.Contains("GLYPHIX_DISCOVERY_RESPONSE", StringComparison.OrdinalIgnoreCase) ||
                            resp.Contains("GLYPHIX", StringComparison.OrdinalIgnoreCase))
                        {
                            return senderIp;
                        }
                    }
                    catch { break; }
                }

                try { await Task.Delay(150, ct); } catch (OperationCanceledException) { break; }
            }

            return null;
        }

        private static List<IPAddress> GetBroadcastAddresses()
        {
            var results = new HashSet<IPAddress> { IPAddress.Broadcast };
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Loopback)
                        continue;

                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (ua.Address.AddressFamily != AddressFamily.InterNetwork || ua.IPv4Mask == null)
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
