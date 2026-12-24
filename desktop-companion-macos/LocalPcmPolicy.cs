using System;
using System.Globalization;
using System.Net;
using System.Net.Sockets;

namespace GlyphixDesktopCompanion;

internal static class LocalPcmPolicy
{
    internal const int MaxPcmBytes = 16384;
    internal const string PhoneDiscoveryRequest = "GLYPHIX_PHONE_DISCOVERY_REQUEST";
    internal const string DesktopDiscoveryRequest = "GLYPHIX_DISCOVERY_REQUEST";
    internal const string PhoneDiscoveryResponse = "GLYPHIX_DISCOVERY_RESPONSE";
    internal const string DesktopDiscoveryResponsePrefix = "GLYPHIX_PC_DISCOVERY_RESPONSE:";

    internal static bool IsPrivateAddress(IPAddress? address)
    {
        if (address == null || address.AddressFamily != AddressFamily.InterNetwork) return false;
        if (address.Equals(IPAddress.Loopback)) return true;
        byte[] b = address.GetAddressBytes();
        return b[3] != 0 && b[3] != 255 &&
            (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168));
    }

    internal static bool TryParsePrivateAddress(string? text, out IPAddress address)
    {
        address = IPAddress.None;
        if (text == null || !IPAddress.TryParse(text, out var ip) || ip.ToString() != text || !IsPrivateAddress(ip))
            return false;
        address = ip;
        return true;
    }

    internal static bool TryParseEndpoint(string? input, int defaultPort, out string host, out int port)
    {
        host = string.Empty;
        port = defaultPort;
        if (string.IsNullOrWhiteSpace(input) || defaultPort is < 1 or > 65535) return false;
        var clean = input.Trim();
        if (clean.Length > 32) return false;
        int separator = clean.IndexOf(':');
        if (separator >= 0)
        {
            if (separator == 0 || clean.LastIndexOf(':') != separator ||
                !int.TryParse(clean[(separator + 1)..], NumberStyles.None, CultureInfo.InvariantCulture, out port) ||
                port is < 1 or > 65535)
                return false;
            clean = clean[..separator];
        }
        if (!TryParsePrivateAddress(clean, out var address) || IPAddress.IsLoopback(address)) return false;
        host = clean;
        return true;
    }

    internal static bool ValidPcmLength(int length) => length >= 2 && length <= MaxPcmBytes && length % 2 == 0;
    internal static bool IsPhoneRequest(string message) => message == PhoneDiscoveryRequest;
    internal static bool IsPhoneResponse(string message) => message == PhoneDiscoveryResponse;
}

/// <summary>Unauthenticated legacy LAN stream: first valid local sender stays pinned until Stop.</summary>
internal sealed class LocalPcmSourcePin
{
    private IPEndPoint? _sender;
    internal bool Accept(IPEndPoint endpoint, int length)
    {
        if (!LocalPcmPolicy.IsPrivateAddress(endpoint.Address) || endpoint.Port is < 1 or > 65535 ||
            !LocalPcmPolicy.ValidPcmLength(length)) return false;
        _sender ??= new IPEndPoint(endpoint.Address, endpoint.Port);
        return _sender.Equals(endpoint);
    }
}
