using System;
using System.Collections.Generic;
using Avalonia.Controls;
using Avalonia.Media;

namespace GlyphixDesktopCompanion
{
    public sealed class GlyphixThemePalette
    {
        public string Name { get; init; } = "Default";
        public string Subtitle { get; init; } = "M3 Tonal Dark & Glyph Green";
        public bool IsGlass { get; init; }

        public Color Background { get; init; }
        public Color SurfaceLowest { get; init; }
        public Color SurfaceLow { get; init; }
        public Color SurfaceContainer { get; init; }
        public Color SurfaceHigh { get; init; }
        public Color SurfaceVariant { get; init; }
        public Color Outline { get; init; }
        public Color OutlineSubtle { get; init; }

        public Color Primary { get; init; }
        public Color OnPrimary { get; init; }
        public Color PrimaryContainer { get; init; }
        public Color OnPrimaryContainer { get; init; }

        public Color SecondaryContainer { get; init; }
        public Color OnSecondaryContainer { get; init; }

        public Color Error { get; init; }
        public Color OnError { get; init; }

        public Color OnSurface { get; init; }
        public Color OnSurfaceVariant { get; init; }
        public Color Muted { get; init; }

        public Color NavPillBg { get; init; }
        public Color NavPillBorder { get; init; }
        public Color NavActiveIndicator { get; init; }
    }

    public static class ThemeManager
    {
        public static readonly string[] ThemeNames =
        {
            "Default",
            "Nothing",
            "Nothing Red",
            "Glass",
            "Monster Classic",
            "Liquorice Black"
        };

        public static readonly string[] FontNames =
        {
            "Inter",
            "NType",
            "Rondana"
        };

        private sealed class BrushAnimationState
        {
            public required SolidColorBrush Brush { get; init; }
            public Color From { get; set; }
            public Color To { get; set; }
            public double ElapsedSec { get; set; }
            public double DurationSec { get; set; }
        }

        private static readonly Dictionary<SolidColorBrush, BrushAnimationState> ActiveAnimations = new();

