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
        public const int MaxPcmBytes = 16_384;
        private const string PhoneDiscoveryRequest = "GLYPHIX_PHONE_DISCOVERY_REQUEST";
        private const string PcDiscoveryRequest = "GLYPHIX_DISCOVERY_REQUEST";
        private const string PhoneDiscoveryResponse = "GLYPHIX_DISCOVERY_RESPONSE";
        private readonly object _listenerLock = new();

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

        public static bool IsPrivatePeer(string address)
        {
            if (!IPAddress.TryParse(address, out var ip) || ip.AddressFamily != AddressFamily.InterNetwork ||
                !string.Equals(ip.ToString(), address, StringComparison.Ordinal)) return false;
            if (address == "127.0.0.1") return true;
            var b = ip.GetAddressBytes();
            return b[3] != 0 && b[3] != 255 &&
                   (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168));
        }

        public static bool IsValidPcmLength(int bytes) => bytes > 0 && bytes <= MaxPcmBytes && (bytes & 1) == 0;

        public static string GetLocalIPAddress()
        {
            // Do not probe a public internet endpoint to choose an interface.
            try
            {
                var interfaces = NetworkInterface.GetAllNetworkInterfaces()
                    .Where(ni => ni.OperationalStatus == OperationalStatus.Up && ni.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                    .OrderByDescending(ni => ni.GetIPProperties().GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork));
                foreach (var ni in interfaces)
                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork && IsPrivatePeer(ua.Address.ToString()))
                            return ua.Address.ToString();
            }
            catch { }
            return "127.0.0.1";
        }

        private static HashSet<string> GetAllLocalIPv4Addresses()
        {
            var set = new HashSet<string>(StringComparer.Ordinal) { "127.0.0.1" };
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork)
                            set.Add(ua.Address.ToString());
            }
            catch { }
            return set;
        }

        private static IPAddress? TryLocalMask(string localAddress)
        {
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                        if (ua.Address.AddressFamily == AddressFamily.InterNetwork && ua.Address.ToString() == localAddress)
                            return ua.IPv4Mask;
            }
            catch { }
            return null;
        }

        private static bool IsSamePrivateSubnet(IPAddress peer, string localAddress)
        {
            if (!IsPrivatePeer(peer.ToString()) || !IsPrivatePeer(localAddress)) return false;
            if (localAddress == "127.0.0.1") return peer.Equals(IPAddress.Loopback);
            var mask = TryLocalMask(localAddress)?.GetAddressBytes();
            if (mask == null || mask.Length != 4) return false;
            var local = IPAddress.Parse(localAddress).GetAddressBytes(); var remote = peer.GetAddressBytes();
            for (int i = 0; i < 4; i++) if ((local[i] & mask[i]) != (remote[i] & mask[i])) return false;
            return true;
        }

        public static bool TryParseEndpoint(string rawInput, out string host, out int port)
        {
            host = string.Empty;
            port = UdpPort;
            if (string.IsNullOrWhiteSpace(rawInput)) return false;
            var parts = rawInput.Trim().Split(':');
            if (parts.Length > 2 || !IsPrivatePeer(parts[0])) return false;
            if (parts.Length == 2 && (!int.TryParse(parts[1], System.Globalization.NumberStyles.None,
                    System.Globalization.CultureInfo.InvariantCulture, out port) || port is < 1 or > 65535))
                return false;
            host = parts[0];
            return true;
        }

        public bool StartListener(string? localAddress = null, int port = UdpPort)
        {
            StopListener();
            localAddress ??= LocalIP;
            if (!IsPrivatePeer(localAddress) || port is < 1 or > 65535) return false;
            try
            {
                var client = new UdpClient(new IPEndPoint(IPAddress.Parse(localAddress), port));
                client.Client.ReceiveBufferSize = 256 * 1024;
                CancellationToken token;
                lock (_listenerLock)
                {
                    _listener = client;
                    _listenerCts = new CancellationTokenSource();
                    token = _listenerCts.Token;
                }
                Task.Run(async () =>
                {
                    IPEndPoint? pinned = null;
                    OnLog?.Invoke($"Listener active on private {localAddress}:{port}. Waiting for one trusted local phone.");
                    while (!token.IsCancellationRequested)
                    {
                        try
                        {
                            var result = await client.ReceiveAsync(token);
                            if (!IsValidPcmLength(result.Buffer.Length) ||
                                !IsPrivatePeer(result.RemoteEndPoint.Address.ToString()) ||
                                result.RemoteEndPoint.Port < 1) continue;
                            lock (_listenerLock)
                            {
                                if (token.IsCancellationRequested || !ReferenceEquals(_listener, client)) break;
                                if (pinned == null) pinned = result.RemoteEndPoint;
                                if (!pinned.Equals(result.RemoteEndPoint)) continue;
                                OnAudioDataReceived?.Invoke(result.Buffer, result.Buffer.Length, result.RemoteEndPoint);
                            }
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
                OnLog?.Invoke($"Failed to open private UDP port {port}: {ex.Message}");
                StopListener();
                return false;
            }
        }

        public void StopListener()
        {
            lock (_listenerLock)
            {
                try { _listenerCts?.Cancel(); } catch { }
                try { _listener?.Dispose(); } catch { }
                _listener = null;
                _listenerCts?.Dispose();
                _listenerCts = null;
            }
        }

        public bool StartSender(string host, int port = UdpPort)
        {
            StopSender();
            if (!IsPrivatePeer(host) || port is < 1 or > 65535) return false;
            try
            {
                var ip = IPAddress.Parse(host);
                var client = new UdpClient(AddressFamily.InterNetwork);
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
            if (data == null || !IsValidPcmLength(data.Length)) return;
            lock (_senderLock)
            {
                if (_sender == null || _senderTarget == null) return;
                try { _sender.Send(data, data.Length, _senderTarget); } catch { }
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
            string localAddress = LocalIP;
            if (localAddress == "127.0.0.1" || !IsPrivatePeer(localAddress)) return;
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
                            if (token.IsCancellationRequested || result.Buffer.Length != PhoneDiscoveryRequest.Length ||
                                !IsSamePrivateSubnet(result.RemoteEndPoint.Address, localAddress)) continue;
                            string senderIp = result.RemoteEndPoint.Address.ToString();
                            if (localIps.Contains(senderIp) || Encoding.UTF8.GetString(result.Buffer) != PhoneDiscoveryRequest) continue;
                            byte[] resp = Encoding.UTF8.GetBytes($"GLYPHIX_PC_DISCOVERY_RESPONSE:{localAddress}");
                            await client.SendAsync(resp, resp.Length, result.RemoteEndPoint);
                            OnLog?.Invoke($"Discovery: Announced local PC to {senderIp}");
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
                StopDiscoveryResponder();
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
            OnLog?.Invoke("Discovering a phone on this local private network...");
            var localIps = GetAllLocalIPv4Addresses();
            string localAddress = LocalIP;
            var broadcasts = GetBroadcastAddresses(localAddress);
            if (broadcasts.Count == 0) return null;
            using var client = new UdpClient(new IPEndPoint(IPAddress.Parse(localAddress), 0));
            client.EnableBroadcast = true;
            byte[] msg = Encoding.UTF8.GetBytes(PcDiscoveryRequest);

            var deadline = DateTime.UtcNow.AddSeconds(8);
            while (DateTime.UtcNow < deadline && !ct.IsCancellationRequested)
            {
                foreach (var b in broadcasts)
                {
                    try { await client.SendAsync(msg, msg.Length, new IPEndPoint(b, DiscoveryPort)); } catch { }
                }

                using var windowCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                windowCts.CancelAfter(350);

                while (!windowCts.Token.IsCancellationRequested)
                {
                    try
                    {
                        var result = await client.ReceiveAsync(windowCts.Token);
                        string senderIp = result.RemoteEndPoint.Address.ToString();
                        if (result.Buffer.Length != PhoneDiscoveryResponse.Length || localIps.Contains(senderIp) ||
                            !IsSamePrivateSubnet(result.RemoteEndPoint.Address, localAddress)) continue;
                        if (Encoding.UTF8.GetString(result.Buffer) == PhoneDiscoveryResponse) return senderIp;
                    }
                    catch { break; }
                }

                try { await Task.Delay(150, ct); } catch (OperationCanceledException) { break; }
            }

            return null;
        }

        private static List<IPAddress> GetBroadcastAddresses(string localAddress)
        {
            // Discovery is an explicitly user-requested broadcast, only to the selected private subnet.
            if (localAddress == "127.0.0.1" || !IsPrivatePeer(localAddress)) return new();
            var mask = TryLocalMask(localAddress)?.GetAddressBytes();
            if (mask == null || mask.Length != 4) return new();
            var bytes = IPAddress.Parse(localAddress).GetAddressBytes();
            for (int i = 0; i < 4; i++) bytes[i] = (byte)(bytes[i] | ~mask[i]);
            bool privateRange = bytes[0] == 10 || (bytes[0] == 172 && bytes[1] >= 16 && bytes[1] <= 31)
                                || (bytes[0] == 192 && bytes[1] == 168);
            return privateRange ? new List<IPAddress> { new IPAddress(bytes) } : new();
        }

        public void Dispose()
        {
            StopListener();
            StopSender();
            StopDiscoveryResponder();
        }
    }
}
