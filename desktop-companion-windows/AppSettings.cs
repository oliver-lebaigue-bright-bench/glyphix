using System;
using System.Collections.Generic;
using System.IO;
using System.Text.Json;
using System.Windows.Media;
using Color = System.Windows.Media.Color;

namespace GlyphixDesktopCompanion
{
    public class PersistedHeaderConfig
    {
        public string ModeDisplay { get; set; } = "Radial VU Meter (Full Ring)";
        public string ThemeDisplay { get; set; } = "Glyph White";
        public string CustomHex { get; set; } = "#FFFFFF";
        public string RingLedDisplay { get; set; } = "16 LEDs (Standard)";
        public string FanCountDisplay { get; set; } = "1 Fan";
        public bool Clockwise { get; set; } = true;
        public float Speed { get; set; } = 1.0f;
        public bool Enabled { get; set; } = true;

        public HeaderConfig ToHeaderConfig()
        {
            return new HeaderConfig
            {
                Mode = FanPresetMaps.ResolveMode(ModeDisplay),
                Theme = FanPresetMaps.ResolveTheme(ThemeDisplay),
                CustomColor = ParseHexColor(CustomHex, Colors.White),
                FanRingSize = FanPresetMaps.ResolveLedCount(RingLedDisplay),
                FanCount = FanPresetMaps.ResolveFanCount(FanCountDisplay),
                Clockwise = Clockwise,
                Speed = Math.Clamp(Speed, 0.2f, 3.0f),
                Enabled = Enabled
            };
        }

        public PersistedHeaderConfig Clone()
        {
            return new PersistedHeaderConfig
            {
                ModeDisplay = ModeDisplay,
                ThemeDisplay = ThemeDisplay,
                CustomHex = CustomHex,
                RingLedDisplay = RingLedDisplay,
                FanCountDisplay = FanCountDisplay,
                Clockwise = Clockwise,
                Speed = Speed,
                Enabled = Enabled
            };
        }

        public static Color ParseHexColor(string? hex, Color fallback)
        {
            if (string.IsNullOrWhiteSpace(hex)) return fallback;
            string clean = hex.Trim().TrimStart('#');
            if (clean.Length == 6 &&
                byte.TryParse(clean[0..2], System.Globalization.NumberStyles.HexNumber, null, out byte r) &&
                byte.TryParse(clean[2..4], System.Globalization.NumberStyles.HexNumber, null, out byte g) &&
                byte.TryParse(clean[4..6], System.Globalization.NumberStyles.HexNumber, null, out byte b))
            {
                return Color.FromRgb(r, g, b);
            }
            return fallback;
        }

        public static string ToHex(Color c) => $"#{c.R:X2}{c.G:X2}{c.B:X2}";
    }

    public class AppSettings
    {
        public string Direction { get; set; } = "PHONE_TO_PC";
        public string PhoneIp { get; set; } = "";
        public string AudioDeviceId { get; set; } = "";
        public bool OpenRgbEnabled { get; set; } = false;
        public bool TypingSuppression { get; set; } = true;
        public double Sensitivity { get; set; } = 1.0;
        public double Decay { get; set; } = 0.82;
        public string SelectedHeader { get; set; } = "All Connected ARGB (Sync All)";
        public string ThemeName { get; set; } = "Default";
        public string FontName { get; set; } = "Segoe UI";
        public double RgbBrightness { get; set; } = 1.0;
        public string OpenRgbHost { get; set; } = "127.0.0.1";
        public int OpenRgbPort { get; set; } = 6742;
        public bool MouseRgbEnabled { get; set; } = true;
        public string MouseEffectDisplay { get; set; } = "Audio Pulse";
        public bool MouseSyncColorWithTheme { get; set; } = true;
        public string MouseCustomHex { get; set; } = "#D5FC2D";
        public bool MouseCursorReactivity { get; set; } = true;
        public List<string> DisabledOpenRgbDevices { get; set; } = new();
        public Dictionary<string, PersistedHeaderConfig> HeaderConfigs { get; set; } = new();

        private static string SettingsFilePath =>
            Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Glyphix",
                "desktop-companion-settings.json");

        private static readonly JsonSerializerOptions JsonOptions = new()
        {
            WriteIndented = true
        };

        public static AppSettings Load()
        {
            try
            {
                string path = SettingsFilePath;
                if (File.Exists(path))
                {
                    string json = File.ReadAllText(path);
                    var loaded = JsonSerializer.Deserialize<AppSettings>(json, JsonOptions);
                    if (loaded != null)
                    {
                        loaded.Sensitivity = Math.Clamp(loaded.Sensitivity, 0.1, 3.0);
                        loaded.Decay = Math.Clamp(loaded.Decay, 0.5, 0.99);
                        loaded.RgbBrightness = Math.Clamp(loaded.RgbBrightness <= 0 ? 1.0 : loaded.RgbBrightness, 0.1, 1.0);
                        loaded.OpenRgbHost = string.IsNullOrWhiteSpace(loaded.OpenRgbHost) ? "127.0.0.1" : loaded.OpenRgbHost.Trim();
                        loaded.OpenRgbPort = loaded.OpenRgbPort is > 0 and <= 65535 ? loaded.OpenRgbPort : 6742;
                        loaded.MouseEffectDisplay = string.IsNullOrWhiteSpace(loaded.MouseEffectDisplay) ? "Audio Pulse" : loaded.MouseEffectDisplay;
                        loaded.MouseCustomHex = string.IsNullOrWhiteSpace(loaded.MouseCustomHex) ? "#D5FC2D" : loaded.MouseCustomHex;
                        if (string.IsNullOrWhiteSpace(loaded.FontName) ||
                            string.Equals(loaded.FontName, "NDot", StringComparison.OrdinalIgnoreCase) ||
                            string.Equals(loaded.FontName, "NType", StringComparison.OrdinalIgnoreCase) ||
                            string.Equals(loaded.FontName, "Rondana", StringComparison.OrdinalIgnoreCase) ||
                            string.Equals(loaded.FontName, "System", StringComparison.OrdinalIgnoreCase))
                        {
                            loaded.FontName = "Segoe UI";
                        }
                        loaded.DisabledOpenRgbDevices ??= new List<string>();
                        loaded.HeaderConfigs ??= new Dictionary<string, PersistedHeaderConfig>();
                        return loaded;
                    }
                }
            }
            catch { }

            return new AppSettings();
        }

        public void Save()
        {
            try
            {
                string path = SettingsFilePath;
                string? dir = Path.GetDirectoryName(path);
                if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
                string json = JsonSerializer.Serialize(this, JsonOptions);
                File.WriteAllText(path, json);
            }
            catch { }
        }
    }
}