        private static readonly Dictionary<string, GlyphixThemePalette> Palettes = new(StringComparer.OrdinalIgnoreCase)
        {
            ["Default"] = new GlyphixThemePalette
            {
                Name = "Default",
                Subtitle = "M3 Tonal Dark & Glyph Green",
                Background = Color.FromRgb(0x0D, 0x0F, 0x0B),
                SurfaceLowest = Color.FromRgb(0x11, 0x13, 0x0E),
                SurfaceLow = Color.FromRgb(0x17, 0x1A, 0x13),
                SurfaceContainer = Color.FromRgb(0x1E, 0x22, 0x19),
                SurfaceHigh = Color.FromRgb(0x27, 0x2C, 0x20),
                SurfaceVariant = Color.FromRgb(0x2D, 0x33, 0x26),
                Outline = Color.FromRgb(0x46, 0x4E, 0x3D),
                OutlineSubtle = Color.FromArgb(0x55, 0x46, 0x4E, 0x3D),
                Primary = Color.FromRgb(0xD5, 0xFC, 0x2D),
                OnPrimary = Color.FromRgb(0x19, 0x20, 0x00),
                PrimaryContainer = Color.FromRgb(0x36, 0x42, 0x10),
                OnPrimaryContainer = Color.FromRgb(0xE8, 0xFF, 0x8A),
                SecondaryContainer = Color.FromRgb(0x29, 0x30, 0x1F),
                OnSecondaryContainer = Color.FromRgb(0xDC, 0xE6, 0xC8),
                Error = Color.FromRgb(0xFF, 0x54, 0x49),
                OnError = Color.FromRgb(0x3B, 0x00, 0x01),
                OnSurface = Color.FromRgb(0xF1, 0xF3, 0xEA),
                OnSurfaceVariant = Color.FromRgb(0xB9, 0xC2, 0xAB),
                Muted = Color.FromRgb(0x81, 0x8A, 0x76),
                NavPillBg = Color.FromRgb(0x13, 0x16, 0x10),
                NavPillBorder = Color.FromArgb(0x45, 0xD5, 0xFC, 0x2D),
                NavActiveIndicator = Color.FromRgb(0x33, 0x3F, 0x13)
            },
            ["Nothing"] = new GlyphixThemePalette
            {
                Name = "Nothing",
                Subtitle = "M3 Monochrome Minimalist",
                Background = Color.FromRgb(0x0E, 0x0E, 0x10),
                SurfaceLowest = Color.FromRgb(0x12, 0x12, 0x15),
                SurfaceLow = Color.FromRgb(0x18, 0x18, 0x1B),
                SurfaceContainer = Color.FromRgb(0x20, 0x20, 0x24),
                SurfaceHigh = Color.FromRgb(0x2A, 0x2A, 0x2F),
                SurfaceVariant = Color.FromRgb(0x32, 0x32, 0x38),
                Outline = Color.FromRgb(0x52, 0x52, 0x5B),
                OutlineSubtle = Color.FromArgb(0x50, 0x52, 0x52, 0x5B),
                Primary = Color.FromRgb(0xF5, 0xF5, 0xF4),
                OnPrimary = Color.FromRgb(0x12, 0x12, 0x14),
                PrimaryContainer = Color.FromRgb(0x34, 0x34, 0x3A),
                OnPrimaryContainer = Color.FromRgb(0xFA, 0xFA, 0xF9),
                SecondaryContainer = Color.FromRgb(0x27, 0x27, 0x2C),
                OnSecondaryContainer = Color.FromRgb(0xE4, 0xE4, 0xE7),
                Error = Color.FromRgb(0xF2, 0x62, 0x65),
                OnError = Color.FromRgb(0x2B, 0x04, 0x05),
                OnSurface = Color.FromRgb(0xF5, 0xF5, 0xF4),
                OnSurfaceVariant = Color.FromRgb(0xB4, 0xB4, 0xBC),
                Muted = Color.FromRgb(0x7E, 0x7E, 0x88),
                NavPillBg = Color.FromRgb(0x14, 0x14, 0x17),
                NavPillBorder = Color.FromArgb(0x40, 0xF5, 0xF5, 0xF4),
                NavActiveIndicator = Color.FromRgb(0x32, 0x32, 0x38)
            },
            ["Nothing Red"] = new GlyphixThemePalette
            {
                Name = "Nothing Red",
                Subtitle = "M3 Tonal Crimson & Dark",
                Background = Color.FromRgb(0x11, 0x0C, 0x0D),
                SurfaceLowest = Color.FromRgb(0x15, 0x0F, 0x10),
                SurfaceLow = Color.FromRgb(0x1C, 0x14, 0x15),
                SurfaceContainer = Color.FromRgb(0x25, 0x1A, 0x1C),
                SurfaceHigh = Color.FromRgb(0x30, 0x22, 0x24),
                SurfaceVariant = Color.FromRgb(0x38, 0x27, 0x2A),
                Outline = Color.FromRgb(0x5E, 0x42, 0x45),
                OutlineSubtle = Color.FromArgb(0x55, 0x5E, 0x42, 0x45),
                Primary = Color.FromRgb(0xFF, 0x4A, 0x52),
                OnPrimary = Color.FromRgb(0x2D, 0x00, 0x03),
                PrimaryContainer = Color.FromRgb(0x5C, 0x16, 0x1B),
                OnPrimaryContainer = Color.FromRgb(0xFF, 0xD6, 0xD8),
                SecondaryContainer = Color.FromRgb(0x3B, 0x22, 0x25),
                OnSecondaryContainer = Color.FromRgb(0xF5, 0xD5, 0xD7),
                Error = Color.FromRgb(0xFF, 0x4A, 0x52),
                OnError = Color.FromRgb(0x2D, 0x00, 0x03),
                OnSurface = Color.FromRgb(0xFA, 0xEE, 0xEE),
                OnSurfaceVariant = Color.FromRgb(0xCF, 0xB4, 0xB6),
                Muted = Color.FromRgb(0x94, 0x7A, 0x7C),
                NavPillBg = Color.FromRgb(0x17, 0x10, 0x11),
                NavPillBorder = Color.FromArgb(0x4D, 0xFF, 0x4A, 0x52),
                NavActiveIndicator = Color.FromRgb(0x54, 0x17, 0x1C)
            },
            ["Glass"] = new GlyphixThemePalette
            {
                Name = "Glass",
                Subtitle = "Translucent Liquid M3",
                IsGlass = true,
                Background = Color.FromRgb(0x04, 0x07, 0x0D),
                SurfaceLowest = Color.FromArgb(0x55, 0x0A, 0x10, 0x1B),
                SurfaceLow = Color.FromArgb(0x20, 0xFF, 0xFF, 0xFF),
                SurfaceContainer = Color.FromArgb(0x2B, 0xFF, 0xFF, 0xFF),
                SurfaceHigh = Color.FromArgb(0x38, 0xFF, 0xFF, 0xFF),
                SurfaceVariant = Color.FromArgb(0x2D, 0xFF, 0xFF, 0xFF),
                Outline = Color.FromArgb(0x66, 0xFF, 0xFF, 0xFF),
                OutlineSubtle = Color.FromArgb(0x36, 0xFF, 0xFF, 0xFF),
                Primary = Color.FromRgb(0x47, 0xF5, 0xFF),
                OnPrimary = Color.FromRgb(0x00, 0x24, 0x29),
                PrimaryContainer = Color.FromArgb(0x42, 0x00, 0xD9, 0xE6),
                OnPrimaryContainer = Color.FromRgb(0xE0, 0xFC, 0xFF),
                SecondaryContainer = Color.FromArgb(0x33, 0xFF, 0xFF, 0xFF),
                OnSecondaryContainer = Color.FromRgb(0xFF, 0xFF, 0xFF),
                Error = Color.FromRgb(0xFF, 0x6B, 0x6B),
                OnError = Color.FromRgb(0x2B, 0x00, 0x00),
                OnSurface = Color.FromRgb(0xFF, 0xFF, 0xFF),
                OnSurfaceVariant = Color.FromArgb(0xD4, 0xFF, 0xFF, 0xFF),
                Muted = Color.FromArgb(0x9E, 0xFF, 0xFF, 0xFF),
                NavPillBg = Color.FromArgb(0x30, 0xFF, 0xFF, 0xFF),
                NavPillBorder = Color.FromArgb(0x66, 0xFF, 0xFF, 0xFF),
                NavActiveIndicator = Color.FromArgb(0x44, 0x47, 0xF5, 0xFF)
            },
            ["Monster Classic"] = new GlyphixThemePalette
            {
                Name = "Monster Classic",
                Subtitle = "M3 Acid Lime Tonal Dark",
                Background = Color.FromRgb(0x0B, 0x0E, 0x08),
                SurfaceLowest = Color.FromRgb(0x10, 0x14, 0x0B),
                SurfaceLow = Color.FromRgb(0x16, 0x1C, 0x10),
                SurfaceContainer = Color.FromRgb(0x1E, 0x25, 0x16),
                SurfaceHigh = Color.FromRgb(0x27, 0x30, 0x1D),
                SurfaceVariant = Color.FromRgb(0x2F, 0x39, 0x24),
                Outline = Color.FromRgb(0x4D, 0x5B, 0x38),
                OutlineSubtle = Color.FromArgb(0x55, 0x4D, 0x5B, 0x38),
                Primary = Color.FromRgb(0xC2, 0xE8, 0x30),
                OnPrimary = Color.FromRgb(0x1B, 0x24, 0x00),
                PrimaryContainer = Color.FromRgb(0x35, 0x45, 0x0E),
                OnPrimaryContainer = Color.FromRgb(0xE1, 0xFA, 0x82),
                SecondaryContainer = Color.FromRgb(0x29, 0x33, 0x1B),
                OnSecondaryContainer = Color.FromRgb(0xD6, 0xE3, 0xBD),
                Error = Color.FromRgb(0xFF, 0x5B, 0x5B),
                OnError = Color.FromRgb(0x2B, 0x00, 0x00),
                OnSurface = Color.FromRgb(0xF1, 0xF5, 0xE8),
                OnSurfaceVariant = Color.FromRgb(0xB6, 0xC6, 0x9C),
                Muted = Color.FromRgb(0x7E, 0x8D, 0x67),
                NavPillBg = Color.FromRgb(0x11, 0x15, 0x0C),
                NavPillBorder = Color.FromArgb(0x55, 0xC2, 0xE8, 0x30),
                NavActiveIndicator = Color.FromRgb(0x35, 0x45, 0x0E)
            },
            ["Liquorice Black"] = new GlyphixThemePalette
            {
                Name = "Liquorice Black",
                Subtitle = "M3 Soft Mint & Charcoal",
                Background = Color.FromRgb(0x10, 0x12, 0x11),
                SurfaceLowest = Color.FromRgb(0x14, 0x17, 0x15),
                SurfaceLow = Color.FromRgb(0x1B, 0x1F, 0x1C),
                SurfaceContainer = Color.FromRgb(0x23, 0x28, 0x25),
                SurfaceHigh = Color.FromRgb(0x2C, 0x32, 0x2E),
                SurfaceVariant = Color.FromRgb(0x33, 0x3A, 0x35),
                Outline = Color.FromRgb(0x4F, 0x59, 0x52),
                OutlineSubtle = Color.FromArgb(0x55, 0x4F, 0x59, 0x52),
                Primary = Color.FromRgb(0x9C, 0xFA, 0xA4),
                OnPrimary = Color.FromRgb(0x06, 0x2E, 0x10),
                PrimaryContainer = Color.FromRgb(0x1F, 0x47, 0x26),
                OnPrimaryContainer = Color.FromRgb(0xC8, 0xFF, 0xCD),
                SecondaryContainer = Color.FromRgb(0x26, 0x33, 0x29),
                OnSecondaryContainer = Color.FromRgb(0xD3, 0xE6, 0xD6),
                Error = Color.FromRgb(0xF2, 0x68, 0x68),
                OnError = Color.FromRgb(0x2D, 0x03, 0x03),
                OnSurface = Color.FromRgb(0xEF, 0xF4, 0xF0),
                OnSurfaceVariant = Color.FromRgb(0xB3, 0xC2, 0xB6),
                Muted = Color.FromRgb(0x7B, 0x8A, 0x7E),
                NavPillBg = Color.FromRgb(0x15, 0x18, 0x16),
                NavPillBorder = Color.FromArgb(0x45, 0x9C, 0xFA, 0xA4),
                NavActiveIndicator = Color.FromRgb(0x1F, 0x47, 0x26)
            }
        };

