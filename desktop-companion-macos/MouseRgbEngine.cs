using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using Avalonia.Media;

namespace GlyphixDesktopCompanion
{
    public static class MousePresetMaps
    {
        public static readonly string[] EffectDisplays =
        {
            "Audio Pulse",
            "Spectrum Flow",
            "Cursor Velocity",
            "Click Flash",
            "Underglow Wave",
            "Static Accent"
        };

        public static string ResolveEffect(string? display) => display switch
        {
            "Audio Pulse" => "audio_pulse",
            "Spectrum Flow" => "spectrum_flow",
            "Cursor Velocity" => "cursor_velocity",
            "Click Flash" => "click_flash",
            "Underglow Wave" => "underglow_wave",
            "Static Accent" => "static_accent",
            _ => "audio_pulse"
        };
    }

    public sealed class MouseRgbConfig
    {
        public bool Enabled { get; set; } = true;
        public string Effect { get; set; } = "audio_pulse";
        public bool SyncColorWithTheme { get; set; } = true;
        public Color CustomColor { get; set; } = Color.FromRgb(0xD5, 0xFC, 0x2D);
        public bool CursorReactivity { get; set; } = true;
    }

    public readonly struct MouseActivitySnapshot
    {
        public float Velocity { get; }
        public float ClickFlash { get; }
        public float NormalizedX { get; }
        public float NormalizedY { get; }

        public MouseActivitySnapshot(float velocity, float clickFlash, float normalizedX, float normalizedY)
        {
            Velocity = velocity;
            ClickFlash = clickFlash;
            NormalizedX = normalizedX;
            NormalizedY = normalizedY;
        }
    }

    /// <summary>
    /// Native macOS CoreGraphics cursor velocity, click flash, and keyboard activity tracker.
    /// Zero global hooks required; queries CoreGraphics combined session state directly.
    /// </summary>
    public sealed class MouseActivityTracker : IDisposable
    {
        private readonly object _lock = new();
        private double _lastX;
        private double _lastY;
        private bool _hasLastPos;
        private bool _wasButtonDown;
        private float _velocity;
        private float _clickFlash;
        private DateTime _lastPollUtc = DateTime.UtcNow;

        private const string CoreGraphicsLib = "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics";
        private const string CoreFoundationLib = "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation";

        [StructLayout(LayoutKind.Sequential)]
        private struct CGPoint
        {
            public double X;
            public double Y;
        }

        [DllImport(CoreGraphicsLib)]
        private static extern IntPtr CGEventCreate(IntPtr source);

        [DllImport(CoreGraphicsLib)]
        private static extern CGPoint CGEventGetLocation(IntPtr ev);

        [DllImport(CoreFoundationLib)]
        private static extern void CFRelease(IntPtr cf);

        [DllImport(CoreGraphicsLib)]
        [return: MarshalAs(UnmanagedType.I1)]
        private static extern bool CGEventSourceButtonState(int stateId, uint button);

        [DllImport(CoreGraphicsLib)]
        private static extern double CGEventSourceSecondsSinceLastEventType(int stateId, uint eventType);

        private const int KCGEventSourceStateCombinedSessionState = 0;
        private const uint KCGMouseButtonLeft = 0;
        private const uint KCGMouseButtonRight = 1;
        private const uint KCGEventKeyDown = 10;

        public MouseActivitySnapshot Poll()
        {
            lock (_lock)
            {
                var now = DateTime.UtcNow;
                double dt = Math.Clamp((now - _lastPollUtc).TotalSeconds, 0.005, 0.1);
                _lastPollUtc = now;

                if (OperatingSystem.IsMacOS())
                {
                    try
                    {
                        IntPtr ev = CGEventCreate(IntPtr.Zero);
                        if (ev != IntPtr.Zero)
                        {
                            CGPoint pt = CGEventGetLocation(ev);
                            CFRelease(ev);

                            if (_hasLastPos)
                            {
                                double dx = pt.X - _lastX;
                                double dy = pt.Y - _lastY;
                                float speed = (float)(Math.Sqrt(dx * dx + dy * dy) / dt);
                                float instant = Math.Clamp(speed / 2200f, 0f, 1f);
                                _velocity = instant > _velocity
                                    ? _velocity * 0.35f + instant * 0.65f
                                    : Math.Max(0f, _velocity - (float)(2.4 * dt));
                            }
                            _lastX = pt.X;
                            _lastY = pt.Y;
                            _hasLastPos = true;

                            bool btnDown = CGEventSourceButtonState(KCGEventSourceStateCombinedSessionState, KCGMouseButtonLeft) ||
                                           CGEventSourceButtonState(KCGEventSourceStateCombinedSessionState, KCGMouseButtonRight);
                            if (btnDown && !_wasButtonDown) _clickFlash = 1.0f;
                            else _clickFlash = Math.Max(0f, _clickFlash - (float)(3.8 * dt));
                            _wasButtonDown = btnDown;

                            return new MouseActivitySnapshot(_velocity, _clickFlash, Math.Clamp((float)(pt.X / 1920.0), 0f, 1f), Math.Clamp((float)(pt.Y / 1080.0), 0f, 1f));
                        }
                    }
                    catch { }
                }

                _velocity = Math.Max(0f, _velocity - (float)(2.4 * dt));
                _clickFlash = Math.Max(0f, _clickFlash - (float)(3.8 * dt));
                return new MouseActivitySnapshot(_velocity, _clickFlash, 0.5f, 0.5f);
            }
        }

