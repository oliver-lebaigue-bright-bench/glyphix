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

        public Action<byte[], int, IPEndPoint>? OnAudioDataReceived;
        public Action<string>? OnLog;

        public string LocalIP => GetLocalIPAddress();

        public static string GetLocalIPAddress()
        {
            // Derive the address from an active private network interface, never
            // probe a public host. Prefer an interface with an IPv4 gateway.
            try
            {
                var candidates = new List<(IPAddress Address, bool HasGateway)>();
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                    var properties = ni.GetIPProperties();
                    bool gateway = properties.GatewayAddresses.Any(g =>
                        g.Address.AddressFamily == AddressFamily.InterNetwork && !g.Address.Equals(IPAddress.Any));
                    foreach (var ua in properties.UnicastAddresses)
                    {
                        if (LocalPcmPolicy.IsLocal(ua.Address)) candidates.Add((ua.Address, gateway));
                    }
                }
                var address = candidates.OrderByDescending(c => c.HasGateway).FirstOrDefault().Address;
                if (address != null) return address.ToString();
            }
            catch { }

            return "127.0.0.1"; // No trusted LAN address; not a normal stream target.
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
                        {
                            set.Add(ua.Address.ToString());
                        }
                    }
                }
            }
            catch { }
            return set;
        }

        public static bool TryParseEndpoint(string rawInput, out string host, out int port)
            => LocalPcmPolicy.TryEndpoint(rawInput, UdpPort, out host, out port);

        public bool StartListener(string? testLoopbackAddress = null)
        {
            StopListener();

            try
            {
                bool loopback = testLoopbackAddress == "127.0.0.1";
                string bindAddress = loopback ? testLoopbackAddress! : LocalIP;
                if (!LocalPcmPolicy.TryLocalAddress(bindAddress, out var bindIp, loopback))
                    throw new InvalidOperationException("No active private IPv4 LAN interface.");
                var client = new UdpClient(AddressFamily.InterNetwork);
                client.Client.ReceiveBufferSize = 256 * 1024;
                client.Client.Bind(new IPEndPoint(bindIp, UdpPort));

                _listener = client;
                _listenerCts = new CancellationTokenSource();
                var token = _listenerCts.Token;

                Task.Run(async () =>
                {
                    OnLog?.Invoke($"Listener active at {bindIp}:{UdpPort}. Waiting for phone stream...");
                    IPEndPoint? firstPeer = null;
                    while (!token.IsCancellationRequested)
                    {
                        try
                        {
                            var result = await client.ReceiveAsync(token);
                            if (!LocalPcmPolicy.IsLocal(result.RemoteEndPoint.Address, loopback) ||
                                !LocalPcmPolicy.IsPcmLength(result.Buffer.Length)) continue;
                            firstPeer ??= result.RemoteEndPoint;
                            if (!firstPeer.Equals(result.RemoteEndPoint)) continue;
                            OnAudioDataReceived?.Invoke(result.Buffer, result.Buffer.Length, result.RemoteEndPoint);
                        }
                        catch (OperationCanceledException)
                        {
                            break;
                        }
                        catch (ObjectDisposedException)
                        {
                            break;
                        }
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

        public bool StartSender(string host, int port = UdpPort, bool testLoopback = false)
        {
            StopSender();
            try
            {
                if (port is < 1 or > 65535 || !LocalPcmPolicy.TryLocalAddress(host, out var ip, testLoopback))
                    throw new ArgumentException("Enter a numeric private IPv4 address and valid port.");

                var client = new UdpClient();
                client.Client.SendBufferSize = 256 * 1024;

                lock (_senderLock)
                {
                    _sender = client;
                    _senderTarget = new IPEndPoint(ip, port);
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

            if (client == null || target == null || !LocalPcmPolicy.IsPcmLength(data.Length)) return;

            try
            {
                client.Send(data, data.Length, target);
            }
            catch
            {
                // Avoid flooding logs at 90+ packets/sec on transient Wi-Fi drops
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
                if (!LocalPcmPolicy.TryLocalAddress(LocalIP, out var advertisedIp))
                    throw new InvalidOperationException("No private IPv4 address to advertise.");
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
                            if (!LocalPcmPolicy.IsLocal(result.RemoteEndPoint.Address) ||
                                result.Buffer.Length > 64) continue;
                            string senderIp = result.RemoteEndPoint.Address.ToString();
                            string msg = Encoding.UTF8.GetString(result.Buffer);
                            if (localIps.Contains(senderIp) || msg != LocalPcmPolicy.PhoneDiscoveryRequest) continue;
                            byte[] resp = Encoding.UTF8.GetBytes(LocalPcmPolicy.PcDiscoveryResponsePrefix + advertisedIp);
                            await client.SendAsync(resp, resp.Length, result.RemoteEndPoint);
                            OnLog?.Invoke($"Discovery: Announced PC ({advertisedIp}) to {senderIp}");
                        }
                        catch (OperationCanceledException)
                        {
                            break;
                        }
                        catch (ObjectDisposedException)
                        {
                            break;
                        }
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

        public async Task<string?> DiscoverPhoneAsync(CancellationToken ct)
        {
            OnLog?.Invoke("Broadcasting UDP discovery for Nothing Phone...");
            var localIps = GetAllLocalIPv4Addresses();

            using var client = new UdpClient();
            client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            client.EnableBroadcast = true;

            if (!LocalPcmPolicy.TryLocalAddress(LocalIP, out var discoveryIp)) return null;
            client.Client.Bind(new IPEndPoint(discoveryIp, 0));
            byte[] msg = Encoding.UTF8.GetBytes(LocalPcmPolicy.PcDiscoveryRequest);
            var broadcasts = GetBroadcastAddresses(discoveryIp);

            var deadline = DateTime.UtcNow.AddSeconds(8);
            while (DateTime.UtcNow < deadline && !ct.IsCancellationRequested)
            {
                foreach (var b in broadcasts)
                {
                    try
                    {
                        await client.SendAsync(msg, msg.Length, new IPEndPoint(b, DiscoveryPort));
                    }
                    catch { }
                }

                // Listen briefly for responses before rebroadcasting
                using var windowCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                windowCts.CancelAfter(350);

                while (!windowCts.Token.IsCancellationRequested)
                {
                    try
                    {
                        var result = await client.ReceiveAsync(windowCts.Token);
                        if (!LocalPcmPolicy.IsLocal(result.RemoteEndPoint.Address) ||
                            result.Buffer.Length > 64) continue;
                        string senderIp = result.RemoteEndPoint.Address.ToString();
                        string resp = Encoding.UTF8.GetString(result.Buffer);
                        if (!localIps.Contains(senderIp) && resp == LocalPcmPolicy.PhoneDiscoveryResponse)
                            return senderIp;
                    }
                    catch (OperationCanceledException)
                    {
                        break;
                    }
                    catch
                    {
                        break;
                    }
                }

                try { await Task.Delay(150, ct); }
                catch (OperationCanceledException) { break; }
            }

            return null;
        }

        private static List<IPAddress> GetBroadcastAddresses(IPAddress localAddress)
        {
            var results = new HashSet<IPAddress>();

            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up ||
                        ni.NetworkInterfaceType == NetworkInterfaceType.Loopback)
                        continue;

                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (!ua.Address.Equals(localAddress) || ua.IPv4Mask == null)
                            continue;

                        byte[] ipBytes = ua.Address.GetAddressBytes();
                        byte[] maskBytes = ua.IPv4Mask.GetAddressBytes();
                        if (ipBytes.Length != 4 || maskBytes.Length != 4) continue;

                        byte[] bcastBytes = new byte[4];
                        for (int i = 0; i < 4; i++)
                        {
                            bcastBytes[i] = (byte)(ipBytes[i] | ~maskBytes[i]);
                        }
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
