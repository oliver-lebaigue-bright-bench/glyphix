using System;
using System.Diagnostics;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace Glyphix.LedFx;

/// <summary>Local REST integration with the separately installed LedFx controller.</summary>
public sealed class LedFxAmbientClient : IDisposable
{
    public const int RampMs = 2500, HoldMs = 1000, FadeMs = 2500;
    public const int OverlayMs = RampMs + HoldMs + FadeMs;
    public const int CooldownMs = 8000;
    public const double MaxOverlayBrightness = .12;
    private const int MaxReplyBytes = 65536;
    private readonly HttpClient _http;
    private readonly string _virtualId;
    private string VirtualPath => "api/virtuals/" + _virtualId;
    private string ToolPath => "api/virtuals_tools/" + _virtualId;

    public LedFxAmbientClient(int port, string virtualId)
    {
        if (port < 1024 || port > 65535) throw new ArgumentOutOfRangeException(nameof(port), "Use a local LedFx port between 1024 and 65535.");
        if (virtualId == null || !Regex.IsMatch(virtualId, @"\A[A-Za-z0-9][A-Za-z0-9_-]{0,63}\z", RegexOptions.CultureInvariant))
            throw new ArgumentException("Enter one LedFx virtual ID (letters, digits, hyphens, underscores).", nameof(virtualId));
        _virtualId = virtualId;
        // Never accept a remote address, follow a redirect, use a proxy, or send credentials.
        _http = new HttpClient(new SocketsHttpHandler { AllowAutoRedirect = false, UseProxy = false,
            ConnectTimeout = TimeSpan.FromSeconds(2), MaxConnectionsPerServer = 1 })
        { BaseAddress = new Uri($"http://127.0.0.1:{port}/"), Timeout = Timeout.InfiniteTimeSpan };
    }

    public async Task CheckVersionAsync(CancellationToken token)
    {
        using var doc = await RequestAsync(HttpMethod.Get, "api/info", null, token).ConfigureAwait(false);
        var root = doc.RootElement;
        if (!StringEquals(root, "name", "LedFx Controller") ||
            !(StringEquals(root, "version", "2.1.4") || StringEquals(root, "version", "2.2.1")))
            throw new InvalidOperationException("Unsupported LedFx service. This integration is pinned to 2.1.4 or 2.2.1.");
    }

    public async Task CheckVirtualAsync(CancellationToken token)
    {
        using var doc = await RequestAsync(HttpMethod.Get, VirtualPath, null, token).ConfigureAwait(false);
        var root = doc.RootElement;
        // Do not change any configuration, create or activate devices, or take over streaming targets.
        if (!StringEquals(root, "status", "success") || !root.TryGetProperty(_virtualId, out var v) ||
            !StringEquals(v, "id", _virtualId) || !BoolEquals(v, "active", true) || !BoolEquals(v, "streaming", false) ||
            !v.TryGetProperty("config", out var settings) || !Within(settings, "max_brightness", .20) ||
            !v.TryGetProperty("effect", out var effect) || !StringEquals(effect, "type", "singleColor") ||
            !effect.TryGetProperty("config", out var config) || !Within(config, "brightness", .20) ||
            !BoolEquals(config, "modulate", false) || !StringEquals(config, "color", "#000000"))
            throw new InvalidOperationException("Choose an active, dedicated LedFx virtual: black Single Color, modulation off, maximum virtual and effect brightness at most 20%, no streaming.");
    }

    /// <summary>A bounded, slow timed envelope; no raw audio, no preset or permanent effect changes.</summary>
    internal async Task SendOverlayAsync(double level, CancellationToken token)
    {
        if (!double.IsFinite(level) || level <= 0) return;
        var request = JsonSerializer.Serialize(new { tool = "oneshot", color = "#446080", ramp = RampMs,
            hold = HoldMs, fade = FadeMs, brightness = Math.Min(1, level) * MaxOverlayBrightness });
        using var doc = await RequestAsync(HttpMethod.Post, ToolPath, request, token).ConfigureAwait(false);
        if (!StringEquals(doc.RootElement, "status", "success") || !StringEquals(doc.RootElement, "tool", "oneshot"))
            throw new InvalidOperationException("LedFx did not accept the timed overlay.");
    }