        public bool CheckKeyActivity()
        {
            if (!OperatingSystem.IsMacOS()) return false;
            try
            {
                double secondsSinceKey = CGEventSourceSecondsSinceLastEventType(KCGEventSourceStateCombinedSessionState, KCGEventKeyDown);
                return secondsSinceKey >= 0 && secondsSinceKey < 0.25;
            }
            catch { return false; }
        }

        public void Dispose() { }
    }

    public sealed class MouseRgbRenderer
    {
        private double _wavePhase;
        private DateTime _lastRenderUtc = DateTime.UtcNow;

        public List<Color> RenderMouseLeds(
            int ledCount,
            MouseRgbConfig config,
            Color baseThemeColor,
            float rawLevel,
            float energy,
            float pulse,
            float[]? spectrum,
            MouseActivitySnapshot activity)
        {
            var now = DateTime.UtcNow;
            double dt = Math.Clamp((now - _lastRenderUtc).TotalSeconds, 0.001, 0.08);
            _lastRenderUtc = now;

            ledCount = Math.Max(1, ledCount);
            Color accent = config.SyncColorWithTheme ? baseThemeColor : config.CustomColor;
            var result = new List<Color>(ledCount);

            float cursorBoost = config.CursorReactivity ? activity.Velocity * 0.65f : 0f;
            float clickBoost = config.CursorReactivity ? activity.ClickFlash * 0.85f : 0f;

            switch ((config.Effect ?? "audio_pulse").ToLowerInvariant())
            {
                case "spectrum_flow":
                    RenderSpectrumFlow(result, ledCount, accent, rawLevel, pulse, spectrum, cursorBoost, clickBoost);
                    break;
                case "cursor_velocity":
                    RenderCursorVelocity(result, ledCount, accent, pulse, activity, now);
                    break;
                case "click_flash":
                    RenderClickFlash(result, ledCount, accent, pulse, activity);
                    break;
                case "underglow_wave":
                    RenderUnderglowWave(result, ledCount, accent, energy, pulse, activity, dt);
                    break;
                case "static_accent":
                    RenderStaticAccent(result, ledCount, accent, clickBoost);
                    break;
                case "audio_pulse":
                default:
                    RenderAudioPulse(result, ledCount, accent, rawLevel, pulse, cursorBoost, clickBoost);
                    break;
            }

            return result;
        }

        private static void RenderAudioPulse(List<Color> colors, int ledCount, Color accent, float rawLevel, float pulse, float cursorBoost, float clickBoost)
        {
            float level = Math.Clamp(0.16f + pulse * 0.84f + rawLevel * 0.25f + cursorBoost * 0.35f, 0f, 1f);
            Color baseCol = Scale(accent, level);
            Color finalCol = clickBoost > 0.05f ? Blend(baseCol, Colors.White, clickBoost * 0.75f) : baseCol;
            for (int i = 0; i < ledCount; i++) colors.Add(finalCol);
        }