        public static GlyphixThemePalette CurrentPalette { get; private set; } = Palettes["Default"];

        public static GlyphixThemePalette GetPalette(string? themeName)
        {
            if (!string.IsNullOrWhiteSpace(themeName) && Palettes.TryGetValue(themeName, out var p))
                return p;
            return Palettes["Default"];
        }

        public static void ApplyTheme(IResourceDictionary resources, string? themeName, bool animate = false)
        {
            var p = GetPalette(themeName);
            CurrentPalette = p;

            SetOrAnimateBrush(resources, "BgBrush", p.Background, animate);
            SetOrAnimateBrush(resources, "SurfaceLowestBrush", p.SurfaceLowest, animate);
            SetOrAnimateBrush(resources, "SurfaceLowBrush", p.SurfaceLow, animate);
            SetOrAnimateBrush(resources, "SurfaceContainerBrush", p.SurfaceContainer, animate);
            SetOrAnimateBrush(resources, "SurfaceHighBrush", p.SurfaceHigh, animate);
            SetOrAnimateBrush(resources, "SurfaceVariantBrush", p.SurfaceVariant, animate);
            SetOrAnimateBrush(resources, "OutlineBrush", p.Outline, animate);
            SetOrAnimateBrush(resources, "OutlineSubtleBrush", p.OutlineSubtle, animate);

            SetOrAnimateBrush(resources, "PrimaryBrush", p.Primary, animate);
            SetOrAnimateBrush(resources, "OnPrimaryBrush", p.OnPrimary, animate);
            SetOrAnimateBrush(resources, "PrimaryContainerBrush", p.PrimaryContainer, animate);
            SetOrAnimateBrush(resources, "OnPrimaryContainerBrush", p.OnPrimaryContainer, animate);

            SetOrAnimateBrush(resources, "SecondaryContainerBrush", p.SecondaryContainer, animate);
            SetOrAnimateBrush(resources, "OnSecondaryContainerBrush", p.OnSecondaryContainer, animate);

            SetOrAnimateBrush(resources, "ErrorBrush", p.Error, animate);
            SetOrAnimateBrush(resources, "OnErrorBrush", p.OnError, animate);

            SetOrAnimateBrush(resources, "TextPrimaryBrush", p.OnSurface, animate);
            SetOrAnimateBrush(resources, "TextSecondaryBrush", p.OnSurfaceVariant, animate);
            SetOrAnimateBrush(resources, "TextMutedBrush", p.Muted, animate);

            SetOrAnimateBrush(resources, "NavPillBgBrush", p.NavPillBg, animate);
            SetOrAnimateBrush(resources, "NavPillBorderBrush", p.NavPillBorder, animate);
            SetOrAnimateBrush(resources, "NavActiveIndicatorBrush", p.NavActiveIndicator, animate);

            resources["PrimaryColor"] = p.Primary;
            resources["ErrorColor"] = p.Error;
            resources["BgColor"] = p.Background;
        }

