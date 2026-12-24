using System;
using System.Net;
using System.Net.Sockets;
using System.Globalization;

namespace GlyphixDesktopCompanion
{
    /// <summary>Legacy raw-PCM LAN limits. Not encryption or authenticated pairing.</summary>
    public static class LocalPcmPolicy
    {
        public const int MaxDatagramBytes = 16_384;
        public const string PhoneDiscoveryRequest = "GLYPHIX_PHONE_DISCOVERY_REQUEST";
        public const string PhoneDiscoveryResponse = "GLYPHIX_DISCOVERY_RESPONSE";
        public const string PcDiscoveryRequest = "GLYPHIX_DISCOVERY_REQUEST";
        public const string PcDiscoveryResponsePrefix = "GLYPHIX_PC_DISCOVERY_RESPONSE:";

        public static bool IsLocal(IPAddress address, bool allowLoopback = false)
        {
            if (address.AddressFamily != AddressFamily.InterNetwork) return false;
            if (IPAddress.Loopback.Equals(address)) return allowLoopback;
            byte[] b = address.GetAddressBytes();
            return b[3] != 0 && b[3] != 255 &&
                   (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) ||
                    (b[0] == 192 && b[1] == 168));
        }

        public static bool TryLocalAddress(string text, out IPAddress address, bool allowLoopback = false)
        {
            address = IPAddress.None;
            if (!IPAddress.TryParse(text, out var parsed) || parsed.ToString() != text ||
                !IsLocal(parsed, allowLoopback)) return false;
            address = parsed;
            return true;
        }

        public static bool TryEndpoint(string? input, int defaultPort, out string host, out int port,
                                       bool allowLoopback = false)
        {
            host = string.Empty;
            port = defaultPort;
            if (string.IsNullOrWhiteSpace(input) || defaultPort is < 1 or > 65535) return false;
            string[] parts = input.Trim().Split(':');
            if (parts.Length is < 1 or > 2 || !TryLocalAddress(parts[0], out var address, allowLoopback))
                return false;
            if (parts.Length == 2 &&
                (!int.TryParse(parts[1], NumberStyles.None, CultureInfo.InvariantCulture, out port) ||
                 port is < 1 or > 65535)) return false;
            host = address.ToString();
            return true;
        }

        public static bool IsPcmLength(int bytes) => bytes >= 2 && bytes <= MaxDatagramBytes && (bytes & 1) == 0;
    }
}
