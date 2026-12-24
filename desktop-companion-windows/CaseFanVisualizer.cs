using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows.Media;
using Color = System.Windows.Media.Color;

namespace GlyphixDesktopCompanion
{
    public static class FanPresetMaps
    {
        public static readonly string[] ModeDisplays =
        {
            "Radial VU Meter (Full Ring)",
            "Radial VU (Dual Symmetrical)",
            "Spinner (Glyph Ring)",
            "Multi-Fan Spectrum (EQ)",
            "Wave Ripple",
            "Bass Strobe"
        };

        public static readonly string[] ThemeDisplays =
        {
            "Glyph White",
            "Cyber Cyan",
            "Electric Purple",
            "Solar Orange",
            "Neon Magenta",
            "Ice Blue",
            "Deep Violet",
            "Reactive Rainbow",
            "Custom Spectrum Color..."
        };

        public static readonly string[] RingLedDisplays =
        {
            "8 LEDs",
            "12 LEDs",
            "16 LEDs (Standard)",
            "24 LEDs",
            "32 LEDs"
        };

        public static readonly string[] FanCountDisplays =
        {
            "1 Fan",
            "2 Fans",
            "3 Fans (Standard Case)",
            "4 Fans",
            "5 Fans",
            "6 Fans"
        };

        public static string ResolveMode(string? display) => display switch
        {
            "Radial VU Meter (Full Ring)" => "vu_meter",
            "Radial VU (Dual Symmetrical)" => "vu_meter_dual",
            "Spinner (Glyph Ring)" => "spinner",
            "Multi-Fan Spectrum (EQ)" => "spectrum",
            "Wave Ripple" => "ripple",
            "Bass Strobe" => "pulse",
            _ => "vu_meter"
        };

        public static string ResolveTheme(string? display) => display switch
        {
            "Glyph White" => "white",
            "Cyber Cyan" => "cyan",
            "Electric Purple" => "purple",
            "Solar Orange" => "orange",
            "Neon Magenta" => "magenta",
            "Ice Blue" => "ice_blue",
            "Deep Violet" => "violet",
            "Reactive Rainbow" => "rainbow",
            "Custom Spectrum Color..." => "custom",
            _ => "white"
        };

        public static Color GetPresetColor(string? themeOrDisplay, Color customColor)
        {
            string key = themeOrDisplay ?? "white";
            return key switch
            {
                "Glyph White" or "white" or "glyph_white" => Color.FromRgb(255, 255, 255),
                "Cyber Cyan" or "cyan" => Color.FromRgb(0, 210, 255),
                "Electric Purple" or "purple" => Color.FromRgb(168, 85, 247),
                "Solar Orange" or "orange" => Color.FromRgb(249, 115, 22),
                "Neon Magenta" or "magenta" => Color.FromRgb(236, 72, 153),
                "Ice Blue" or "ice_blue" => Color.FromRgb(56, 189, 248),
                "Deep Violet" or "violet" => Color.FromRgb(139, 92, 246),
                "Reactive Rainbow" or "rainbow" => Color.FromRgb(255, 0, 128),
                "Custom Spectrum Color..." or "custom" => customColor,
                _ => customColor
            };
        }

        public static int ResolveLedCount(string? display) => display switch
        {
            "8 LEDs" => 8,
            "12 LEDs" => 12,
            "16 LEDs (Standard)" => 16,
            "24 LEDs" => 24,
            "32 LEDs" => 32,
            _ => 16
        };

        public static int ResolveFanCount(string? display) => display switch
        {
            "1 Fan" => 1,
            "2 Fans" => 2,
            "3 Fans (Standard Case)" => 3,
            "4 Fans" => 4,
            "5 Fans" => 5,
            "6 Fans" => 6,
            _ => 1
        };
    }

    public class CaseFanVisualizer
    {
        private float _vuLevel;
        private float _peakLed;
        private DateTime _peakHoldUntil = DateTime.MinValue;
        private double _angle;
        private double _ripplePhase;
        private DateTime _lastTime = DateTime.UtcNow;

        private readonly float[] _bandLevels = new float[3];
        private readonly float[] _bandPeaks = new float[3];
        private readonly DateTime[] _bandHolds = new DateTime[3];