        private static void RenderSpectrumFlow(List<Color> colors, int ledCount, Color accent, float rawLevel, float pulse, float[]? spectrum, float cursorBoost, float clickBoost)
        {
            float low = pulse, mid = rawLevel, high = rawLevel * 0.85f;
            if (spectrum != null && spectrum.Length >= 56)
            {
                low = Math.Clamp(Avg(spectrum, 0, 8) * 4.0f, 0f, 1f);
                mid = Math.Clamp(Avg(spectrum, 10, 20) * 4.5f, 0f, 1f);
                high = Math.Clamp(Avg(spectrum, 34, 22) * 5.0f, 0f, 1f);
            }

            for (int i = 0; i < ledCount; i++)
            {
                float frac = ledCount == 1 ? 0.5f : i / (float)(ledCount - 1);
                float band = frac < 0.34f ? high : (frac < 0.67f ? mid : low);
                float intensity = Math.Clamp(0.14f + band * 0.86f + cursorBoost * 0.25f, 0f, 1f);
                Color zoneCol = frac < 0.34f ? Blend(accent, Colors.White, 0.25f) : (frac < 0.67f ? accent : Blend(accent, Color.FromRgb(0, 210, 255), 0.25f));
                Color c = Scale(zoneCol, intensity);
                if (clickBoost > 0.05f) c = Blend(c, Colors.White, clickBoost * 0.65f);
                colors.Add(c);
            }
        }

        private static void RenderCursorVelocity(List<Color> colors, int ledCount, Color accent, float pulse, MouseActivitySnapshot activity, DateTime utcNow)
        {
            float intensity = Math.Clamp(0.18f + activity.Velocity * 0.82f + pulse * 0.25f, 0f, 1f);
            Color hotCol = Blend(accent, Colors.White, Math.Clamp(activity.Velocity * 0.55f + activity.ClickFlash * 0.6f, 0f, 0.85f));
            double sec = (utcNow - DateTime.UnixEpoch).TotalSeconds;
            for (int i = 0; i < ledCount; i++)
            {
                float pos = ledCount == 1 ? 0.5f : i / (float)(ledCount - 1);
                float sweep = (float)(Math.Sin(sec * 2.5 + pos * Math.PI * 2.0) * 0.12 + 0.88);
                colors.Add(Scale(hotCol, Math.Clamp(intensity * sweep, 0f, 1f)));
            }
        }

        private static void RenderClickFlash(List<Color> colors, int ledCount, Color accent, float pulse, MouseActivitySnapshot activity)
        {
            float ambientBase = Math.Clamp(0.15f + pulse * 0.45f + activity.Velocity * 0.20f, 0f, 0.8f);
            Color baseCol = Scale(accent, ambientBase);
            Color finalCol = activity.ClickFlash > 0.02f ? Blend(baseCol, Colors.White, Math.Clamp(activity.ClickFlash, 0f, 1f)) : baseCol;
            for (int i = 0; i < ledCount; i++) colors.Add(finalCol);
        }

        private void RenderUnderglowWave(List<Color> colors, int ledCount, Color accent, float energy, float pulse, MouseActivitySnapshot activity, double dt)
        {
            double speed = 2.4 + energy * 4.5 + activity.Velocity * 5.0;
            _wavePhase = (_wavePhase + speed * dt) % (Math.PI * 2.0);
            for (int i = 0; i < ledCount; i++)
            {
                double phase = _wavePhase - (i * Math.PI * 2.0 / Math.Max(4, ledCount));
                double wave = Math.Sin(phase) * 0.5 + 0.5;
                float level = Math.Clamp((float)(0.16 + Math.Pow(wave, 1.5) * 0.84 + pulse * 0.25), 0f, 1f);
                Color c = Scale(accent, level);
                if (activity.ClickFlash > 0.05f) c = Blend(c, Colors.White, activity.ClickFlash * 0.6f);
                colors.Add(c);
            }
        }

        private static void RenderStaticAccent(List<Color> colors, int ledCount, Color accent, float clickBoost)
        {
            Color c = clickBoost > 0.05f ? Blend(accent, Colors.White, clickBoost * 0.45f) : accent;
            for (int i = 0; i < ledCount; i++) colors.Add(c);
        }

        private static float Avg(float[] arr, int start, int count)
        {
            float sum = 0f;
            int end = Math.Min(arr.Length, start + count);
            int actual = Math.Max(1, end - start);
            for (int i = start; i < end; i++) sum += arr[i];
            return sum / actual;
        }

        private static Color Scale(Color c, float factor)
        {
            float f = Math.Clamp(factor, 0f, 1f);
            return Color.FromRgb((byte)(c.R * f), (byte)(c.G * f), (byte)(c.B * f));
        }

        private static Color Blend(Color a, Color b, float t)
        {
            float k = Math.Clamp(t, 0f, 1f);
            return Color.FromRgb((byte)(a.R + (b.R - a.R) * k), (byte)(a.G + (b.G - a.G) * k), (byte)(a.B + (b.B - a.B) * k));
        }
    }
}
