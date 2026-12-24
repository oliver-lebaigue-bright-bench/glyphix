using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Windows.Media;
using Color = System.Windows.Media.Color;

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
    /// Lightweight, hook-free mouse cursor velocity and click tracker using GetCursorPos & GetAsyncKeyState.
    /// Zero input latency or system hook overhead.
    /// </summary>
    public sealed class MouseActivityTracker
    {
        private readonly object _lock = new();
        private POINT _lastPos;
        private bool _hasLastPos;
        private bool _wasLeftDown;
        private bool _wasRightDown;
        private float _velocity;
        private float _clickFlash;
        private DateTime _lastPollUtc = DateTime.UtcNow;

        [StructLayout(LayoutKind.Sequential)]
        private struct POINT { public int X; public int Y; }

        [DllImport("user32.dll")]
        private static extern bool GetCursorPos(out POINT lpPoint);

        [DllImport("user32.dll")]
        private static extern short GetAsyncKeyState(int vKey);

        [DllImport("user32.dll")]
        private static extern int GetSystemMetrics(int nIndex);

        private const int VK_LBUTTON = 0x01;
        private const int VK_RBUTTON = 0x02;
        private const int SM_CXVIRTUALSCREEN = 78;
        private const int SM_CYVIRTUALSCREEN = 79;

        public MouseActivitySnapshot Poll()
        {
            lock (_lock)
            {
                var now = DateTime.UtcNow;
                double dt = Math.Clamp((now - _lastPollUtc).TotalSeconds, 0.005, 0.1);
                _lastPollUtc = now;

                float normX = 0.5f;
                float normY = 0.5f;

                if (GetCursorPos(out POINT pt))
                {
                    int sw = Math.Max(1, GetSystemMetrics(SM_CXVIRTUALSCREEN));
                    int sh = Math.Max(1, GetSystemMetrics(SM_CYVIRTUALSCREEN));
                    normX = Math.Clamp((float)pt.X / sw, 0f, 1f);
                    normY = Math.Clamp((float)pt.Y / sh, 0f, 1f);

                    if (_hasLastPos)
                    {
                        double dx = pt.X - _lastPos.X;
                        double dy = pt.Y - _lastPos.Y;
                        double dist = Math.Sqrt(dx * dx + dy * dy);
                        float speedPxPerSec = (float)(dist / dt);
                        float instant = Math.Clamp(speedPxPerSec / 2200f, 0f, 1f);

                        if (instant > _velocity)
                            _velocity = _velocity * 0.35f + instant * 0.65f;
                        else
                            _velocity = Math.Max(0f, _velocity - (float)(2.4 * dt));
                    }

                    _lastPos = pt;
                    _hasLastPos = true;
                }

                bool leftDown = (GetAsyncKeyState(VK_LBUTTON) & 0x8000) != 0;
                bool rightDown = (GetAsyncKeyState(VK_RBUTTON) & 0x8000) != 0;

                if ((leftDown && !_wasLeftDown) || (rightDown && !_wasRightDown))
                {
                    _clickFlash = 1.0f;
                }
                else
                {
                    _clickFlash = Math.Max(0f, _clickFlash - (float)(3.8 * dt));
                }

                _wasLeftDown = leftDown;
                _wasRightDown = rightDown;

                return new MouseActivitySnapshot(_velocity, _clickFlash, normX, normY);
            }
        }
    }

    /// <summary>
    /// Computes per-LED colors for OpenRGB mice and mousemats (scroll wheel, logo, underglow strips)
    /// combining audio FFT/bass energy with live cursor movement velocity and clicks.
    /// </summary>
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

        private static void RenderAudioPulse(
            List<Color> colors,
            int ledCount,
            Color accent,
            float rawLevel,
            float pulse,
            float cursorBoost,
            float clickBoost)
        {
            float level = Math.Clamp(0.16f + pulse * 0.84f + rawLevel * 0.25f + cursorBoost * 0.35f, 0f, 1f);
            Color baseCol = Scale(accent, level);
            Color finalCol = clickBoost > 0.05f ? Blend(baseCol, Colors.White, clickBoost * 0.75f) : baseCol;

            for (int i = 0; i < ledCount; i++)
                colors.Add(finalCol);
        }

        private static void RenderSpectrumFlow(
            List<Color> colors,
            int ledCount,
            Color accent,
            float rawLevel,
            float pulse,
            float[]? spectrum,
            float cursorBoost,
            float clickBoost)
        {
            float low = pulse;
            float mid = rawLevel;
            float high = rawLevel * 0.85f;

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

                // Subtle hue shift across wheel -> logo -> underglow for multi-zone depth
                Color zoneCol = frac < 0.34f
                    ? Blend(accent, Colors.White, 0.25f)
                    : (frac < 0.67f ? accent : Blend(accent, Color.FromRgb(0, 210, 255), 0.25f));

                Color c = Scale(zoneCol, intensity);
                if (clickBoost > 0.05f) c = Blend(c, Colors.White, clickBoost * 0.65f);
                colors.Add(c);
            }
        }

        private static void RenderCursorVelocity(
            List<Color> colors,
            int ledCount,
            Color accent,
            float pulse,
            MouseActivitySnapshot activity,
            DateTime utcNow)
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

        private static void RenderClickFlash(
            List<Color> colors,
            int ledCount,
            Color accent,
            float pulse,
            MouseActivitySnapshot activity)
        {
            float ambientBase = Math.Clamp(0.15f + pulse * 0.45f + activity.Velocity * 0.20f, 0f, 0.8f);
            Color baseCol = Scale(accent, ambientBase);
            Color finalCol = activity.ClickFlash > 0.02f
                ? Blend(baseCol, Colors.White, Math.Clamp(activity.ClickFlash, 0f, 1f))
                : baseCol;

            for (int i = 0; i < ledCount; i++)
                colors.Add(finalCol);
        }

        private void RenderUnderglowWave(
            List<Color> colors,
            int ledCount,
            Color accent,
            float energy,
            float pulse,
            MouseActivitySnapshot activity,
            double dt)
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
            for (int i = 0; i < ledCount; i++)
                colors.Add(c);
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
            return Color.FromRgb(
                (byte)(a.R + (b.R - a.R) * k),
                (byte)(a.G + (b.G - a.G) * k),
                (byte)(a.B + (b.B - a.B) * k));
        }
    }
}