        public CaseFanVisualizer()
        {
            for (int i = 0; i < 3; i++) _bandHolds[i] = DateTime.MinValue;
        }

        public List<Color> RenderFanRing(
            int numLeds,
            float rawLevel,
            float energy,
            float pulse,
            string mode,
            string theme,
            Color customColor,
            bool clockwise,
            float speedMult,
            int fanIdx,
            int totalFans,
            float[]? spectrum,
            float decayRate)
        {
            var now = DateTime.UtcNow;
            double dt = Math.Clamp((now - _lastTime).TotalSeconds, 0.001, 0.08);
            _lastTime = now;
            numLeds = Math.Max(4, numLeds);

            Color baseColor = ResolveThemeColor(theme, customColor, now, fanIdx, totalFans, pulse);
            var colors = new List<Color>(numLeds);

            switch ((mode ?? "vu_meter").ToLowerInvariant())
            {
                case "spinner":
                    RenderSpinner(colors, numLeds, energy, pulse, baseColor, clockwise, speedMult, fanIdx, dt);
                    break;
                case "vu_meter":
                    RenderVUMeter(colors, numLeds, rawLevel, baseColor, clockwise, decayRate, dt, now);
                    break;
                case "vu_meter_dual":
                    RenderVUMeterDual(colors, numLeds, rawLevel, baseColor, decayRate, dt, now);
                    break;
                case "spectrum":
                    RenderSpectrum(colors, numLeds, spectrum, pulse, rawLevel, baseColor, clockwise, fanIdx, totalFans, dt, now);
                    break;
                case "ripple":
                    RenderRipple(colors, numLeds, pulse, baseColor, fanIdx, totalFans, dt);
                    break;
                case "pulse":
                default:
                    RenderPulse(colors, numLeds, pulse, baseColor);
                    break;
            }

            return colors;
        }

        public static Color ResolveThemeColor(string? theme, Color customColor, DateTime utcNow, int fanIdx, int totalFans, float pulse)
        {
            string key = (theme ?? "white").ToLowerInvariant();
            if (key == "rainbow" || key == "reactive rainbow")
            {
                double seconds = (utcNow - DateTime.UnixEpoch).TotalSeconds;
                double hue = (seconds * 0.35 + fanIdx * (1.0 / Math.Max(1, totalFans)) + pulse * 0.15) % 1.0;
                if (hue < 0) hue += 1.0;
                return HsvToColor(hue, 0.95, 1.0);
            }
            return FanPresetMaps.GetPresetColor(theme, customColor);
        }

        public static Color HsvToColor(double h, double s, double v)
        {
            double c = v * s;
            double hh = (h % 1.0) * 6.0;
            double x = c * (1.0 - Math.Abs(hh % 2.0 - 1.0));
            double r1, g1, b1;
            if (hh < 1) { r1 = c; g1 = x; b1 = 0; }
            else if (hh < 2) { r1 = x; g1 = c; b1 = 0; }
            else if (hh < 3) { r1 = 0; g1 = c; b1 = x; }
            else if (hh < 4) { r1 = 0; g1 = x; b1 = c; }
            else if (hh < 5) { r1 = x; g1 = 0; b1 = c; }
            else { r1 = c; g1 = 0; b1 = x; }

            double m = v - c;
            return Color.FromRgb(
                (byte)Math.Clamp((r1 + m) * 255.0, 0, 255),
                (byte)Math.Clamp((g1 + m) * 255.0, 0, 255),
                (byte)Math.Clamp((b1 + m) * 255.0, 0, 255));
        }

        private void RenderSpinner(List<Color> colors, int numLeds, float energy, float pulse, Color baseColor, bool clockwise, float speedMult, int fanIdx, double dt)
        {
            double speed = (2.5 + energy * 9.0 + pulse * 7.0) * speedMult;
            double dirMult = clockwise ? 1.0 : -1.0;
            _angle = (_angle + dirMult * speed * dt) % (2.0 * Math.PI);
            if (_angle < 0) _angle += 2.0 * Math.PI;
            double fanAngle = (_angle + fanIdx * (0.5 * Math.PI)) % (2.0 * Math.PI);

            const double tailLen = Math.PI * 1.2;
            for (int i = 0; i < numLeds; i++)
            {
                double phi = (2.0 * Math.PI * i) / numLeds;
                double diff = clockwise ? (fanAngle - phi) : (phi - fanAngle);
                while (diff < 0) diff += 2.0 * Math.PI;
                diff %= 2.0 * Math.PI;

                double brightness = diff <= tailLen ? Math.Pow(1.0 - diff / tailLen, 1.6) : 0.0;
                brightness = Math.Clamp(brightness + pulse * 0.45, 0.0, 1.0);
                colors.Add(Color.FromRgb((byte)(baseColor.R * brightness), (byte)(baseColor.G * brightness), (byte)(baseColor.B * brightness)));
            }
        }