    internal async Task CancelOverlayAsync()
    {
        using var doc = await RequestAsync(HttpMethod.Put, ToolPath, "{\"tool\":\"oneshot\"}", CancellationToken.None).ConfigureAwait(false);
        if (!StringEquals(doc.RootElement, "status", "success") || !StringEquals(doc.RootElement, "tool", "oneshot"))
            throw new InvalidOperationException("LedFx did not confirm cancellation.");
    }

    private static bool StringEquals(JsonElement element, string key, string value) =>
        element.ValueKind == JsonValueKind.Object && element.TryGetProperty(key, out var p) &&
        p.ValueKind == JsonValueKind.String && string.Equals(p.GetString(), value, StringComparison.Ordinal);
    private static bool BoolEquals(JsonElement e, string k, bool expected) => e.ValueKind == JsonValueKind.Object &&
        e.TryGetProperty(k, out var p) && p.ValueKind == (expected ? JsonValueKind.True : JsonValueKind.False);
    private static bool Within(JsonElement e, string key, double max) => e.ValueKind == JsonValueKind.Object &&
        e.TryGetProperty(key, out var p) && p.ValueKind == JsonValueKind.Number && p.TryGetDouble(out double n) &&
        double.IsFinite(n) && n >= 0 && n <= max;

    private async Task<JsonDocument> RequestAsync(HttpMethod method, string path, string? content, CancellationToken token)
    {
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(token);
        timeout.CancelAfter(TimeSpan.FromSeconds(2));
        using var request = new HttpRequestMessage(method, path);
        if (content != null) request.Content = new StringContent(content, Encoding.UTF8, "application/json");
        using var response = await _http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, timeout.Token).ConfigureAwait(false);
        if (response.StatusCode != HttpStatusCode.OK) throw new HttpRequestException("LedFx declined the local request (HTTP " + (int)response.StatusCode + ").");
        if (response.Content.Headers.ContentLength > MaxReplyBytes) throw new InvalidOperationException("LedFx response exceeds the local bridge limit.");
        using var stream = await response.Content.ReadAsStreamAsync(timeout.Token).ConfigureAwait(false);
        var buffer = new byte[MaxReplyBytes + 1];
        var total = 0;
        while (total < buffer.Length)
        {
            var bytes = await stream.ReadAsync(buffer.AsMemory(total), timeout.Token).ConfigureAwait(false);
            if (bytes == 0) break;
            total += bytes;
        }
        if (total > MaxReplyBytes) throw new InvalidOperationException("LedFx response exceeds the local bridge limit.");
        return JsonDocument.Parse(buffer.AsMemory(0, total), new JsonDocumentOptions { MaxDepth = 32 });
    }
    public void Dispose() => _http.Dispose();
}

/// <summary>One opt-in, single-target ambient session; never captures audio itself.</summary>
public sealed class LedFxAmbientSession : IAsyncDisposable
{
    private readonly LedFxAmbientClient _client;
    private readonly CancellationTokenSource _stop = new();
    private readonly object _frameLock = new();
    private double _level;
    private long _lastFrame;
    private readonly Task _loop;
    private int _disposed;
    private string _status = "Checking local LedFx…";
    public string Status => Volatile.Read(ref _status);
    public bool IsFinished => _loop.IsCompleted;
    public LedFxAmbientSession(int port, string virtualId)
    {
        _client = new LedFxAmbientClient(port, virtualId);
        _loop = Task.Run(RunAsync);
    }