        public static FontFamily ResolveFontFamily(string? fontName)
        {
            return (fontName ?? "Inter") switch
            {
                "NType" => new FontFamily("avares://GlyphixDesktopCompanion/Assets/Fonts#NType 82"),
                "Rondana" => new FontFamily("avares://GlyphixDesktopCompanion/Assets/Fonts#Rondana"),
                _ => new FontFamily("Inter, Ubuntu, Cantarel, Noto Sans, Segoe UI, sans-serif")
            };
        }

        public static FontFamily GetNTypeFontFamily() =>
            new("avares://GlyphixDesktopCompanion/Assets/Fonts#NType 82");

        public static void ApplyFont(IResourceDictionary resources, string? fontName)
        {
            resources["AppFontFamily"] = ResolveFontFamily(fontName);
        }

        public static void AnimateBrush(SolidColorBrush brush, Color targetColor, bool animate, int durationMs = 460)
        {
            if (!animate || durationMs <= 0)
            {
                ActiveAnimations.Remove(brush);
                brush.Color = targetColor;
                return;
            }

            ActiveAnimations[brush] = new BrushAnimationState
            {
                Brush = brush,
                From = brush.Color,
                To = targetColor,
                ElapsedSec = 0,
                DurationSec = durationMs / 1000.0
            };
        }