        private void RenderVUMeter(List<Color> colors, int numLeds, float rawLevel, Color baseColor, bool clockwise, float decayRate, double dt, DateTime now)
        {
            float target = Math.Clamp(rawLevel, 0f, 1f);
            if (target > _vuLevel) _vuLevel = _vuLevel * 0.25f + target * 0.75f;
            else _vuLevel = Math.Max(0f, _vuLevel * Math.Clamp(decayRate, 0.75f, 0.98f));

            int activeCount = (int)Math.Round(_vuLevel * numLeds);
            if (activeCount >= _peakLed)
            {
                _peakLed = activeCount;
                _peakHoldUntil = now.AddSeconds(0.25);
            }
            else if (now > _peakHoldUntil)
            {
                _peakLed = (float)Math.Max(0, _peakLed - 14.0 * dt);
            }
            int peakIdx = (int)_peakLed;

            for (int i = 0; i < numLeds; i++)
            {
                int fillIdx = clockwise ? i : ((numLeds - i) % numLeds);
                if (fillIdx < activeCount)
                {
                    float frac = fillIdx / (float)Math.Max(1, numLeds - 1);
                    colors.Add(GetMeterColor(frac, baseColor));
                }
                else if (fillIdx == peakIdx && peakIdx > 0)
                {
                    colors.Add(Colors.White);
                }
                else
                {
                    colors.Add(Colors.Black);
                }
            }
        }

        private void RenderVUMeterDual(List<Color> colors, int numLeds, float rawLevel, Color baseColor, float decayRate, double dt, DateTime now)
        {
            float target = Math.Clamp(rawLevel, 0f, 1f);
            if (target > _vuLevel) _vuLevel = _vuLevel * 0.25f + target * 0.75f;
            else _vuLevel = Math.Max(0f, _vuLevel * Math.Clamp(decayRate, 0.75f, 0.98f));

            int half = Math.Max(2, numLeds / 2);
            int activeHalf = (int)Math.Round(_vuLevel * half);
            if (activeHalf >= _peakLed)
            {
                _peakLed = activeHalf;
                _peakHoldUntil = now.AddSeconds(0.25);
            }
            else if (now > _peakHoldUntil)
            {
                _peakLed = (float)Math.Max(0, _peakLed - 10.0 * dt);
            }
            int peakHalf = (int)_peakLed;

            for (int i = 0; i < numLeds; i++)
            {
                int pos = i < half ? i : (numLeds - 1 - i);
                if (pos < activeHalf)
                {
                    float frac = pos / (float)Math.Max(1, half - 1);
                    colors.Add(GetMeterColor(frac, baseColor));
                }
                else if (pos == peakHalf && peakHalf > 0)
                {
                    colors.Add(Colors.White);
                }
                else
                {
                    colors.Add(Colors.Black);
                }
            }
        }

