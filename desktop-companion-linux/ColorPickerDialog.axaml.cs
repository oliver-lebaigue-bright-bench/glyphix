using System;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Interactivity;
using Avalonia.Media;

namespace GlyphixDesktopCompanion
{
    public partial class ColorPickerDialog : Window
    {
        private static readonly Color[] Presets =
        {
            Color.FromRgb(0xD5, 0xFC, 0x2D),
            Color.FromRgb(0xFF, 0xFF, 0xFF),
            Color.FromRgb(0x00, 0xFB, 0xFF),
            Color.FromRgb(0x38, 0xBD, 0xF8),
            Color.FromRgb(0x8B, 0x5C, 0xF6),
            Color.FromRgb(0xEC, 0x48, 0x99),
            Color.FromRgb(0xFF, 0x4A, 0x52),
            Color.FromRgb(0xF9, 0x73, 0x16),
            Color.FromRgb(0xFF, 0xD6, 0x00),
            Color.FromRgb(0xA0, 0xFF, 0xA3),
            Color.FromRgb(0x10, 0xB9, 0x81),
            Color.FromRgb(0x63, 0x66, 0xF1)
        };

        private bool _updating;
        public Color SelectedColor { get; private set; }

        public ColorPickerDialog() : this(Color.FromRgb(0xD5, 0xFC, 0x2D)) { }

        public ColorPickerDialog(Color initialColor)
        {
            InitializeComponent();
            SelectedColor = initialColor;

            foreach (var c in Presets)
            {
                var btn = new Button
                {
                    Height = 28,
                    Margin = new Thickness(3),
                    CornerRadius = new CornerRadius(10),
                    Background = new SolidColorBrush(c),
                    BorderThickness = new Thickness(1),
                    BorderBrush = new SolidColorBrush(Color.FromArgb(0x45, 0xFF, 0xFF, 0xFF)),
                    Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand)
                };
                Color captured = c;
                btn.Click += (_, _) => SetColor(captured);
                SwatchGrid.Children.Add(btn);
            }

            SetColor(initialColor);
        }

        private void SetColor(Color c, bool updateHexBox = true)
        {
            _updating = true;
            try
            {
                SelectedColor = c;
                RedSlider.Value = c.R;
                GreenSlider.Value = c.G;
                BlueSlider.Value = c.B;
                RedVal.Text = c.R.ToString();
                GreenVal.Text = c.G.ToString();
                BlueVal.Text = c.B.ToString();

                string hex = PersistedHeaderConfig.ToHex(c);
                PreviewChip.Background = new SolidColorBrush(c);
                PreviewHexText.Text = hex;
                double lum = (0.299 * c.R + 0.587 * c.G + 0.114 * c.B) / 255.0;
                PreviewHexText.Foreground = lum > 0.55 ? Brushes.Black : Brushes.White;

                if (updateHexBox) HexInput.Text = hex;
            }
            finally
            {
                _updating = false;
            }
        }

        private void RgbSlider_ValueChanged(object? sender, RangeBaseValueChangedEventArgs e)
        {
            if (_updating) return;
            SetColor(Color.FromRgb((byte)RedSlider.Value, (byte)GreenSlider.Value, (byte)BlueSlider.Value));
        }

        private void HexInput_TextChanged(object? sender, TextChangedEventArgs e)
        {
            if (_updating) return;
            string raw = (HexInput.Text ?? string.Empty).Trim().TrimStart('#');
            if (raw.Length == 6)
            {
                Color parsed = PersistedHeaderConfig.ParseHexColor(raw, SelectedColor);
                SetColor(parsed, updateHexBox: false);
            }
        }

        private void Cancel_Click(object? sender, RoutedEventArgs e) => Close(null);
        private void Apply_Click(object? sender, RoutedEventArgs e) => Close(SelectedColor);
    }
}