        public static void TickAnimations(double dtSeconds)
        {
            if (ActiveAnimations.Count == 0) return;

            List<SolidColorBrush>? completed = null;
            foreach (var kv in ActiveAnimations)
            {
                var st = kv.Value;
                st.ElapsedSec += dtSeconds;
                double rawT = Math.Clamp(st.ElapsedSec / st.DurationSec, 0.0, 1.0);
                // CubicEaseOut: 1 - (1 - t)^3
                double eased = 1.0 - Math.Pow(1.0 - rawT, 3.0);

                st.Brush.Color = LerpColor(st.From, st.To, eased);

                if (rawT >= 1.0)
                {
                    st.Brush.Color = st.To;
                    completed ??= new List<SolidColorBrush>();
                    completed.Add(kv.Key);
                }
            }

            if (completed != null)
            {
                foreach (var b in completed) ActiveAnimations.Remove(b);
            }
        }

        private static Color LerpColor(Color a, Color b, double t) => Color.FromArgb(
            (byte)Math.Clamp(Math.Round(a.A + (b.A - a.A) * t), 0, 255),
            (byte)Math.Clamp(Math.Round(a.R + (b.R - a.R) * t), 0, 255),
            (byte)Math.Clamp(Math.Round(a.G + (b.G - a.G) * t), 0, 255),
            (byte)Math.Clamp(Math.Round(a.B + (b.B - a.B) * t), 0, 255));

        private static void SetOrAnimateBrush(IResourceDictionary resources, string key, Color targetColor, bool animate)
        {
            if (resources.TryGetValue(key, out object? existingObj) && existingObj is SolidColorBrush existing)
            {
                AnimateBrush(existing, targetColor, animate, 460);
                return;
            }

            resources[key] = new SolidColorBrush(targetColor);
        }
    }
}