        private void RenderSpectrum(List<Color> colors, int numLeds, float[]? spectrum, float pulse, float rawLevel, Color baseColor, bool clockwise, int fanIdx, int totalFans, double dt, DateTime now)
        {
            float bRaw, mRaw, hRaw;
            if (spectrum != null && spectrum.Length >= 58)
            {
                bRaw = AverageSlice(spectrum, 0, 6) * 3.5f;
                mRaw = AverageSlice(spectrum, 8, 20) * 4.0f;
                hRaw = AverageSlice(spectrum, 32, 26) * 4.5f;
            }
            else
            {
                bRaw = pulse;
                mRaw = rawLevel;
                hRaw = rawLevel * 0.8f;
            }

            float[] targets = { Math.Clamp(bRaw, 0f, 1f), Math.Clamp(mRaw, 0f, 1f), Math.Clamp(hRaw, 0f, 1f) };
            Color[] bandColors = { Colors.White, Color.FromRgb(0, 210, 255), Color.FromRgb(168, 85, 247) };

            if (totalFans > 1)
            {
                int bIdx = fanIdx % 3;
                float tgt = targets[bIdx];
                if (tgt > _bandLevels[bIdx]) _bandLevels[bIdx] = _bandLevels[bIdx] * 0.25f + tgt * 0.75f;
                else _bandLevels[bIdx] = Math.Max(0f, _bandLevels[bIdx] * 0.85f);

                int active = (int)Math.Round(_bandLevels[bIdx] * numLeds);
                if (active >= _bandPeaks[bIdx]) { _bandPeaks[bIdx] = active; _bandHolds[bIdx] = now.AddSeconds(0.25); }
                else if (now > _bandHolds[bIdx]) _bandPeaks[bIdx] = (float)Math.Max(0, _bandPeaks[bIdx] - 12.0 * dt);
                int peak = (int)_bandPeaks[bIdx];

                Color col = (baseColor == Colors.White) ? bandColors[bIdx] : baseColor;
                for (int i = 0; i < numLeds; i++)
                {
                    int fillIdx = clockwise ? i : ((numLeds - i) % numLeds);
                    if (fillIdx < active) colors.Add(GetMeterColor(fillIdx / (float)Math.Max(1, numLeds - 1), col));
                    else if (fillIdx == peak && peak > 0) colors.Add(Colors.White);
                    else colors.Add(Colors.Black);
                }
            }
            else
            {
                int sectorSize = Math.Max(1, numLeds / 3);
                for (int i = 0; i < numLeds; i++)
                {
                    int sIdx = Math.Min(2, i / sectorSize);
                    int offset = i - sIdx * sectorSize;
                    int secLen = (sIdx < 2) ? sectorSize : (numLeds - 2 * sectorSize);
                    int active = (int)Math.Round(targets[sIdx] * secLen);
                    if (offset < active) colors.Add((baseColor == Colors.White) ? bandColors[sIdx] : baseColor);
                    else colors.Add(Colors.Black);
                }
            }
        }

        private static float AverageSlice(float[] arr, int start, int count)
        {
            float sum = 0f;
            int end = Math.Min(arr.Length, start + count);
            int actual = Math.Max(1, end - start);
            for (int i = start; i < end; i++) sum += arr[i];
            return sum / actual;
        }

        private void RenderRipple(List<Color> colors, int numLeds, float pulse, Color baseColor, int fanIdx, int totalFans, double dt)
        {
            _ripplePhase = (_ripplePhase + (3.0 + pulse * 6.0) * dt) % (totalFans + 1);
            double dist = Math.Abs(_ripplePhase - fanIdx);
            double waveInt = Math.Max(Math.Pow(Math.Clamp(1.0 - dist, 0.0, 1.0), 2.0), pulse * 0.3);
            for (int i = 0; i < numLeds; i++)
                colors.Add(Color.FromRgb((byte)(baseColor.R * waveInt), (byte)(baseColor.G * waveInt), (byte)(baseColor.B * waveInt)));
        }

        private void RenderPulse(List<Color> colors, int numLeds, float pulse, Color baseColor)
        {
            float p = Math.Clamp(pulse * 1.2f, 0f, 1f);
            for (int i = 0; i < numLeds; i++)
                colors.Add(Color.FromRgb((byte)(baseColor.R * p), (byte)(baseColor.G * p), (byte)(baseColor.B * p)));
        }

        private static Color GetMeterColor(float frac, Color baseColor)
        {
            if (baseColor == Colors.White)
            {
                byte val = (byte)(100 + frac * 155);
                return Color.FromRgb(val, val, val);
            }

            if (frac < 0.65f) return Color.FromRgb((byte)(baseColor.R * 0.7), (byte)(baseColor.G * 0.7), (byte)(baseColor.B * 0.7));
            if (frac < 0.88f) return baseColor;

            float blend = (frac - 0.88f) / 0.12f;
            return Color.FromRgb(
                (byte)(baseColor.R * (1 - blend) + 255 * blend),
                (byte)(baseColor.G * (1 - blend) + 255 * blend),
                (byte)(baseColor.B * (1 - blend) + 255 * blend));
        }
    }
}