    public void PublishSpectrum(float[] spectrum)
    {
        if (_stop.IsCancellationRequested || spectrum == null || spectrum.Length == 0 || spectrum.Length > 512) return;
        double sum = 0;
        foreach (float value in spectrum) sum += float.IsFinite(value) ? Math.Clamp(value, 0, 1) : 0;
        var average = sum / spectrum.Length;
        lock (_frameLock)
        {
            _level = _lastFrame == 0 ? average : _level * .92 + average * .08;
            _lastFrame = Stopwatch.GetTimestamp();
        }
    }

    public void RequestStop() { try { _stop.Cancel(); } catch (ObjectDisposedException) { } }

    private async Task RunAsync()
    {
        bool possibleOverlay = false;
        long lastOverlay = 0;
        var token = _stop.Token;
        var start = Stopwatch.GetTimestamp();
        try
        {
            await _client.CheckVersionAsync(token).ConfigureAwait(false);
            await _client.CheckVirtualAsync(token).ConfigureAwait(false);
            Volatile.Write(ref _status, "Connected · waiting for captured visual levels");
            while (Stopwatch.GetElapsedTime(start).TotalSeconds < 120)
            {
                token.ThrowIfCancellationRequested();
                double level;
                long lastFrame;
                lock (_frameLock) { level = _level; lastFrame = _lastFrame; }
                bool fresh = lastFrame != 0 && Stopwatch.GetElapsedTime(lastFrame).TotalSeconds < 1;
                // Initial connection may wait for a frame; after a frame stream stops, end rather than resume silently.
                if (!fresh && (lastFrame != 0 || Stopwatch.GetElapsedTime(start).TotalSeconds > 5)) break;
                if (fresh && level >= .01 && (lastOverlay == 0 || Stopwatch.GetElapsedTime(lastOverlay).TotalMilliseconds >= LedFxAmbientClient.CooldownMs))
                {
                    await _client.CheckVirtualAsync(token).ConfigureAwait(false);
                    // Recheck freshness and consent after the network round trip.
                    lock (_frameLock) { level = _level; lastFrame = _lastFrame; }
                    token.ThrowIfCancellationRequested();
                    if (lastFrame == 0 || Stopwatch.GetElapsedTime(lastFrame).TotalSeconds >= 1) break;
                    if (level >= .01)
                    {
                        possibleOverlay = true;
                        lastOverlay = Stopwatch.GetTimestamp();
                        await _client.SendOverlayAsync(level, token).ConfigureAwait(false);
                        Volatile.Write(ref _status, "Ambient sharing · slow dim visual overlays only");
                    }
                }
                await Task.Delay(250, token).ConfigureAwait(false);
            }
            Volatile.Write(ref _status, "Session ended · no more overlays");
        }
        catch (OperationCanceledException) when (token.IsCancellationRequested) { Volatile.Write(ref _status, "Stopped · no more overlays"); }
        catch (Exception ex) when (ex is HttpRequestException or InvalidOperationException or JsonException or OperationCanceledException or System.IO.IOException)
        { Volatile.Write(ref _status, "Disconnected · no more overlays. Check the local LedFx controller and dedicated virtual."); }
        finally
        {
            // Do not send a cancellation after the timed effect has naturally expired. A lost connection
            // cannot be retried automatically; the server's own finite envelope decays to the prior base.
            if (possibleOverlay && Stopwatch.GetElapsedTime(lastOverlay).TotalMilliseconds < LedFxAmbientClient.OverlayMs + 2000)
            {
                try { await _client.CancelOverlayAsync().ConfigureAwait(false); }
                catch (Exception) { Volatile.Write(ref _status, "Stopped · cancellation unconfirmed; last timed overlay should expire within seconds. Use LedFx to turn the virtual off if needed."); }
            }
            lock (_frameLock) { _level = 0; _lastFrame = 0; }
        }
    }

    public async ValueTask DisposeAsync()
    {
        if (Interlocked.Exchange(ref _disposed, 1) == 1) return;
        RequestStop();
        await _loop.ConfigureAwait(false);
        _client.Dispose(); _stop.Dispose();
    }
}
