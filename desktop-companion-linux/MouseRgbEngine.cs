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
    /// Native Linux X11/XWayland cursor velocity & mouse button tracker via libX11.so.6.
    /// Gracefully falls back to calm idle state on pure Wayland sessions without crashing.
    /// </summary>
    public sealed class MouseActivityTracker : IDisposable
    {
        private readonly object _lock = new();
        private IntPtr _display;
        private IntPtr _rootWindow;
        private bool _x11Unavailable;
        private int _lastX;
        private int _lastY;
        private bool _hasLastPos;
        private bool _wasButtonDown;
        private float _velocity;
        private float _clickFlash;
        private DateTime _lastPollUtc = DateTime.UtcNow;

        [DllImport("libX11.so.6")]
        private static extern IntPtr XOpenDisplay(IntPtr display);

        [DllImport("libX11.so.6")]
        private static extern int XCloseDisplay(IntPtr display);

        [DllImport("libX11.so.6")]
        private static extern IntPtr XDefaultRootWindow(IntPtr display);

        [DllImport("libX11.so.6")]
        private static extern bool XQueryPointer(
            IntPtr display,
            IntPtr window,
            out IntPtr rootReturn,
            out IntPtr childReturn,
            out int rootX,
            out int rootY,
            out int winX,
            out int winY,
            out uint maskReturn);

        [DllImport("libX11.so.6")]
        private static extern int XQueryKeymap(IntPtr display, byte[] keysReturn);

        private const uint Button1Mask = 1 << 8;
        private const uint Button3Mask = 1 << 10;

        private readonly byte[] _prevKeymap = new byte[32];
        private readonly byte[] _currKeymap = new byte[32];
        private bool _hasKeymap;

        private bool EnsureX11()
        {
            if (!OperatingSystem.IsLinux()) return false;
            if (_display != IntPtr.Zero) return true;
            if (_x11Unavailable) return false;

            try
            {
                _display = XOpenDisplay(IntPtr.Zero);
                if (_display != IntPtr.Zero)
                {
                    _rootWindow = XDefaultRootWindow(_display);
                    return true;
                }
            }
            catch { }

            _x11Unavailable = true;
            return false;
        }

        public MouseActivitySnapshot Poll()
        {
            lock (_lock)
            {
                var now = DateTime.UtcNow;
                double dt = Math.Clamp((now - _lastPollUtc).TotalSeconds, 0.005, 0.1);
                _lastPollUtc = now;

                if (EnsureX11())
                {
                    try
                    {
                        if (XQueryPointer(_display, _rootWindow, out _, out _, out int rx, out int ry, out _, out _, out uint mask))
                        {
                            if (_hasLastPos)
                            {
                                double dx = rx - _lastX;
                                double dy = ry - _lastY;
                                float speed = (float)(Math.Sqrt(dx * dx + dy * dy) / dt);
                                float instant = Math.Clamp(speed / 2200f, 0f, 1f);
                                _velocity = instant > _velocity
                                    ? _velocity * 0.35f + instant * 0.65f
                                    : Math.Max(0f, _velocity - (float)(2.4 * dt));
                            }
                            _lastX = rx;
                            _lastY = ry;
                            _hasLastPos = true;

                            bool btnDown = (mask & (Button1Mask | Button3Mask)) != 0;
                            if (btnDown && !_wasButtonDown) _clickFlash = 1.0f;
                            else _clickFlash = Math.Max(0f, _clickFlash - (float)(3.8 * dt));
                            _wasButtonDown = btnDown;

                            return new MouseActivitySnapshot(_velocity, _clickFlash, Math.Clamp(rx / 1920f, 0f, 1f), Math.Clamp(ry / 1080f, 0f, 1f));
                        }
                    }
                    catch { _x11Unavailable = true; }
                }

                _velocity = Math.Max(0f, _velocity - (float)(2.4 * dt));
                _clickFlash = Math.Max(0f, _clickFlash - (float)(3.8 * dt));
                return new MouseActivitySnapshot(_velocity, _clickFlash, 0.5f, 0.5f);
            }
        }

        public bool CheckKeyActivity()
        {
            lock (_lock)
            {
                if (!EnsureX11()) return false;
                try
                {
                    XQueryKeymap(_display, _currKeymap);
                    bool changed = false;
                    if (_hasKeymap)
                    {
                        for (int i = 0; i < 32; i++)
                        {
                            if ((_currKeymap[i] & ~_prevKeymap[i]) != 0)
                            {
                                changed = true;
                                break;
                            }
                        }
                    }
                    Buffer.BlockCopy(_currKeymap, 0, _prevKeymap, 0, 32);
                    _hasKeymap = true;
                    return changed;
                }
                catch { return false; }
            }
        }

        public void Dispose()
        {
            lock (_lock)
            {
                if (_display != IntPtr.Zero)
                {
                    try { XCloseDisplay(_display); } catch { }
                    _display = IntPtr.Zero;
                }
            }
        }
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
