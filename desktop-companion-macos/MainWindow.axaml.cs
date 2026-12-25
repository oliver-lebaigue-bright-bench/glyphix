using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Threading;
using System.Threading.Tasks;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Controls.Shapes;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;

namespace GlyphixDesktopCompanion
{
    public enum SyncMode
    {
        PhoneToPc,
        PcToPhone,
        DesktopOnly
    }

    public partial class MainWindow : Window
    {
        private const string SyncAllHeader = "All Connected ARGB (Sync All)";

        private readonly AudioEngine _audioEngine = new();
        private readonly NetworkEngine _networkEngine = new();
        private readonly OpenRGBManager _rgbManager = new();
        private readonly CaseFanVisualizer _localFanVisualizer = new();
        private readonly MouseActivityTracker _mouseTracker = new();
        private readonly MouseRgbRenderer _localMouseRenderer = new();
        private readonly AppSettings _settings;

        private readonly object _frameLock = new();
        private readonly float[] _latestSpectrum = new float[64];
        private readonly float[] _displaySpectrum = new float[64];
        private readonly float[] _peaks = new float[64];
        private readonly DateTime[] _peakHolds = new DateTime[64];
        private float _latestAudioEnergy;
        private float _latestRawLevel;
        private float _latestPulse;
        private DateTime _lastPacketTimeUtc = DateTime.MinValue;
        private List<Color>? _latestFanPreviewColors;
        private List<Color>? _latestMousePreviewColors;

        private readonly ConcurrentQueue<string> _logQueue = new();

        private SolidColorBrush[] _gradientBrushes = Array.Empty<SolidColorBrush>();
        private readonly SolidColorBrush _offDotBrush = new(Color.FromRgb(22, 24, 30));
        private readonly SolidColorBrush _peakDotBrush = new(Colors.White);
        private readonly SolidColorBrush _statusDotBrush = new(Color.FromRgb(100, 116, 139));
        private readonly SolidColorBrush _startBtnBgBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _startBtnFgBrush = new(Colors.Black);
        private readonly SolidColorBrush _statusPillFgBrush = new(Color.FromRgb(0x94, 0xA3, 0xB8));

        // Live Mouse Preview Brushes (Zero-Allocation 60 FPS updates)
        private readonly SolidColorBrush _mouseWheelBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseLogoBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseLogoGlowBrush = new(Color.FromArgb(0x38, 0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseStripBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseStripGlowBrush = new(Color.FromArgb(0x40, 0xD5, 0xFC, 0x2D));

        // Animated MD3 Shape Transforms
        private readonly RotateTransform _brandShapeRotate = new(0);
        private readonly RotateTransform _md3PulseRotate = new(0);
        private readonly ScaleTransform _md3PulseScale = new(1, 1);
        private readonly RotateTransform _fansEmptyScallopRotate = new(0);
        private readonly RotateTransform _openRgbEmptyShapeRotate = new(0);
        private readonly ScaleTransform _fabIdleBreathScale = new(1, 1);

        private readonly List<Rectangle[]> _spectrumRects = new();
        private int[] _lastLitCounts = Array.Empty<int>();
        private int[] _lastPeakIndices = Array.Empty<int>();

        private SolidColorBrush[] _fanDotBrushes = Array.Empty<SolidColorBrush>();
        private SolidColorBrush[] _fanGlowBrushes = Array.Empty<SolidColorBrush>();
        private TextBlock? _fanHubLabel;
        private int _currentPreviewLedCount = 16;

        private List<AudioDeviceInfo> _audioDevices = new();
        private List<string> _detectedHeaders = new() { SyncAllHeader };
        private List<OpenRgbDeviceSnapshot> _openRgbDevices = new();
        private readonly HashSet<string> _disabledOpenRgbDevices = new(StringComparer.OrdinalIgnoreCase);
        private readonly Dictionary<string, PersistedHeaderConfig> _headerConfigs = new(StringComparer.OrdinalIgnoreCase);

        private Color _customColor = Colors.White;
        private string _customHex = "#FFFFFF";
        private Color _mouseCustomColor = Color.FromRgb(0xD5, 0xFC, 0x2D);
        private string _mouseCustomHex = "#D5FC2D";
        private string _selectedMouseEffectDisplay = MousePresetMaps.EffectDisplays[0];
        private MouseRgbConfig _activeMouseConfig = new();

        private string _selectedModeDisplay = FanPresetMaps.ModeDisplays[0];
        private string _selectedThemeDisplay = FanPresetMaps.ThemeDisplays[0];
        private string _selectedRingLedDisplay = FanPresetMaps.RingLedDisplays[2];
        private string _selectedFanCountDisplay = FanPresetMaps.FanCountDisplays[0];
        private bool _hasDetectedFanDevices;
        private bool _suppressUiEvents = true;

        private volatile bool _isStreaming;
        private volatile Glyphix.LiveMesh.NativeMeshHost? _meshHost;
        private Window? _meshWindow;
        private volatile Glyphix.LedFx.LedFxAmbientSession? _ledFx;
        private Window? _ledFxWindow;
        private Window? _projectMWindow;
        private readonly ProjectMPcmMailbox _projectMPcm = new();
        private volatile SyncMode _syncMode = SyncMode.DesktopOnly;
        private volatile bool _openRgbWanted;
        private volatile bool _typingSuppressionEnabled = true;
        private volatile bool _fanVizEnabled = true;
        private volatile bool _rgbSuppressedBlackoutSent;
        private long _lastKeyTicksUtc;
        private long _packetsReceivedCount;
        private long _lastPacketReportTicksUtc;
        private DateTime _lastIdleMouseSyncUtc = DateTime.MinValue;
        private DateTime _toastHideUtc = DateTime.MinValue;

        private HeaderConfig _activeDefaultHeaderConfig = new();
        private string _selectedHeaderKey = SyncAllHeader;

        private CancellationTokenSource? _discoveryCts;
        private bool _isDiscovering;

        private readonly DispatcherTimer _renderTimer;
        private double _animPhase;
        private double _idleFanAngle;
        private double _md3ShapeAngle;
        private float _smoothedMd3Pulse = 1.0f;
        private float _smoothedGlassAmp = 1.0f;
        private double _glassOrbsOpacity;
        private DateTime _lastFrameTimeUtc = DateTime.UtcNow;

        private static readonly string[] RadarDots = { ".  ", ".. ", "...", " ..", "  ." };

        public MainWindow()
        {
            _settings = Program.SmokeTest ? new AppSettings() : AppSettings.Load();
            ApplyAppAppearance(_settings.ThemeName, _settings.FontName, rebuildVisuals: false);

            InitializeComponent();

            if (OperatingSystem.IsMacOS())
            {
                // Native macOS traffic lights live in the top-left of the drawer
                WindowCaptionButtonsPanel.IsVisible = false;
                DrawerHeaderPanel.Margin = new Thickness(6, 28, 4, 22);
                RootWindowBorder.BorderThickness = new Thickness(0);
            }

            StatusDot.Fill = _statusDotBrush;
            StartBtn.Background = _startBtnBgBrush;
            StartBtn.Foreground = _startBtnFgBrush;
            StatusPill.Foreground = _statusPillFgBrush;

            // Attach animated MD3 transforms
            BrandShapePath.RenderTransform = _brandShapeRotate;
            var pulseGroup = new TransformGroup();
            pulseGroup.Children.Add(_md3PulseScale);
            pulseGroup.Children.Add(_md3PulseRotate);
            Md3PulseGrid.RenderTransform = pulseGroup;
            FansEmptyScallopPath.RenderTransform = _fansEmptyScallopRotate;
            OpenRgbEmptyShapePath.RenderTransform = _openRgbEmptyShapeRotate;
            FabWaveformIcon.RenderTransform = _fabIdleBreathScale;

            // Bind live mouse preview brushes once
            MouseWheelLed.Fill = _mouseWheelBrush;
            MouseLogoPart1.Fill = _mouseLogoBrush;
            MouseLogoPart2.Fill = _mouseLogoBrush;
            MouseLogoPart3.Fill = _mouseLogoBrush;
            MouseLogoPart4.Fill = _mouseLogoBrush;
            MouseLogoGlow.Fill = _mouseLogoGlowBrush;
            MouseLeftStrip.Stroke = _mouseStripBrush;
            MouseRightStrip.Stroke = _mouseStripBrush;
            MouseLeftGlow.Stroke = _mouseStripGlowBrush;
            MouseRightGlow.Stroke = _mouseStripGlowBrush;

            RebuildSpectrumBrushes(animate: false);
            UpdateGlassOrbsVisibility(animate: false);

            _audioEngine.OnLog = EnqueueLog;
            _audioEngine.OnAudioAnalyzed = OnAudioFrameAnalyzed;

            _networkEngine.OnLog = EnqueueLog;
            _networkEngine.OnAudioDataReceived = OnUdpAudioReceived;

            _rgbManager.OnLog = EnqueueLog;
            _rgbManager.OnHeadersDetected = headers => Dispatcher.UIThread.Post(() => ApplyDetectedHeaders(headers));
            _rgbManager.OnDevicesChanged = devices => Dispatcher.UIThread.Post(() => RenderOpenRgbDevices(devices));

            InitializeUI();

            PcIpText.Text = Program.SmokeTest ? "Offline smoke test" : $"{_networkEngine.LocalIP} : {NetworkEngine.UdpPort}";
            // Discovery is available only while explicitly listening, not at launch.

            // Saved RGB preferences are retained but no connection is authorized at launch.

            _renderTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(16) };
            _renderTimer.Tick += OnRenderTick;
            if (!Program.SmokeTest) _renderTimer.Start();
            else IsEnabled = false;

            KeyDown += MainWindow_KeyDown;
            PropertyChanged += MainWindow_PropertyChanged;
        }

        private void MainWindow_PropertyChanged(object? sender, AvaloniaPropertyChangedEventArgs e)
        {
            if (e.Property == WindowStateProperty)
            {
                RootWindowBorder.BorderThickness = WindowState == WindowState.Maximized
                    ? new Thickness(0)
                    : new Thickness(1);
            }
        }

        private void MainWindow_KeyDown(object? sender, KeyEventArgs e)
        {
            if (e.KeyModifiers.HasFlag(KeyModifiers.Control) || e.KeyModifiers.HasFlag(KeyModifiers.Meta))
            {
                if (e.Key == Key.D1) { NavSyncTab.IsChecked = true; e.Handled = true; }
                else if (e.Key == Key.D2) { NavOpenRgbTab.IsChecked = true; e.Handled = true; }
                else if (e.Key == Key.D3) { NavFansTab.IsChecked = true; e.Handled = true; }
                else if (e.Key == Key.D4) { NavSettingsTab.IsChecked = true; e.Handled = true; }
            }
        }

        // =====================================================================
        // THEME & FONT SYSTEM (With Smooth 460ms CubicEase Transitions)
        // =====================================================================
        private void ApplyAppAppearance(string? themeName, string? fontName, bool rebuildVisuals = true, bool animateTheme = false)
        {
            var res = Application.Current?.Resources;
            if (res != null)
            {
                ThemeManager.ApplyTheme(res, themeName, animate: animateTheme);
                ThemeManager.ApplyFont(res, fontName);
            }

            if (rebuildVisuals)
            {
                RebuildSpectrumBrushes(animate: animateTheme);
                UpdateGlassOrbsVisibility(animate: animateTheme);
                UpdateActionButtonsVisualState(animate: animateTheme);
                UpdateStatusPillVisualState(animate: animateTheme);
                if (animateTheme) _md3ShapeAngle = (_md3ShapeAngle + 45.0) % 360.0;
            }
        }

        private void RebuildSpectrumBrushes(bool animate = false)
        {
            var p = ThemeManager.CurrentPalette;
            Color primary = p.Primary;
            Color baseDark = p.IsGlass ? Color.FromRgb(26, 36, 48) : Color.FromRgb(30, 32, 38);

            if (_gradientBrushes.Length != 8)
            {
                _gradientBrushes = new SolidColorBrush[8];
                for (int i = 0; i < 8; i++) _gradientBrushes[i] = new SolidColorBrush(baseDark);
            }

            for (int i = 0; i < 8; i++)
            {
                double t = i / 7.0;
                double mix = 0.34 + 0.66 * Math.Pow(t, 0.75);
                byte r = (byte)Math.Clamp(baseDark.R + (primary.R - baseDark.R) * mix, 0, 255);
                byte g = (byte)Math.Clamp(baseDark.G + (primary.G - baseDark.G) * mix, 0, 255);
                byte b = (byte)Math.Clamp(baseDark.B + (primary.B - baseDark.B) * mix, 0, 255);
                ThemeManager.AnimateBrush(_gradientBrushes[i], Color.FromRgb(r, g, b), animate);
            }

            Color offTarget = p.IsGlass ? Color.FromArgb(0x38, 0xFF, 0xFF, 0xFF) : Color.FromRgb(20, 22, 27);
            ThemeManager.AnimateBrush(_offDotBrush, offTarget, animate);
        }

        private void UpdateGlassOrbsVisibility(bool animate = false)
        {
            if (GlassOrbsCanvas == null) return;
            bool isGlass = ThemeManager.CurrentPalette.IsGlass;
            if (!animate)
            {
                _glassOrbsOpacity = isGlass ? 1.0 : 0.0;
                GlassOrbsCanvas.Opacity = _glassOrbsOpacity;
                GlassOrbsCanvas.IsVisible = isGlass;
            }
            else if (isGlass)
            {
                GlassOrbsCanvas.IsVisible = true;
            }
        }

        // =====================================================================
        // INITIALIZATION
        // =====================================================================
        private void InitializeUI()
        {
            _suppressUiEvents = true;
            try
            {
                _headerConfigs.Clear();
                foreach (var kv in _settings.HeaderConfigs) _headerConfigs[kv.Key] = kv.Value.Clone();
                if (!_headerConfigs.ContainsKey(SyncAllHeader)) _headerConfigs[SyncAllHeader] = new PersistedHeaderConfig();

                HeaderCombo.ItemsSource = _detectedHeaders;
                string initialHeader = _detectedHeaders.Contains(_settings.SelectedHeader) ? _settings.SelectedHeader : _detectedHeaders[0];
                HeaderCombo.SelectedItem = initialHeader;
                _selectedHeaderKey = initialHeader;

                PhoneIpEntry.Text = _settings.PhoneIp ?? string.Empty;
                OpenRgbEnable.IsChecked = false;
                OpenRgbTabEnable.IsChecked = false;
                _openRgbWanted = false;
                TypingSuppression.IsChecked = _settings.TypingSuppression;
                _typingSuppressionEnabled = _settings.TypingSuppression;

                _disabledOpenRgbDevices.Clear();
                foreach (string k in _settings.DisabledOpenRgbDevices)
                {
                    if (!string.IsNullOrWhiteSpace(k)) _disabledOpenRgbDevices.Add(k);
                }
                _rgbManager.SetDisabledDevices(_disabledOpenRgbDevices);
                _rgbManager.ConfigureEndpoint(_settings.OpenRgbHost, _settings.OpenRgbPort);
                _rgbManager.Brightness = (float)_settings.RgbBrightness;

                OpenRgbHostEntry.Text = _settings.OpenRgbHost;
                OpenRgbPortEntry.Text = _settings.OpenRgbPort.ToString();
                OpenRgbEndpointCaption.Text = $"OPENRGB SDK // {_settings.OpenRgbHost}:{_settings.OpenRgbPort}";
                RgbBrightnessSlider.Value = _settings.RgbBrightness;
                RgbBrightnessText.Text = $"{(int)Math.Round(_settings.RgbBrightness * 100)}%";

                MouseRgbEnable.IsChecked = _settings.MouseRgbEnabled;
                MouseCursorReactivity.IsChecked = _settings.MouseCursorReactivity;
                MouseSyncThemeColor.IsChecked = _settings.MouseSyncColorWithTheme;
                _selectedMouseEffectDisplay = MousePresetMaps.EffectDisplays.Contains(_settings.MouseEffectDisplay)
                    ? _settings.MouseEffectDisplay
                    : MousePresetMaps.EffectDisplays[0];
                SelectRadioByTag(MouseEffectGrid, _selectedMouseEffectDisplay);

                _mouseCustomColor = PersistedHeaderConfig.ParseHexColor(_settings.MouseCustomHex, Color.FromRgb(0xD5, 0xFC, 0x2D));
                _mouseCustomHex = PersistedHeaderConfig.ToHex(_mouseCustomColor);
                UpdateMouseColorSwatch(_mouseCustomColor);
                ApplyMouseConfigFromUi(save: false);

                RenderOpenRgbDevices(new List<OpenRgbDeviceSnapshot>());

                SensSlider.Value = _settings.Sensitivity;
                DecaySlider.Value = _settings.Decay;
                UpdateSensitivityReadout(SensSlider.Value);
                DecayText.Text = $"{(int)Math.Round(DecaySlider.Value * 100)}%";
                _audioEngine.Sensitivity = (float)SensSlider.Value;
                _audioEngine.DecayRate = (float)DecaySlider.Value;

                string activeTheme = ThemeManager.GetPalette(_settings.ThemeName).Name;
                ActiveThemeBadge.Text = activeTheme;
                SelectRadioByTag(ThemePickerGrid, activeTheme);
                SelectRadioByTag(FontPickerGrid, ThemeManager.FontNames.Contains(_settings.FontName) ? _settings.FontName : "Inter");

                RefreshAudioDevices(_settings.AudioDeviceId);
                LoadHeaderConfigIntoUi(initialHeader);

                _syncMode = ParseSyncMode(_settings.Direction);
                RbPhoneToPc.IsChecked = _syncMode == SyncMode.PhoneToPc;
                RbPcToPhone.IsChecked = _syncMode == SyncMode.PcToPhone;
                RbDesktopOnly.IsChecked = _syncMode == SyncMode.DesktopOnly;
                ApplyDirectionUi();
            }
            finally
            {
                _suppressUiEvents = false;
            }

            RebuildSpectrumCanvas(SpectrumCanvas.Bounds.Width > 40 ? SpectrumCanvas.Bounds.Width : 440);
            RebuildFanCanvas(FanPresetMaps.ResolveLedCount(_selectedRingLedDisplay));
            PushHeaderConfigsToRgbManager();
            UpdateFansTabVisibility();
            UpdateActionButtonsVisualState(animate: false);
            UpdateStatusPillVisualState(animate: false);
        }

        private static void SelectRadioByTag(Panel container, string tagValue)
        {
            foreach (var child in container.Children)
            {
                if (child is RadioButton rb && rb.Tag is string tag &&
                    string.Equals(tag, tagValue, StringComparison.OrdinalIgnoreCase))
                {
                    rb.IsChecked = true;
                    return;
                }
            }
        }

        private void RefreshAudioDevices(string? preferredDeviceId = null)
        {
            string? targetId = preferredDeviceId ?? (AudioSourceCombo.SelectedItem as AudioDeviceInfo)?.Id;
            _audioDevices = Program.SmokeTest ? new List<AudioDeviceInfo>() : AudioEngine.GetOutputDevices();
            AudioSourceCombo.ItemsSource = _audioDevices;

            if (_audioDevices.Count == 0)
            {
                AudioSourceCombo.SelectedIndex = -1;
                return;
            }

            AudioDeviceInfo? match = !string.IsNullOrWhiteSpace(targetId)
                ? _audioDevices.FirstOrDefault(d => d.Id == targetId)
                : null;
            match ??= _audioDevices.FirstOrDefault(d => d.IsDefault) ?? _audioDevices[0];
            AudioSourceCombo.SelectedItem = match;
        }

        // =====================================================================
        // SPECTRUM & FAN CANVASES
        // =====================================================================
        private void RebuildSpectrumCanvas(double availableWidth)
        {
            if (availableWidth < 60) return;

            SpectrumCanvas.Children.Clear();
            _spectrumRects.Clear();

            int colCount = Math.Clamp((int)(availableWidth / 11.5), 24, 60);
            double step = availableWidth / colCount;
            double dotWidth = Math.Max(4.0, step - 3.6);
            double dotHeight = 10.5;
            double canvasH = 122.0;

            _lastLitCounts = Enumerable.Repeat(-1, colCount).ToArray();
            _lastPeakIndices = Enumerable.Repeat(-1, colCount).ToArray();

            for (int i = 0; i < colCount; i++)
            {
                var col = new Rectangle[8];
                double left = i * step + (step - dotWidth) / 2.0;
                for (int d = 0; d < 8; d++)
                {
                    var r = new Rectangle
                    {
                        Width = dotWidth,
                        Height = dotHeight,
                        Fill = _offDotBrush,
                        RadiusX = 3,
                        RadiusY = 3
                    };
                    Canvas.SetLeft(r, left);
                    Canvas.SetTop(r, canvasH - (d * 14.5 + dotHeight + 2));
                    SpectrumCanvas.Children.Add(r);
                    col[d] = r;
                }
                _spectrumRects.Add(col);
            }
        }

        private void RebuildFanCanvas(int numLeds)
        {
            numLeds = Math.Clamp(numLeds, 8, 32);
            _currentPreviewLedCount = numLeds;

            FanCanvas.Children.Clear();
            double cx = 84, cy = 84;

            var outer = new Ellipse
            {
                Width = 148,
                Height = 148,
                Stroke = new SolidColorBrush(Color.FromRgb(34, 38, 46)),
                StrokeThickness = 2,
                Fill = new SolidColorBrush(Color.FromRgb(10, 11, 14))
            };
            Canvas.SetLeft(outer, cx - 74);
            Canvas.SetTop(outer, cy - 74);
            FanCanvas.Children.Add(outer);

            var innerTrack = new Ellipse
            {
                Width = 116,
                Height = 116,
                Stroke = new SolidColorBrush(Color.FromArgb(0x28, 0xFF, 0xFF, 0xFF)),
                StrokeThickness = 1,
                Fill = Brushes.Transparent
            };
            Canvas.SetLeft(innerTrack, cx - 58);
            Canvas.SetTop(innerTrack, cy - 58);
            FanCanvas.Children.Add(innerTrack);

            var hub = new Ellipse
            {
                Width = 58,
                Height = 58,
                Stroke = new SolidColorBrush(Color.FromRgb(44, 48, 60)),
                StrokeThickness = 1.5,
                Fill = new SolidColorBrush(Color.FromRgb(18, 20, 26))
            };
            Canvas.SetLeft(hub, cx - 29);
            Canvas.SetTop(hub, cy - 29);
            FanCanvas.Children.Add(hub);

            _fanHubLabel = new TextBlock
            {
                Text = FormatHubLabel(_selectedHeaderKey),
                FontFamily = ThemeManager.GetNTypeFontFamily(),
                FontSize = 9.5,
                FontWeight = FontWeight.SemiBold,
                Foreground = new SolidColorBrush(Color.FromRgb(164, 176, 196)),
                Width = 54,
                TextAlignment = TextAlignment.Center,
                TextTrimming = TextTrimming.CharacterEllipsis
            };
            Canvas.SetLeft(_fanHubLabel, cx - 27);
            Canvas.SetTop(_fanHubLabel, cy - 6);
            FanCanvas.Children.Add(_fanHubLabel);

            _fanDotBrushes = new SolidColorBrush[numLeds];
            _fanGlowBrushes = new SolidColorBrush[numLeds];
            double radius = 53.0;
            double dotDiameter = numLeds >= 24 ? 7.4 : (numLeds >= 16 ? 10.2 : 12.2);
            double glowDiameter = dotDiameter * 2.15;
            double halfDot = dotDiameter / 2.0;
            double halfGlow = glowDiameter / 2.0;

            for (int i = 0; i < numLeds; i++)
            {
                double angle = (2.0 * Math.PI * i) / numLeds - (Math.PI / 2.0);
                double x = cx + radius * Math.Cos(angle);
                double y = cy + radius * Math.Sin(angle);

                var glowBrush = new SolidColorBrush(Color.FromArgb(0, 0, 0, 0));
                _fanGlowBrushes[i] = glowBrush;
                var glow = new Ellipse { Width = glowDiameter, Height = glowDiameter, Fill = glowBrush, IsHitTestVisible = false };
                Canvas.SetLeft(glow, x - halfGlow);
                Canvas.SetTop(glow, y - halfGlow);
                FanCanvas.Children.Add(glow);

                var brush = new SolidColorBrush(Color.FromRgb(28, 30, 38));
                _fanDotBrushes[i] = brush;

                var dot = new Ellipse
                {
                    Width = dotDiameter,
                    Height = dotDiameter,
                    Fill = brush,
                    Stroke = new SolidColorBrush(Color.FromRgb(16, 18, 24)),
                    StrokeThickness = 0.8
                };
                Canvas.SetLeft(dot, x - halfDot);
                Canvas.SetTop(dot, y - halfDot);
                FanCanvas.Children.Add(dot);
            }
        }

        private static string FormatHubLabel(string? header)
        {
            if (string.IsNullOrWhiteSpace(header) || header.Contains("Sync All", StringComparison.OrdinalIgnoreCase)) return "FAN 1";
            if (header.StartsWith("No ", StringComparison.OrdinalIgnoreCase) || header.StartsWith("OpenRGB", StringComparison.OrdinalIgnoreCase)) return "OFFLINE";
            string firstToken = header.Split(' ', StringSplitOptions.RemoveEmptyEntries).FirstOrDefault() ?? "FAN 1";
            return firstToken.Length > 8 ? firstToken[..8].ToUpperInvariant() : firstToken.ToUpperInvariant();
        }

        // =====================================================================
        // AUDIO / NETWORK / OPENRGB PIPELINE
        // =====================================================================
        private static SyncMode ParseSyncMode(string? direction)
        {
            if (string.Equals(direction, "PC_TO_PHONE", StringComparison.OrdinalIgnoreCase)) return SyncMode.PcToPhone;
            if (string.Equals(direction, "DESKTOP_ONLY", StringComparison.OrdinalIgnoreCase)) return SyncMode.DesktopOnly;
            return SyncMode.PhoneToPc;
        }

        private static string SyncModeToKey(SyncMode mode) => mode switch
        {
            SyncMode.PcToPhone => "PC_TO_PHONE",
            SyncMode.DesktopOnly => "DESKTOP_ONLY",
            _ => "PHONE_TO_PC"
        };

        private void OnUdpAudioReceived(byte[] buffer, int length, IPEndPoint remote)
        {
            if (!_isStreaming || _syncMode != SyncMode.PhoneToPc) return;

            long count = Interlocked.Increment(ref _packetsReceivedCount);
            if (count == 1)
            {
                string phoneIp = remote.Address.ToString();
                EnqueueLog($"Phone stream connected from {phoneIp}");
                Dispatcher.UIThread.Post(() =>
                {
                    if (_isStreaming && _syncMode == SyncMode.PhoneToPc)
                    {
                        StatusPill.Text = "CONNECTED";
                        HeroHeadlineText.Text = $"Connected · {phoneIp}";
                        SpectrumModeBadge.Text = "LIVE 60 FPS";
                        UpdateStatusPillVisualState();
                    }
                });
            }
            else
            {
                long nowTicks = DateTime.UtcNow.Ticks;
                long prevReport = Interlocked.Read(ref _lastPacketReportTicksUtc);
                if (nowTicks - prevReport >= TimeSpan.FromSeconds(5).Ticks &&
                    Interlocked.CompareExchange(ref _lastPacketReportTicksUtc, nowTicks, prevReport) == prevReport)
                {
                    EnqueueLog($"Receiving Phone audio ({count} packets from {remote.Address})");
                }
            }

            _audioEngine.ProcessIncomingPcm16(buffer, length, AudioEngine.TargetSampleRate);
        }

        private void OnAudioFrameAnalyzed(AudioAnalysisFrame frame)
        {
            if (!_isStreaming) return;
            if (_syncMode == SyncMode.DesktopOnly) { _meshHost?.PublishSpectrum(frame.Spectrum); _ledFx?.PublishSpectrum(frame.Spectrum); }

            HeaderConfig cfg = _activeDefaultHeaderConfig;
            float decay = _audioEngine.DecayRate;
            bool suppress = _typingSuppressionEnabled &&
                            (DateTime.UtcNow.Ticks - Interlocked.Read(ref _lastKeyTicksUtc)) < TimeSpan.FromSeconds(1.5).Ticks;

            MouseActivitySnapshot mouseActivity = _mouseTracker.Poll();
            Color themeBaseColor = CaseFanVisualizer.ResolveThemeColor(
                cfg.Theme, cfg.CustomColor, DateTime.UtcNow, 0, Math.Max(1, cfg.FanCount), frame.Pulse);

            List<Color>? previewColors = null;
            List<Color>? mousePreview = null;

            if (_openRgbWanted && _rgbManager.Connected)
            {
                if (!suppress)
                {
                    _rgbSuppressedBlackoutSent = false;
                    Color ambient = Color.FromRgb(
                        (byte)(themeBaseColor.R * frame.Pulse),
                        (byte)(themeBaseColor.G * frame.Pulse),
                        (byte)(themeBaseColor.B * frame.Pulse));

                    var previews = _rgbManager.Sync(
                        ambient, themeBaseColor, frame.RawLevel, frame.Energy, frame.Pulse,
                        frame.Spectrum, decay, cfg, mouseActivity);

                    if (previews != null && previews.Count > 0)
                    {
                        if (!previews.TryGetValue(_selectedHeaderKey, out previewColors) &&
                            !previews.TryGetValue("__all__", out previewColors))
                        {
                            previewColors = previews.FirstOrDefault(kv => kv.Key != "__mouse__").Value;
                        }
                        previews.TryGetValue("__mouse__", out mousePreview);
                    }
                }
                else if (!_rgbSuppressedBlackoutSent)
                {
                    _rgbSuppressedBlackoutSent = true;
                    _rgbManager.TurnOffLeds();
                }
            }

            if (previewColors == null && _fanVizEnabled)
            {
                previewColors = _localFanVisualizer.RenderFanRing(
                    cfg.FanRingSize, frame.RawLevel, frame.Energy, frame.Pulse,
                    cfg.Mode, cfg.Theme, cfg.CustomColor, cfg.Clockwise, cfg.Speed,
                    0, Math.Max(1, cfg.FanCount), frame.Spectrum, decay);
            }

            if (mousePreview == null && _activeMouseConfig.Enabled)
            {
                mousePreview = _localMouseRenderer.RenderMouseLeds(
                    3, _activeMouseConfig, themeBaseColor, frame.RawLevel, frame.Energy, frame.Pulse,
                    frame.Spectrum, mouseActivity);
            }

            lock (_frameLock)
            {
                Array.Copy(frame.Spectrum, _latestSpectrum, 64);
                _latestAudioEnergy = frame.Energy;
                _latestRawLevel = frame.RawLevel;
                _latestPulse = frame.Pulse;
                _lastPacketTimeUtc = DateTime.UtcNow;
                if (previewColors != null) _latestFanPreviewColors = previewColors;
                if (mousePreview != null) _latestMousePreviewColors = mousePreview;
            }
        }

        // =====================================================================
        // 60 FPS UI RENDER LOOP (Theme Morphing + Shapes + Spectrum + Fans + Mouse)
        // =====================================================================
        private void OnRenderTick(object? sender, EventArgs e)
        {
            var now = DateTime.UtcNow;
            double dt = Math.Clamp((now - _lastFrameTimeUtc).TotalSeconds, 0.001, 0.05);
            _lastFrameTimeUtc = now;
            _animPhase += dt * 4.2;

            ThemeManager.TickAnimations(dt);

            if (_isStreaming && _typingSuppressionEnabled && _mouseTracker.CheckKeyActivity())
            {
                Interlocked.Exchange(ref _lastKeyTicksUtc, now.Ticks);
            }

            if (ToastBanner.IsVisible && now >= _toastHideUtc)
            {
                ToastBanner.IsVisible = false;
            }

            FlushLogs();
            UpdateStatusAndAnimations();
            UpdateMd3Shapes(dt);
            UpdateGlassOrbs(dt);
            UpdateSpectrumUi(now, dt);
            UpdateFanPreviewUi(now, dt);
            UpdateMousePreviewAndIdleSync(now);
        }

        private void UpdateMd3Shapes(double dt)
        {
            float audioEnergy = 0f, pulse = 0f;
            if (_isStreaming)
            {
                lock (_frameLock) { audioEnergy = _latestAudioEnergy; pulse = _latestPulse; }
            }

            double rotSpeed = 14.0 + audioEnergy * 65.0 + pulse * 40.0;
            _md3ShapeAngle = (_md3ShapeAngle + rotSpeed * dt) % 360.0;

            _brandShapeRotate.Angle = (_md3ShapeAngle * 0.45) % 360.0;

            if (SyncPage.IsVisible)
            {
                _md3PulseRotate.Angle = _md3ShapeAngle;
                float targetScale = _isStreaming
                    ? 1.0f + Math.Clamp(pulse * 0.24f + audioEnergy * 0.14f, 0f, 0.32f)
                    : 1.0f + (float)(Math.Sin(_animPhase * 1.0) * 0.045);
                _smoothedMd3Pulse += (targetScale - _smoothedMd3Pulse) * (float)Math.Clamp(dt * 14.0, 0.05, 0.45);
                _md3PulseScale.ScaleX = _smoothedMd3Pulse;
                _md3PulseScale.ScaleY = _smoothedMd3Pulse;
            }

            if (FansPage.IsVisible && FansEmptyState.IsVisible)
                _fansEmptyScallopRotate.Angle = _md3ShapeAngle * 0.85;

            if (OpenRgbPage.IsVisible && OpenRgbEmptyState.IsVisible)
                _openRgbEmptyShapeRotate.Angle = _md3ShapeAngle * 0.65;
        }

        private void UpdateGlassOrbs(double dt)
        {
            bool wantGlass = ThemeManager.CurrentPalette.IsGlass;
            double targetOp = wantGlass ? 1.0 : 0.0;
            if (Math.Abs(_glassOrbsOpacity - targetOp) > 0.005)
            {
                _glassOrbsOpacity += (targetOp - _glassOrbsOpacity) * Math.Clamp(dt * 6.5, 0.04, 0.35);
                GlassOrbsCanvas.Opacity = _glassOrbsOpacity;
                if (!wantGlass && _glassOrbsOpacity < 0.02)
                {
                    _glassOrbsOpacity = 0;
                    GlassOrbsCanvas.IsVisible = false;
                }
            }

            if (!GlassOrbsCanvas.IsVisible) return;
            double w = GlassOrbsCanvas.Bounds.Width;
            double h = GlassOrbsCanvas.Bounds.Height;
            if (w < 10 || h < 10) return;

            float targetAmp = 1.0f;
            if (_isStreaming)
            {
                lock (_frameLock) targetAmp = 1.0f + Math.Clamp(_latestAudioEnergy * 0.28f, 0f, 0.28f);
            }
            _smoothedGlassAmp += (targetAmp - _smoothedGlassAmp) * (float)Math.Clamp(dt * 4.0, 0.02, 0.2);

            double t1 = _animPhase * 0.28, t2 = _animPhase * 0.19, t3 = _animPhase * 0.23;
            Canvas.SetLeft(OrbCyan, w * (0.28 + 0.22 * Math.Sin(t1)) - OrbCyan.Width / 2);
            Canvas.SetTop(OrbCyan, h * (0.24 + 0.18 * Math.Cos(t2 * 0.6)) - OrbCyan.Height / 2);
            OrbCyan.Opacity = Math.Min(0.55, 0.34 * _smoothedGlassAmp);

            Canvas.SetLeft(OrbMagenta, w * (0.72 + 0.18 * Math.Cos(t2)) - OrbMagenta.Width / 2);
            Canvas.SetTop(OrbMagenta, h * (0.68 + 0.18 * Math.Sin(t3 * 0.6)) - OrbMagenta.Height / 2);
            OrbMagenta.Opacity = Math.Min(0.50, 0.30 * _smoothedGlassAmp);

            Canvas.SetLeft(OrbPurple, w * (0.22 + 0.24 * Math.Sin(t3)) - OrbPurple.Width / 2);
            Canvas.SetTop(OrbPurple, h * (0.78 + 0.14 * Math.Cos(t1 * 0.6)) - OrbPurple.Height / 2);

            Canvas.SetLeft(OrbGold, w * (0.76 + 0.14 * Math.Sin(t1 * 0.7)) - OrbGold.Width / 2);
            Canvas.SetTop(OrbGold, h * (0.22 + 0.20 * Math.Cos(t2 * 0.45)) - OrbGold.Height / 2);
        }

        private void FlushLogs()
        {
            if (_logQueue.IsEmpty) return;

            var sb = new System.Text.StringBuilder();
            int appended = 0;
            while (appended < 20 && _logQueue.TryDequeue(out string? msg))
            {
                sb.Append(msg);
                appended++;
            }

            if (appended > 0)
            {
                string current = (LogBox.Text ?? string.Empty) + sb;
                if (current.Length > 24000) current = current[^16000..];
                LogBox.Text = current;
                LogBox.CaretIndex = current.Length;
            }
        }

        private void UpdateStatusAndAnimations()
        {
            var p = ThemeManager.CurrentPalette;
            if (_isStreaming)
            {
                double pulse = Math.Sin(_animPhase * 3.0) * 0.5 + 0.5;
                _statusDotBrush.Color = Color.FromArgb((byte)(155 + pulse * 100), p.Primary.R, p.Primary.G, p.Primary.B);
            }
            else if (_isDiscovering)
            {
                double pulse = Math.Sin(_animPhase * 5.0) * 0.5 + 0.5;
                _statusDotBrush.Color = Color.FromArgb((byte)(140 + pulse * 115), p.Primary.R, p.Primary.G, p.Primary.B);
                string radar = RadarDots[(int)(_animPhase * 1.8) % RadarDots.Length];
                StatusPill.Text = $"SEARCHING {radar}";
            }
            else
            {
                _statusDotBrush.Color = p.Muted;
                double breath = 0.96 + (Math.Sin(_animPhase * 1.1) * 0.5 + 0.5) * 0.08;
                _fabIdleBreathScale.ScaleX = breath;
                _fabIdleBreathScale.ScaleY = breath;
            }
        }

        private void UpdateSpectrumUi(DateTime now, double dt)
        {
            if (!SyncPage.IsVisible) return;
            int numCols = _spectrumRects.Count;
            if (numCols == 0) return;

            float sensitivity = _audioEngine.Sensitivity;
            bool audioActive;
            float[] snapshot = new float[64];

            lock (_frameLock)
            {
                audioActive = _isStreaming && (now - _lastPacketTimeUtc).TotalSeconds < 0.5;
                if (audioActive) Array.Copy(_latestSpectrum, snapshot, 64);
            }

            for (int i = 0; i < numCols; i++)
            {
                if (audioActive)
                {
                    double srcPos = numCols > 1 ? (i * 63.0 / (numCols - 1)) : 0;
                    int idx0 = (int)srcPos;
                    int idx1 = Math.Min(63, idx0 + 1);
                    float frac = (float)(srcPos - idx0);
                    float raw = snapshot[idx0] * (1f - frac) + snapshot[idx1] * frac;
                    float target = Math.Clamp(raw * 15f * sensitivity, 0f, 1f);

                    if (target > _displaySpectrum[i]) _displaySpectrum[i] = _displaySpectrum[i] * 0.35f + target * 0.65f;
                    else _displaySpectrum[i] = Math.Max(0f, _displaySpectrum[i] * 0.82f);

                    float val = _displaySpectrum[i];
                    if (val >= _peaks[i]) { _peaks[i] = val; _peakHolds[i] = now.AddSeconds(0.30); }
                    else if (now > _peakHolds[i]) { _peaks[i] = Math.Max(0f, _peaks[i] - (float)(1.6 * dt)); }
                }
                else
                {
                    float wave = (float)((Math.Sin(_animPhase * 1.15 + i * 0.24) * 0.5 + 0.5) * 0.34 + 0.12);
                    _displaySpectrum[i] = _displaySpectrum[i] * 0.85f + wave * 0.15f;
                    _peaks[i] = Math.Max(0f, _peaks[i] * 0.90f);
                }

                int dots = Math.Clamp((int)(_displaySpectrum[i] * 8.0f), 0, 8);
                int peakIdx = Math.Clamp((int)(_peaks[i] * 7.99f), 0, 7);

                if (dots == _lastLitCounts[i] && peakIdx == _lastPeakIndices[i]) continue;
                _lastLitCounts[i] = dots;
                _lastPeakIndices[i] = peakIdx;

                var col = _spectrumRects[i];
                for (int d = 0; d < 8; d++)
                {
                    if (d < dots) col[d].Fill = _gradientBrushes[d];
                    else if (d == peakIdx && peakIdx > 0 && peakIdx >= dots) col[d].Fill = _peakDotBrush;
                    else col[d].Fill = _offDotBrush;
                }
            }
        }

        private void UpdateFanPreviewUi(DateTime now, double dt)
        {
            if (!FansPage.IsVisible || !_hasDetectedFanDevices) return;
            int numDots = _fanDotBrushes.Length;
            if (numDots == 0) return;

            if (!_fanVizEnabled)
            {
                Color off = Color.FromRgb(28, 30, 38);
                Color noGlow = Color.FromArgb(0, 0, 0, 0);
                for (int i = 0; i < numDots; i++) { _fanDotBrushes[i].Color = off; _fanGlowBrushes[i].Color = noGlow; }
                return;
            }

            List<Color>? activeColors = null;
            bool audioActive;
            lock (_frameLock)
            {
                audioActive = _isStreaming && (now - _lastPacketTimeUtc).TotalSeconds < 0.6;
                if (audioActive) activeColors = _latestFanPreviewColors;
            }

            if (audioActive && activeColors != null && activeColors.Count > 0)
            {
                int srcCount = activeColors.Count;
                for (int i = 0; i < numDots; i++)
                {
                    int srcIdx = srcCount == numDots ? i : (int)((i * (long)(srcCount - 1)) / Math.Max(1, numDots - 1));
                    SetFanDotColor(i, activeColors[Math.Clamp(srcIdx, 0, srcCount - 1)]);
                }
            }
            else
            {
                HeaderConfig cfg = _activeDefaultHeaderConfig;
                double dirMult = cfg.Clockwise ? 1.0 : -1.0;
                _idleFanAngle = (_idleFanAngle + dirMult * cfg.Speed * 3.4 * dt) % (2.0 * Math.PI);
                if (_idleFanAngle < 0) _idleFanAngle += 2.0 * Math.PI;

                Color baseCol = CaseFanVisualizer.ResolveThemeColor(cfg.Theme, cfg.CustomColor, now, 0, 1, 0f);
                const double tailLen = Math.PI * 1.4;

                for (int i = 0; i < numDots; i++)
                {
                    double phi = (2.0 * Math.PI * i) / numDots;
                    double diff = cfg.Clockwise ? (_idleFanAngle - phi) : (phi - _idleFanAngle);
                    while (diff < 0) diff += 2.0 * Math.PI;
                    diff %= 2.0 * Math.PI;

                    double brightness = diff <= tailLen ? Math.Pow(1.0 - diff / tailLen, 1.8) * 0.85 : 0.0;
                    Color c = brightness > 0.02
                        ? Color.FromRgb((byte)(baseCol.R * brightness), (byte)(baseCol.G * brightness), (byte)(baseCol.B * brightness))
                        : Color.FromRgb(28, 30, 38);
                    SetFanDotColor(i, c, brightness);
                }
            }
        }

        private void UpdateMousePreviewAndIdleSync(DateTime now)
        {
            bool previewVisible = OpenRgbPage.IsVisible;
            bool shouldSyncIdleHardware = !_isStreaming && _openRgbWanted && _rgbManager.Connected && _activeMouseConfig.Enabled &&
                                          (_activeMouseConfig.CursorReactivity ||
                                           _activeMouseConfig.Effect is "cursor_velocity" or "click_flash" or "static_accent" or "underglow_wave");

            if (!previewVisible && !shouldSyncIdleHardware) return;

            MouseActivitySnapshot activity = _mouseTracker.Poll();

            if (!_activeMouseConfig.Enabled)
            {
                if (previewVisible)
                {
                    Color off = Color.FromRgb(32, 35, 44);
                    _mouseWheelBrush.Color = off;
                    _mouseLogoBrush.Color = off;
                    _mouseStripBrush.Color = off;
                    _mouseLogoGlowBrush.Color = Color.FromArgb(0, 0, 0, 0);
                    _mouseStripGlowBrush.Color = Color.FromArgb(0, 0, 0, 0);
                    MouseActivityReadout.Text = "MOUSE OFF";
                }
                return;
            }

            Color themeCol = ThemeManager.CurrentPalette.Primary;
            List<Color>? previewCols = null;
            bool audioActive;
            lock (_frameLock)
            {
                audioActive = _isStreaming && (now - _lastPacketTimeUtc).TotalSeconds < 0.6;
                if (audioActive) previewCols = _latestMousePreviewColors;
            }

            if (!audioActive)
            {
                float ambientIdlePulse = (float)(Math.Sin(_animPhase * 0.9) * 0.14 + 0.16);
                previewCols = _localMouseRenderer.RenderMouseLeds(3, _activeMouseConfig, themeCol, 0f, 0f, ambientIdlePulse, null, activity);

                if (shouldSyncIdleHardware && (now - _lastIdleMouseSyncUtc).TotalMilliseconds >= 33)
                {
                    _lastIdleMouseSyncUtc = now;
                    HeaderConfig cfg = _activeDefaultHeaderConfig;
                    Task.Run(() => _rgbManager.Sync(Color.FromRgb(0, 0, 0), themeCol, 0f, 0f, 0f, null, _audioEngine.DecayRate, cfg, activity));
                }
            }

            if (previewVisible && previewCols != null && previewCols.Count > 0)
            {
                Color wheelCol = previewCols[0];
                Color logoCol = previewCols[previewCols.Count / 2];
                Color stripCol = previewCols[^1];

                _mouseWheelBrush.Color = wheelCol;
                _mouseLogoBrush.Color = logoCol;
                _mouseStripBrush.Color = stripCol;
                _mouseLogoGlowBrush.Color = Color.FromArgb(0x45, logoCol.R, logoCol.G, logoCol.B);
                _mouseStripGlowBrush.Color = Color.FromArgb(0x48, stripCol.R, stripCol.G, stripCol.B);

                MouseActivityReadout.Text = activity.ClickFlash > 0.25f ? "CLICK PULSE"
                    : (activity.Velocity > 0.15f ? $"MOVE {(int)(activity.Velocity * 100)}%"
                    : (audioActive ? "AUDIO SYNC" : "LIVE MOUSE"));
            }
        }

        private void SetFanDotColor(int index, Color color, double? explicitBrightness = null)
        {
            _fanDotBrushes[index].Color = color;
            double lum = explicitBrightness ?? ((color.R + color.G + color.B) / (3.0 * 255.0));
            byte glowAlpha = lum > 0.14 ? (byte)Math.Clamp(lum * 85.0, 0, 95) : (byte)0;
            _fanGlowBrushes[index].Color = Color.FromArgb(glowAlpha, color.R, color.G, color.B);
        }

        // =====================================================================
        // STREAMING / LISTENING CONTROL
        // =====================================================================
        private void Start_Click(object? sender, RoutedEventArgs e)
        {
            if (_isStreaming) StopStreaming();
            else StartStreaming();
        }

        private void StartStreaming()
        {
            if (Program.SmokeTest) return;
            Interlocked.Exchange(ref _packetsReceivedCount, 0);
            Interlocked.Exchange(ref _lastPacketReportTicksUtc, DateTime.UtcNow.Ticks);
            _rgbSuppressedBlackoutSent = false;

            if (_syncMode == SyncMode.PhoneToPc)
            {
                _audioEngine.OnPcmChunkReady = null;
                _audioEngine.ResetDsp(AudioEngine.TargetSampleRate);

                if (!_networkEngine.StartListener())
                {
                    ShowToast($"Could not bind UDP port {NetworkEngine.UdpPort}. Check if another instance is running.");
                    return;
                }

                _isStreaming = true;
                _networkEngine.StartDiscoveryResponder();
                StatusPill.Text = $"LISTENING :{NetworkEngine.UdpPort}";
                HeroHeadlineText.Text = $"Listening on :{NetworkEngine.UdpPort}";
                SpectrumModeBadge.Text = "WAITING...";
            }
            else if (_syncMode == SyncMode.PcToPhone)
            {
                if (!NetworkEngine.TryParseEndpoint(PhoneIpEntry.Text ?? "", out string host, out int port))
                {
                    ShowToast("Enter a private numeric IPv4 address and valid port, or click Discover.");
                    return;
                }

                var selectedDev = AudioSourceCombo.SelectedItem as AudioDeviceInfo;
                if (!_networkEngine.StartSender(host, port))
                {
                    ShowToast($"Could not initialize UDP target '{host}:{port}'.");
                    return;
                }

                _audioEngine.OnPcmChunkReady = chunk => _networkEngine.SendAudioChunk(chunk);
                if (!_audioEngine.StartLoopback(selectedDev))
                {
                    _networkEngine.StopSender();
                    _audioEngine.OnPcmChunkReady = null;
                    ShowToast("Audio capture failed — check System Logs for details.");
                    return;
                }

                _isStreaming = true;
                StatusPill.Text = "STREAMING";
                HeroHeadlineText.Text = $"Streaming · {host}";
                SpectrumModeBadge.Text = "LIVE 60 FPS";
            }
            else
            {
                var selectedDev = AudioSourceCombo.SelectedItem as AudioDeviceInfo;
                _audioEngine.OnPcmChunkReady = null;
                if (!_audioEngine.StartLoopback(selectedDev))
                {
                    ShowToast("Audio loopback failed — install via Homebrew: brew install ffmpeg blackhole-2ch");
                    return;
                }

                _isStreaming = true;
                StatusPill.Text = "DESKTOP SYNC";
                HeroHeadlineText.Text = "Desktop Sync Active";
                SpectrumModeBadge.Text = "LIVE 60 FPS";
            }

            RbPhoneToPc.IsEnabled = false;
            RbPcToPhone.IsEnabled = false;
            RbDesktopOnly.IsEnabled = false;
            AudioSourceCombo.IsEnabled = false;
            RefreshAudioBtn.IsEnabled = false;
            PhoneIpEntry.IsEnabled = false;

            UpdateActionButtonsVisualState();
            UpdateStatusPillVisualState();
            SaveSettings();
        }

        private void StopMesh()
        {
            Interlocked.Exchange(ref _meshHost, null)?.Dispose();
            _meshWindow?.Close();
        }

        private void Mesh_Click(object? sender, RoutedEventArgs e)
        {
            if (_meshWindow != null) { _meshWindow.Activate(); return; }
            var dialog = new Window { Title = "Glyphix Live Mesh", Width = 460, Height = 355, WindowStartupLocation = WindowStartupLocation.CenterOwner };
            var panel = new StackPanel { Margin = new Thickness(20) };
            var info = new TextBlock { Text = "Start Desktop Only capture first. Live Mesh shares eight visual levels, never audio. Pair only devices you trust.", TextWrapping = Avalonia.Media.TextWrapping.Wrap, Margin = new Thickness(0,0,0,12) };
            var address = new TextBox { Text = Glyphix.LiveMesh.MeshWire.IsLocal(_networkEngine.LocalIP) ? _networkEngine.LocalIP : "127.0.0.1" };
            var code = new TextBox { IsReadOnly = true, Text = "", Margin = new Thickness(0,8,0,8) };
            var status = new TextBlock { Text = "Not sharing", TextWrapping = Avalonia.Media.TextWrapping.Wrap, Margin = new Thickness(0,8,0,8) };
            var pair = new Button { Content = "Create private invitation", Margin = new Thickness(0,8,0,0) };
            var copy = new Button { Content = "Copy pairing code", IsEnabled = false };
            var stop = new Button { Content = "Stop sharing", Margin = new Thickness(0,8,0,0) };
            panel.Children.Add(info);
            panel.Children.Add(new TextBlock { Text = "Private LAN IPv4 address" });
            panel.Children.Add(address); panel.Children.Add(pair); panel.Children.Add(code); panel.Children.Add(copy); panel.Children.Add(status); panel.Children.Add(stop);
            dialog.Content = panel;
            _meshWindow = dialog;
            var timer = new Avalonia.Threading.DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
            timer.Tick += (_, _) =>
            {
                var host = _meshHost;
                if (host == null) return;
                if (!_isStreaming || _syncMode != SyncMode.DesktopOnly) { dialog.Close(); return; }
                if (!host.PairingPending) { code.Text = ""; copy.IsEnabled = false; }
                pair.IsEnabled = !host.PairingPending && host.PeerCount < Glyphix.LiveMesh.NativeMeshHost.MaxPeers;
                status.Text = host.PeerCount + " paired viewer(s)" + (host.PairingPending ? " · waiting for a private pairing" : " · ready");
            };
            pair.Click += (_, _) =>
            {
                if (!_isStreaming || _syncMode != SyncMode.DesktopOnly) { status.Text = "Choose Desktop Only and start capture first."; return; }
                try
                {
                    if (_meshHost == null) _meshHost = new Glyphix.LiveMesh.NativeMeshHost((address.Text ?? "").Trim());
                    code.Text = _meshHost.CreateInvitation(); copy.IsEnabled = true; address.IsEnabled = false; pair.IsEnabled = false;
                    status.Text = "Invitation expires in five minutes. Share it privately.";
                }
                catch (Exception) { status.Text = "Unable to start or pair. Check the local IP address and available pairing slots."; }
            };
            copy.Click += async (_, _) => { try { if (dialog.Clipboard != null) await dialog.Clipboard.SetTextAsync(code.Text ?? ""); } catch (Exception) { status.Text = "Clipboard unavailable; select and copy the code manually."; } await Task.CompletedTask; };
            stop.Click += (_, _) => dialog.Close();
            dialog.Closed += (_, _) =>
            {
                timer.Stop(); _meshWindow = null; code.Text = "";
                Interlocked.Exchange(ref _meshHost, null)?.Dispose();
            };
            timer.Start(); dialog.Show(this);
        }

        private void ProjectM_Click(object? sender, RoutedEventArgs e)
        {
            if (_projectMWindow != null) { _projectMWindow.Activate(); return; }
            var dialog = new Window { Title = "Glyphix Worlds · projectM", Width = 450, Height = 540, CanResize = false,
                WindowStartupLocation = WindowStartupLocation.CenterOwner };
            var panel = new StackPanel { Margin = new Thickness(20), Spacing = 8 };
            var info = new TextBlock { Text = "Explore a local MilkDrop-style visual scene rendered by projectM. Reduced motion is the default. Live movement requires an existing Desktop Only capture and your explicit choice. No audio is sent to the network. Visual effects may still cause discomfort; stop if needed.", TextWrapping = TextWrapping.Wrap };
            var image = new Image { Width = ProjectMPreview.Width, Height = ProjectMPreview.Height, Stretch = Stretch.Uniform };
            var status = new TextBlock { Text = ProjectMPreview.IsAvailable ? "Paused · render a still or opt into live movement." : "This build does not include the optional projectM renderer. See the macOS build instructions.", TextWrapping = TextWrapping.Wrap };
            var still = new Button { Content = "Render still (reduced motion)", IsEnabled = ProjectMPreview.IsAvailable };
            var live = new Button { Content = "Start gentle live preview", IsEnabled = ProjectMPreview.IsAvailable };
            var stop = new Button { Content = "Stop / clear", IsEnabled = false };
            panel.Children.Add(info);
            panel.Children.Add(new Border { Background = Brushes.Black, Width = 322, Height = 182, Child = image });
            panel.Children.Add(status); panel.Children.Add(still); panel.Children.Add(live); panel.Children.Add(stop);
            dialog.Content = new ScrollViewer { Content = panel }; _projectMWindow = dialog;
            ProjectMPreview? renderer = null;
            CancellationTokenSource? active = null;
            bool liveCapture = false;
            void SetImage(Avalonia.Media.Imaging.Bitmap? next)
            {
                var old = image.Source as IDisposable;
                image.Source = next; old?.Dispose();
            }
            void StopPreview(bool clear = true)
            {
                var previous = active; active = null;
                previous?.Cancel();
                if (liveCapture && _syncMode == SyncMode.DesktopOnly) _audioEngine.OnPcmChunkReady = null;
                liveCapture = false; _projectMPcm.Clear();
                renderer?.Dispose(); renderer = null;
                if (clear) SetImage(null);
                still.IsEnabled = live.IsEnabled = ProjectMPreview.IsAvailable;
                stop.IsEnabled = false; status.Text = "Paused · no audio or visual process active.";
            }
            async Task StartPreview(bool animate)
            {
                if (active != null || !ProjectMPreview.IsAvailable) return;
                if (animate && (!_isStreaming || _syncMode != SyncMode.DesktopOnly))
                { status.Text = "Start Desktop Only capture first, then choose live preview."; return; }
                StopPreview();
                var session = new CancellationTokenSource(); active = session;
                still.IsEnabled = live.IsEnabled = false; stop.IsEnabled = true;
                try
                {
                    renderer = new ProjectMPreview();
                    if (animate)
                    {
                        liveCapture = true; _projectMPcm.Enable();
                        _audioEngine.OnPcmChunkReady = _projectMPcm.Publish;
                    }
                    status.Text = animate ? "Live · embedded preview at up to two dim frames per second." : "Rendering a silent still…";
                    do
                    {
                        if (animate && (!_isStreaming || _syncMode != SyncMode.DesktopOnly)) break;
                        var pcm = animate ? _projectMPcm.Snapshot() : new byte[ProjectMPreview.PcmBytes];
                        byte[] frame;
                        try { frame = await renderer.RenderAsync(pcm, session.Token); }
                        finally { Array.Clear(pcm); }
                        if (session.IsCancellationRequested || active != session) break;
                        SetImage(ProjectMPreview.Decode(frame));
                        if (!animate) break;
                        await Task.Delay(TimeSpan.FromMilliseconds(500), session.Token);
                    } while (!session.IsCancellationRequested);
                    if (active == session)
                    {
                        StopPreview(clear: animate);
                        if (!animate) status.Text = "Reduced motion · still image, no audio capture or active visual process.";
                    }
                }
                catch (Exception)
                {
                    if (active == session)
                    {
                        StopPreview();
                        status.Text = "Unable to render projectM. Check that the bundled libraries and graphics driver are available.";
                    }
                }
                finally { session.Dispose(); }
            }
            still.Click += async (_, _) => await StartPreview(false);
            live.Click += async (_, _) => await StartPreview(true);
            stop.Click += (_, _) => StopPreview();
            dialog.Deactivated += (_, _) => { if (liveCapture) StopPreview(); };
            dialog.Closed += (_, _) => { StopPreview(); _projectMWindow = null; };
            dialog.Show(this);
        }

        private void StopStreaming()
        {
            StopLedFx();
            StopMesh();
            _projectMWindow?.Close();
            _isStreaming = false;
            _audioEngine.OnPcmChunkReady = null;
            _audioEngine.Stop();
            _networkEngine.StopListener();
            _networkEngine.StopSender();
            _networkEngine.StopDiscoveryResponder();
            _rgbManager.TurnOffLeds();

            lock (_frameLock)
            {
                Array.Clear(_latestSpectrum, 0, _latestSpectrum.Length);
                _latestAudioEnergy = 0f;
                _latestRawLevel = 0f;
                _latestPulse = 0f;
                _latestFanPreviewColors = null;
                _latestMousePreviewColors = null;
                _lastPacketTimeUtc = DateTime.MinValue;
            }

            StatusPill.Text = "Standby";
            SpectrumModeBadge.Text = "Idle Wave";

            RbPhoneToPc.IsEnabled = true;
            RbPcToPhone.IsEnabled = true;
            RbDesktopOnly.IsEnabled = true;
            PhoneIpEntry.IsEnabled = true;
            ApplyDirectionUi();
            UpdateActionButtonsVisualState();
            UpdateStatusPillVisualState();
            EnqueueLog("Stopped audio sync session.");
        }

        private void UpdateActionButtonsVisualState(bool animate = true)
        {
            if (StartBtn == null || StartBtnLabel == null) return;
            var p = ThemeManager.CurrentPalette;
            if (_isStreaming)
            {
                ThemeManager.AnimateBrush(_startBtnBgBrush, p.Error, animate, 320);
                ThemeManager.AnimateBrush(_startBtnFgBrush, p.OnError, animate, 320);
                FabWaveformIcon.IsVisible = false;
                FabStopIcon.IsVisible = true;
                StartBtnLabel.Text = _syncMode switch
                {
                    SyncMode.PhoneToPc => "STOP LISTENER",
                    SyncMode.PcToPhone => "STOP STREAMING",
                    _ => "STOP SYNC"
                };
            }
            else
            {
                ThemeManager.AnimateBrush(_startBtnBgBrush, p.Primary, animate, 420);
                ThemeManager.AnimateBrush(_startBtnFgBrush, p.OnPrimary, animate, 420);
                FabWaveformIcon.IsVisible = true;
                FabStopIcon.IsVisible = false;
                StartBtnLabel.Text = _syncMode switch
                {
                    SyncMode.PhoneToPc => "START LISTENER",
                    SyncMode.PcToPhone => "START STREAMING",
                    _ => "START SYNC"
                };
            }
        }

        private void UpdateStatusPillVisualState(bool animate = true)
        {
            if (StatusPill == null) return;
            var p = ThemeManager.CurrentPalette;
            ThemeManager.AnimateBrush(_statusPillFgBrush, (_isStreaming || _isDiscovering) ? p.Primary : p.OnSurfaceVariant, animate, 380);
        }

        // =====================================================================
        // DISCOVERY
        // =====================================================================
        private async void Discover_Click(object? sender, RoutedEventArgs e)
        {
            if (_isDiscovering) { _discoveryCts?.Cancel(); return; }

            _isDiscovering = true;
            _discoveryCts = new CancellationTokenSource();
            DiscoverBtn.Content = "Cancel";
            StatusPill.Text = "SEARCHING...";
            UpdateStatusPillVisualState();

            string? foundIp = null;
            try { foundIp = await _networkEngine.DiscoverPhoneAsync(_discoveryCts.Token, PhoneIpEntry.Text); }
            catch (OperationCanceledException) { EnqueueLog("Discovery cancelled."); }
            finally
            {
                _isDiscovering = false;
                _discoveryCts?.Dispose();
                _discoveryCts = null;
                DiscoverBtn.Content = "Discover";
            }

            if (!string.IsNullOrWhiteSpace(foundIp))
            {
                PhoneIpEntry.Text = foundIp;
                StatusPill.Text = "PHONE FOUND";
                ShowToast($"Discovered Nothing Phone at {foundIp}");
                EnqueueLog($"Discovery: Found Nothing Phone at {foundIp}");
                SaveSettings();
            }
            else if (!_isStreaming)
            {
                StatusPill.Text = "Standby";
                ShowToast("No Nothing Phone detected on the local network.");
            }

            UpdateStatusPillVisualState();
        }

        // =====================================================================
        // OPENRGB, MICE & PER-HEADER CONFIG WIRING
        // =====================================================================
        private void OpenRgb_Toggle(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            SetOpenRgbEnabled(OpenRgbEnable.IsChecked == true);
        }

        private void OpenRgbTab_Toggle(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            SetOpenRgbEnabled(OpenRgbTabEnable.IsChecked == true);
        }

        private void SetOpenRgbEnabled(bool enabled)
        {
            _suppressUiEvents = true;
            try { OpenRgbEnable.IsChecked = enabled; OpenRgbTabEnable.IsChecked = enabled; }
            finally { _suppressUiEvents = false; }

            _openRgbWanted = enabled;
            _settings.OpenRgbEnabled = enabled;
            SaveSettings();

            if (enabled)
            {
                OpenRgbStatusSubtext.Text = $"Connecting to OpenRGB SDK ({_rgbManager.Host}:{_rgbManager.Port})...";
                OpenRgbHeroTitle.Text = "Connecting...";
                SidebarHardwareText.Text = "OpenRGB: Connecting...";
                SaveCurrentHeaderConfigFromUi();
                Task.Run(() =>
                {
                    bool ok = ConnectOpenRgbBackground(autoLaunch: true);
                    Dispatcher.UIThread.Post(() =>
                    {
                        if (!ok)
                        {
                            OpenRgbStatusSubtext.Text = $"OpenRGB SDK not detected on {_rgbManager.Host}:{_rgbManager.Port}";
                            OpenRgbHeroTitle.Text = "Not Detected";
                            SidebarHardwareText.Text = "OpenRGB: Offline";
                        }
                    });
                });
            }
            else
            {
                OpenRgbStatusSubtext.Text = "Drive mice, fans, RAM & strips";
                SidebarHardwareText.Text = "OpenRGB: Disconnected";
                Task.Run(() => _rgbManager.Disconnect());
                ApplyDetectedHeaders(new List<string> { "OpenRGB Disconnected" });
                RenderOpenRgbDevices(new List<OpenRgbDeviceSnapshot>());
            }
        }

        private void ScanRgb_Click(object? sender, RoutedEventArgs e)
        {
            ScanRgbBtn.IsEnabled = false;
            ScanRgbBtn.Content = "Scanning...";
            ScanConnectedItemsBtn.IsEnabled = false;
            ScanConnectedItemsBtn.Content = "Scanning...";
            OpenRgbConnectBtn.IsEnabled = false;
            OpenRgbConnectBtn.Content = "Scanning...";

            if (OpenRgbEnable.IsChecked != true || OpenRgbTabEnable.IsChecked != true)
            {
                _suppressUiEvents = true;
                OpenRgbEnable.IsChecked = true;
                OpenRgbTabEnable.IsChecked = true;
                _suppressUiEvents = false;
                _openRgbWanted = true;
                _settings.OpenRgbEnabled = true;
            }

            OpenRgbHeroTitle.Text = "Scanning...";
            SidebarHardwareText.Text = "OpenRGB: Scanning...";
            SaveCurrentHeaderConfigFromUi();

            Task.Run(() =>
            {
                bool ok = ConnectOpenRgbBackground(autoLaunch: true);
                var headers = ok ? _rgbManager.GetDetectedHeaders() : new List<string> { "No OpenRGB Connected" };
                var devices = ok ? _rgbManager.GetDeviceSnapshots() : new List<OpenRgbDeviceSnapshot>();
                Dispatcher.UIThread.Post(() =>
                {
                    ScanRgbBtn.Content = "Scan RGB";
                    ScanRgbBtn.IsEnabled = true;
                    ScanConnectedItemsBtn.Content = "Scan Connected Items";
                    ScanConnectedItemsBtn.IsEnabled = true;
                    OpenRgbConnectBtn.Content = "Connect / Scan";
                    OpenRgbConnectBtn.IsEnabled = true;
                    ApplyDetectedHeaders(headers);
                    RenderOpenRgbDevices(devices);
                });
            });
        }

        private void RenderOpenRgbDevices(List<OpenRgbDeviceSnapshot> devices)
        {
            _openRgbDevices = devices ?? new List<OpenRgbDeviceSnapshot>();
            OpenRgbDeviceListPanel.Children.Clear();

            if (!_rgbManager.Connected || _openRgbDevices.Count == 0)
            {
                _hasDetectedFanDevices = false;
                UpdateFansTabVisibility();
                OpenRgbHeroTitle.Text = _openRgbWanted ? "Not Connected" : "Disconnected";
                OpenRgbHeroSubtitle.Text = "Mice, mousemats, fans, RAM, strips & peripherals";
                OpenRgbDeviceCountBadge.Text = "0 DEVICES";
                SidebarHardwareText.Text = _openRgbWanted ? "OpenRGB: Not Detected" : "OpenRGB: Disconnected";
                OpenRgbEmptyState.IsVisible = true;
                OpenRgbDeviceListPanel.IsVisible = false;
                OpenRgbTestBtn.IsEnabled = false;
                OpenRgbBlackoutBtn.IsEnabled = false;
                return;
            }

            int totalLeds = _openRgbDevices.Sum(d => d.LedCount);
            int miceCount = _openRgbDevices.Count(d => d.IsMouseDevice);
            int fanControllers = _openRgbDevices.Count(d => d.IsArgbFanController);
            OpenRgbHeroTitle.Text = $"Connected · {_openRgbDevices.Count} Controller{(_openRgbDevices.Count == 1 ? "" : "s")}";
            OpenRgbHeroSubtitle.Text = $"{totalLeds} LEDs · {miceCount} {(miceCount == 1 ? "mouse" : "mice")} · {fanControllers} fan header{(fanControllers == 1 ? "" : "s")}";
            OpenRgbDeviceCountBadge.Text = $"{_openRgbDevices.Count} DEVICE{(_openRgbDevices.Count == 1 ? "" : "S")}";
            OpenRgbStatusSubtext.Text = $"Connected · {_openRgbDevices.Count} device(s) ({miceCount} {(miceCount == 1 ? "mouse" : "mice")})";
            SidebarHardwareText.Text = $"OpenRGB: {_openRgbDevices.Count} dev · {miceCount} {(miceCount == 1 ? "mouse" : "mice")}";

            OpenRgbEmptyState.IsVisible = false;
            OpenRgbDeviceListPanel.IsVisible = true;
            OpenRgbTestBtn.IsEnabled = true;
            OpenRgbBlackoutBtn.IsEnabled = true;

            int count = _openRgbDevices.Count;
            for (int i = 0; i < count; i++)
            {
                var dev = _openRgbDevices[i];
                CornerRadius cr = count == 1
                    ? new CornerRadius(20)
                    : (i == 0 ? new CornerRadius(20, 20, 6, 6)
                    : (i == count - 1 ? new CornerRadius(6, 6, 20, 20) : new CornerRadius(6)));

                var rowBorder = new Border
                {
                    CornerRadius = cr,
                    Padding = new Thickness(16, 12),
                    Margin = new Thickness(0, 0, 0, i < count - 1 ? 3 : 0),
                    [!Border.BackgroundProperty] = this.GetResourceObservable("SurfaceContainerBrush").ToBinding()
                };

                var dock = new DockPanel();

                var toggle = new CheckBox
                {
                    IsChecked = !_disabledOpenRgbDevices.Contains(dev.Key),
                    VerticalAlignment = VerticalAlignment.Center
                };
                toggle.Classes.Add("m3-switch");

                string deviceKey = dev.Key;
                string deviceName = dev.Name;
                toggle.IsCheckedChanged += (_, _) =>
                {
                    bool on = toggle.IsChecked == true;
                    if (on) _disabledOpenRgbDevices.Remove(deviceKey);
                    else _disabledOpenRgbDevices.Add(deviceKey);
                    _rgbManager.SetDeviceEnabled(deviceKey, on);
                    SaveSettings();
                    EnqueueLog($"OpenRGB: {(on ? "Enabled" : "Disabled")} '{deviceName}'.");
                };
                DockPanel.SetDock(toggle, Dock.Right);
                dock.Children.Add(toggle);

                var infoStack = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 12, 0) };
                var titleRow = new StackPanel { Orientation = Orientation.Horizontal };
                var nameText = new TextBlock { Text = dev.Name, TextTrimming = TextTrimming.CharacterEllipsis, MaxWidth = 210 };
                nameText.Classes.Add("m3-setting-title");
                titleRow.Children.Add(nameText);

                string roleTag = dev.IsMouseDevice
                    ? (dev.DeviceType.Equals("Mousemat", StringComparison.OrdinalIgnoreCase) ? "MOUSEMAT" : "MOUSE")
                    : (dev.IsArgbFanController ? "ARGB FAN" : dev.DeviceType.ToUpperInvariant());

                var roleBadge = new Border
                {
                    CornerRadius = new CornerRadius(6),
                    Padding = new Thickness(6, 2),
                    Margin = new Thickness(8, 0, 0, 0),
                    VerticalAlignment = VerticalAlignment.Center,
                    [!Border.BackgroundProperty] = this.GetResourceObservable(dev.IsMouseDevice ? "PrimaryContainerBrush" : "SurfaceHighBrush").ToBinding()
                };
                var roleBadgeText = new TextBlock
                {
                    Text = roleTag,
                    FontFamily = ThemeManager.GetNTypeFontFamily(),
                    FontSize = 9,
                    FontWeight = FontWeight.Bold,
                    [!TextBlock.ForegroundProperty] = this.GetResourceObservable(dev.IsMouseDevice ? "PrimaryBrush" : "TextSecondaryBrush").ToBinding()
                };
                roleBadge.Child = roleBadgeText;
                titleRow.Children.Add(roleBadge);

                var metaText = new TextBlock { Text = $"{dev.LedCount} LEDs · {dev.ZoneCount} zone{(dev.ZoneCount == 1 ? "" : "s")}", Margin = new Thickness(0, 2, 0, 0) };
                metaText.Classes.Add("m3-setting-sub");

                infoStack.Children.Add(titleRow);
                infoStack.Children.Add(metaText);
                dock.Children.Add(infoStack);

                rowBorder.Child = dock;
                OpenRgbDeviceListPanel.Children.Add(rowBorder);
            }
        }

        private void MouseConfig_Changed(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            ApplyMouseConfigFromUi(save: true);
        }

        private void MouseEffectTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.IsChecked == true && rb.Tag is string effectDisplay)
            {
                _selectedMouseEffectDisplay = effectDisplay;
                ApplyMouseConfigFromUi(save: true);
            }
        }

        private async void MouseColorPicker_Click(object? sender, RoutedEventArgs e)
        {
            var dlg = new ColorPickerDialog(_mouseCustomColor);
            Color? chosen = await dlg.ShowDialog<Color?>(this);
            if (chosen.HasValue)
            {
                _mouseCustomColor = chosen.Value;
                _mouseCustomHex = PersistedHeaderConfig.ToHex(_mouseCustomColor);
                UpdateMouseColorSwatch(_mouseCustomColor);

                _suppressUiEvents = true;
                MouseSyncThemeColor.IsChecked = false;
                _suppressUiEvents = false;

                ApplyMouseConfigFromUi(save: true);
            }
        }

        private void UpdateMouseColorSwatch(Color color)
        {
            string hex = PersistedHeaderConfig.ToHex(color);
            MouseColorSwatchBtn.Background = new SolidColorBrush(color);
            MouseColorSwatchBtn.Content = hex;
            double lum = (0.299 * color.R + 0.587 * color.G + 0.114 * color.B) / 255.0;
            MouseColorSwatchBtn.Foreground = lum > 0.55 ? Brushes.Black : Brushes.White;
        }

        private void ApplyMouseConfigFromUi(bool save)
        {
            bool enabled = MouseRgbEnable.IsChecked == true;
            bool syncTheme = MouseSyncThemeColor.IsChecked == true;
            bool cursorReactive = MouseCursorReactivity.IsChecked == true;

            _activeMouseConfig = new MouseRgbConfig
            {
                Enabled = enabled,
                Effect = MousePresetMaps.ResolveEffect(_selectedMouseEffectDisplay),
                SyncColorWithTheme = syncTheme,
                CustomColor = _mouseCustomColor,
                CursorReactivity = cursorReactive
            };

            _rgbManager.UpdateMouseConfig(_activeMouseConfig);

            DashMouseEffectBadge.Text = enabled ? _selectedMouseEffectDisplay.ToUpperInvariant() : "OFF";
            DashMouseSubtext.Text = enabled
                ? (cursorReactive ? "Audio + cursor velocity & click FX active" : "Audio-reactive mouse RGB active")
                : "Mouse & mousemat lighting disabled";

            if (save)
            {
                _settings.MouseRgbEnabled = enabled;
                _settings.MouseEffectDisplay = _selectedMouseEffectDisplay;
                _settings.MouseSyncColorWithTheme = syncTheme;
                _settings.MouseCustomHex = _mouseCustomHex;
                _settings.MouseCursorReactivity = cursorReactive;
                SaveSettings();
            }
        }

        private async void OpenRgbTestFlash_Click(object? sender, RoutedEventArgs e)
        {
            if (!_rgbManager.Connected) return;
            OpenRgbTestBtn.IsEnabled = false;
            OpenRgbTestBtn.Content = "Flashing...";
            Color flashCol = ThemeManager.CurrentPalette.Primary;

            await Task.Run(async () =>
            {
                _rgbManager.FlashAllLeds(flashCol);
                await Task.Delay(550);
                if (!_isStreaming) _rgbManager.TurnOffLeds();
            });

            EnqueueLog($"OpenRGB: Sent test flash ({PersistedHeaderConfig.ToHex(flashCol)}) to active controllers.");
            OpenRgbTestBtn.Content = "Test Flash";
            OpenRgbTestBtn.IsEnabled = _rgbManager.Connected;
        }

        private void OpenRgbBlackout_Click(object? sender, RoutedEventArgs e)
        {
            if (!_rgbManager.Connected) return;
            Task.Run(() => _rgbManager.TurnOffLeds());
            EnqueueLog("OpenRGB: Sent blackout to all LEDs.");
        }

        private void RgbBrightnessSlider_ValueChanged(object? sender, RangeBaseValueChangedEventArgs e)
        {
            if (RgbBrightnessText == null) return;
            RgbBrightnessText.Text = $"{(int)Math.Round(RgbBrightnessSlider.Value * 100)}%";
            _rgbManager.Brightness = (float)RgbBrightnessSlider.Value;
            if (!_suppressUiEvents) _settings.RgbBrightness = RgbBrightnessSlider.Value;
        }

        private void ApplyOpenRgbEndpoint_Click(object? sender, RoutedEventArgs e)
        {
            string host = string.IsNullOrWhiteSpace(OpenRgbHostEntry.Text) ? "127.0.0.1" : OpenRgbHostEntry.Text.Trim();
            if (!int.TryParse((OpenRgbPortEntry.Text ?? "").Trim(), out int port) || port < 1 || port > 65535)
            {
                ShowToast("Enter a valid OpenRGB SDK port (1–65535, default 6742).");
                return;
            }

            _settings.OpenRgbHost = host;
            _settings.OpenRgbPort = port;
            _rgbManager.ConfigureEndpoint(host, port);
            OpenRgbEndpointCaption.Text = $"OPENRGB SDK // {host}:{port}";
            SaveSettings();
            EnqueueLog($"OpenRGB: Updated SDK endpoint to {host}:{port}.");
            if (_openRgbWanted) ScanRgb_Click(sender, e);
        }

        private bool ConnectOpenRgbBackground(bool autoLaunch)
        {
            if (!_openRgbWanted || Program.SmokeTest) return false;
            bool connected = _rgbManager.Connect(autoLaunch);
            if (!_openRgbWanted)
            {
                _rgbManager.Disconnect();
                return false;
            }
            return connected;
        }

        private void ApplyDetectedHeaders(List<string> headers)
        {
            if (headers == null || headers.Count == 0) return;

            _hasDetectedFanDevices = _rgbManager.Connected && headers.Any(h =>
                !string.IsNullOrWhiteSpace(h) &&
                !h.StartsWith("No ", StringComparison.OrdinalIgnoreCase) &&
                !h.StartsWith("OpenRGB", StringComparison.OrdinalIgnoreCase));

            _suppressUiEvents = true;
            try
            {
                _detectedHeaders = headers;
                HeaderCombo.ItemsSource = null;
                HeaderCombo.ItemsSource = _detectedHeaders;

                string chosen = _detectedHeaders.Contains(_selectedHeaderKey) ? _selectedHeaderKey : _detectedHeaders[0];
                _selectedHeaderKey = chosen;
                HeaderCombo.SelectedItem = chosen;

                PersistedHeaderConfig seed = _headerConfigs.TryGetValue(SyncAllHeader, out var sa) ? sa : new PersistedHeaderConfig();
                foreach (string h in _detectedHeaders)
                {
                    if (!_headerConfigs.ContainsKey(h)) _headerConfigs[h] = seed.Clone();
                }

                LoadHeaderConfigIntoUi(chosen);
                if (_fanHubLabel != null) _fanHubLabel.Text = FormatHubLabel(chosen);
            }
            finally { _suppressUiEvents = false; }

            UpdateFansTabVisibility();
            PushHeaderConfigsToRgbManager();
        }

        private void UpdateFansTabVisibility()
        {
            if (FansEmptyState == null || FansStudioContent == null) return;
            FansStudioContent.IsVisible = _hasDetectedFanDevices;
            FansEmptyState.IsVisible = !_hasDetectedFanDevices;
            if (!_hasDetectedFanDevices)
            {
                FansEmptySubtitle.Text = _rgbManager.Connected
                    ? "OpenRGB is connected, but no ARGB fan headers were found. Click below to scan again after connecting ARGB fan controllers."
                    : "Scan your OpenRGB SDK controllers to detect connected ARGB fan headers and unlock radial lighting controls.";
            }
        }

        private void HeaderCombo_SelectionChanged(object? sender, SelectionChangedEventArgs e)
        {
            if (_suppressUiEvents || HeaderCombo.SelectedItem is not string header || string.IsNullOrWhiteSpace(header)) return;

            _selectedHeaderKey = header;
            _settings.SelectedHeader = header;
            _suppressUiEvents = true;
            try
            {
                LoadHeaderConfigIntoUi(header);
                if (_fanHubLabel != null) _fanHubLabel.Text = FormatHubLabel(header);
            }
            finally { _suppressUiEvents = false; }

            int leds = FanPresetMaps.ResolveLedCount(_selectedRingLedDisplay);
            if (leds != _currentPreviewLedCount) RebuildFanCanvas(leds);
            PushHeaderConfigsToRgbManager();
            SaveSettings();
        }

        private void LoadHeaderConfigIntoUi(string headerKey)
        {
            if (!_headerConfigs.TryGetValue(headerKey, out var cfg))
            {
                cfg = _headerConfigs.TryGetValue(SyncAllHeader, out var sa) ? sa.Clone() : new PersistedHeaderConfig();
                _headerConfigs[headerKey] = cfg;
            }

            FanVizEnable.IsChecked = cfg.Enabled;
            _fanVizEnabled = cfg.Enabled;
            FanClockwise.IsChecked = cfg.Clockwise;

            _selectedModeDisplay = FanPresetMaps.ModeDisplays.Contains(cfg.ModeDisplay) ? cfg.ModeDisplay : FanPresetMaps.ModeDisplays[0];
            _selectedThemeDisplay = FanPresetMaps.ThemeDisplays.Contains(cfg.ThemeDisplay) ? cfg.ThemeDisplay : FanPresetMaps.ThemeDisplays[0];
            _selectedRingLedDisplay = FanPresetMaps.RingLedDisplays.Contains(cfg.RingLedDisplay) ? cfg.RingLedDisplay : FanPresetMaps.RingLedDisplays[2];
            _selectedFanCountDisplay = FanPresetMaps.FanCountDisplays.Contains(cfg.FanCountDisplay) ? cfg.FanCountDisplay : FanPresetMaps.FanCountDisplays[0];

            SelectRadioByTag(FanModeGrid, _selectedModeDisplay);
            SelectRadioByTag(FanColorThemeGrid, _selectedThemeDisplay);
            SelectRadioByTag(RingLedGrid, _selectedRingLedDisplay);
            SelectRadioByTag(FanCountGrid, _selectedFanCountDisplay);

            SpeedSlider.Value = Math.Clamp(cfg.Speed, 0.2, 3.0);
            SpeedText.Text = $"{SpeedSlider.Value:0.00}x";

            _customColor = PersistedHeaderConfig.ParseHexColor(cfg.CustomHex, Colors.White);
            _customHex = PersistedHeaderConfig.ToHex(_customColor);
            CustomColorDot.Fill = new SolidColorBrush(_customColor);

            Color displaySwatch = string.Equals(_selectedThemeDisplay, "Custom Spectrum Color...", StringComparison.OrdinalIgnoreCase)
                ? _customColor
                : FanPresetMaps.GetPresetColor(_selectedThemeDisplay, _customColor);
            UpdateColorSwatch(displaySwatch);

            _activeDefaultHeaderConfig = cfg.ToHeaderConfig();
        }

        private void SaveCurrentHeaderConfigFromUi()
        {
            string key = string.IsNullOrWhiteSpace(_selectedHeaderKey) ? SyncAllHeader : _selectedHeaderKey;
            var cfg = new PersistedHeaderConfig
            {
                Enabled = FanVizEnable.IsChecked == true,
                Clockwise = FanClockwise.IsChecked == true,
                ModeDisplay = _selectedModeDisplay,
                ThemeDisplay = _selectedThemeDisplay,
                CustomHex = _customHex,
                RingLedDisplay = _selectedRingLedDisplay,
                FanCountDisplay = _selectedFanCountDisplay,
                Speed = (float)SpeedSlider.Value
            };

            _fanVizEnabled = cfg.Enabled;
            _headerConfigs[key] = cfg;

            if (key.Contains("Sync All", StringComparison.OrdinalIgnoreCase))
            {
                foreach (string h in _detectedHeaders)
                {
                    if (!h.Contains("Sync All", StringComparison.OrdinalIgnoreCase)) _headerConfigs[h] = cfg.Clone();
                }
            }

            _activeDefaultHeaderConfig = cfg.ToHeaderConfig();
            PushHeaderConfigsToRgbManager();
            SaveSettings();
        }

        private void PushHeaderConfigsToRgbManager()
        {
            var mapped = new Dictionary<string, HeaderConfig>(StringComparer.OrdinalIgnoreCase);
            foreach (var kv in _headerConfigs) mapped[kv.Key] = kv.Value.ToHeaderConfig();
            Task.Run(() => _rgbManager.UpdateHeaderConfigs(mapped));
        }

        // =====================================================================
        // NAVIGATION, WINDOW CHROME & CONTROL HANDLERS
        // =====================================================================
        private void NavTab_Checked(object? sender, RoutedEventArgs e)
        {
            if (sender is not RadioButton rb || rb.IsChecked != true) return;
            if (SyncPage == null || OpenRgbPage == null || FansPage == null || SettingsPage == null) return;

            SyncPage.IsVisible = rb == NavSyncTab;
            OpenRgbPage.IsVisible = rb == NavOpenRgbTab;
            FansPage.IsVisible = rb == NavFansTab;
            SettingsPage.IsVisible = rb == NavSettingsTab;

            TopBarTitle.Text = rb == NavSyncTab ? "Dashboard"
                : rb == NavOpenRgbTab ? "OpenRGB & Mice"
                : rb == NavFansTab ? "ARGB Fans"
                : "Settings";
        }

        private void JumpToOpenRgb_Click(object? sender, RoutedEventArgs e) => NavOpenRgbTab.IsChecked = true;
        private void JumpToFans_Click(object? sender, RoutedEventArgs e) => NavFansTab.IsChecked = true;

        private void TopBar_PointerPressed(object? sender, PointerPressedEventArgs e)
        {
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
            {
                if (e.ClickCount == 2) MaxRestore_Click(sender, e);
                else BeginMoveDrag(e);
            }
        }

        private void Minimize_Click(object? sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
        private void MaxRestore_Click(object? sender, RoutedEventArgs e) => WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
        private void Close_Click(object? sender, RoutedEventArgs e) => Close();

        private void SyncDir_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true) return;

            if (rb == RbPhoneToPc) _syncMode = SyncMode.PhoneToPc;
            else if (rb == RbPcToPhone) _syncMode = SyncMode.PcToPhone;
            else _syncMode = SyncMode.DesktopOnly;

            _settings.Direction = SyncModeToKey(_syncMode);
            ApplyDirectionUi();
            UpdateActionButtonsVisualState();
            SaveSettings();
        }

        private void ApplyDirectionUi()
        {
            if (_syncMode == SyncMode.PhoneToPc)
            {
                PcIpBox.IsVisible = true;
                AudioSourceBox.IsVisible = false;
                PhoneIpBox.IsVisible = false;
                DesktopOnlyBox.IsVisible = false;
                AudioSourceCombo.IsEnabled = false;
                RefreshAudioBtn.IsEnabled = false;
                HeroCaptionText.Text = "Phone to Mac · OpenRGB Sync";
                SidebarModeText.Text = "Phone → Mac";
            }
            else if (_syncMode == SyncMode.PcToPhone)
            {
                PcIpBox.IsVisible = false;
                AudioSourceBox.IsVisible = true;
                PhoneIpBox.IsVisible = true;
                DesktopOnlyBox.IsVisible = false;
                AudioSourceCombo.IsEnabled = !_isStreaming;
                RefreshAudioBtn.IsEnabled = !_isStreaming;
                HeroCaptionText.Text = "Mac to Phone · Glyph Stream";
                SidebarModeText.Text = "Mac → Phone";
            }
            else
            {
                PcIpBox.IsVisible = false;
                AudioSourceBox.IsVisible = true;
                PhoneIpBox.IsVisible = false;
                DesktopOnlyBox.IsVisible = true;
                AudioSourceCombo.IsEnabled = !_isStreaming;
                RefreshAudioBtn.IsEnabled = !_isStreaming;
                HeroCaptionText.Text = "Desktop Only · Local Mac Sync";
                SidebarModeText.Text = "Desktop Only";
            }
            if (!_isStreaming) HeroHeadlineText.Text = "Standby";
        }

        private void RefreshAudio_Click(object? sender, RoutedEventArgs e)
        {
            RefreshAudioDevices();
            EnqueueLog($"Audio: Found {_audioDevices.Count} active monitor source(s).");
        }

        private void AudioSource_Changed(object? sender, SelectionChangedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (AudioSourceCombo.SelectedItem is AudioDeviceInfo info) { _settings.AudioDeviceId = info.Id; SaveSettings(); }
        }

        private void PhoneIpEntry_TextChanged(object? sender, TextChangedEventArgs e)
        {
            if (_suppressUiEvents) return;
            _settings.PhoneIp = (PhoneIpEntry.Text ?? "").Trim();
        }

        private void TypingSuppression_Toggle(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            _typingSuppressionEnabled = TypingSuppression.IsChecked == true;
            _settings.TypingSuppression = _typingSuppressionEnabled;
            SaveSettings();
        }

        private void UpdateSensitivityReadout(double value)
        {
            SensText.Text = $"{value:0.00}x";
            SensQualText.Text = value < 0.75 ? "Subtle" : (value < 1.65 ? "Balanced" : "High");
        }

        private void SensSlider_ValueChanged(object? sender, RangeBaseValueChangedEventArgs e)
        {
            if (SensText == null) return;
            UpdateSensitivityReadout(SensSlider.Value);
            _audioEngine.Sensitivity = (float)SensSlider.Value;
            if (!_suppressUiEvents) _settings.Sensitivity = SensSlider.Value;
        }

        private void DecaySlider_ValueChanged(object? sender, RangeBaseValueChangedEventArgs e)
        {
            if (DecayText == null) return;
            DecayText.Text = $"{(int)Math.Round(DecaySlider.Value * 100)}%";
            _audioEngine.DecayRate = (float)DecaySlider.Value;
            if (!_suppressUiEvents) _settings.Decay = DecaySlider.Value;
        }

        private void SpeedSlider_ValueChanged(object? sender, RangeBaseValueChangedEventArgs e)
        {
            if (SpeedText == null) return;
            SpeedText.Text = $"{SpeedSlider.Value:0.00}x";
            if (!_suppressUiEvents) SaveCurrentHeaderConfigFromUi();
        }

        private void FanConfig_Changed(object? sender, RoutedEventArgs e)
        {
            if (!_suppressUiEvents) SaveCurrentHeaderConfigFromUi();
        }

        private void FanModeTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true || rb.Tag is not string mode) return;
            _selectedModeDisplay = mode;
            SaveCurrentHeaderConfigFromUi();
        }

        private void FanColorTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true || rb.Tag is not string theme) return;
            _selectedThemeDisplay = theme;
            Color swatch = string.Equals(theme, "Custom Spectrum Color...", StringComparison.OrdinalIgnoreCase)
                ? _customColor
                : FanPresetMaps.GetPresetColor(theme, _customColor);
            UpdateColorSwatch(swatch);
            SaveCurrentHeaderConfigFromUi();
        }

        private void RingLedTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true || rb.Tag is not string ring) return;
            _selectedRingLedDisplay = ring;
            int leds = FanPresetMaps.ResolveLedCount(ring);
            if (leds != _currentPreviewLedCount) RebuildFanCanvas(leds);
            SaveCurrentHeaderConfigFromUi();
        }

        private void FanCountTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true || rb.Tag is not string count) return;
            _selectedFanCountDisplay = count;
            SaveCurrentHeaderConfigFromUi();
        }

        private async void ColorPicker_Click(object? sender, RoutedEventArgs e)
        {
            var dlg = new ColorPickerDialog(_customColor);
            Color? chosen = await dlg.ShowDialog<Color?>(this);
            if (chosen.HasValue)
            {
                _customColor = chosen.Value;
                _customHex = PersistedHeaderConfig.ToHex(_customColor);
                CustomColorDot.Fill = new SolidColorBrush(_customColor);
                UpdateColorSwatch(_customColor);

                _selectedThemeDisplay = "Custom Spectrum Color...";
                _suppressUiEvents = true;
                CustomColorTile.IsChecked = true;
                _suppressUiEvents = false;
                SaveCurrentHeaderConfigFromUi();
            }
        }

        private void UpdateColorSwatch(Color color)
        {
            string hex = PersistedHeaderConfig.ToHex(color);
            ColorSwatchBtn.Background = new SolidColorBrush(color);
            ColorSwatchBtn.Content = hex;
            double lum = (0.299 * color.R + 0.587 * color.G + 0.114 * color.B) / 255.0;
            ColorSwatchBtn.Foreground = lum > 0.55 ? Brushes.Black : Brushes.White;
        }

        private void ThemeTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true || rb.Tag is not string themeName) return;
            _settings.ThemeName = themeName;
            ActiveThemeBadge.Text = themeName;
            ApplyAppAppearance(themeName, _settings.FontName, rebuildVisuals: true, animateTheme: true);
            SaveSettings();
        }

        private void FontTile_Checked(object? sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || sender is not RadioButton rb || rb.IsChecked != true || rb.Tag is not string fontName) return;
            _settings.FontName = fontName;
            ApplyAppAppearance(_settings.ThemeName, fontName, rebuildVisuals: false);
            SaveSettings();
        }

        private async void CopyIp_Click(object? sender, RoutedEventArgs e)
        {
            var clip = TopLevel.GetTopLevel(this)?.Clipboard;
            if (clip != null) await clip.SetTextAsync(_networkEngine.LocalIP);
            CopyIpBtn.Content = "Copied!";
            await Task.Delay(1200);
            CopyIpBtn.Content = "Copy IP";
        }

        private async void CopyLogs_Click(object? sender, RoutedEventArgs e)
        {
            var clip = TopLevel.GetTopLevel(this)?.Clipboard;
            if (clip != null) await clip.SetTextAsync(LogBox.Text ?? string.Empty);
            CopyLogsBtn.Content = "Copied!";
            await Task.Delay(1200);
            CopyLogsBtn.Content = "Copy";
        }

        private void ClearLogs_Click(object? sender, RoutedEventArgs e) => LogBox.Text = string.Empty;

        private void SpectrumCanvas_SizeChanged(object? sender, SizeChangedEventArgs e)
        {
            if (e.NewSize.Width > 60) RebuildSpectrumCanvas(e.NewSize.Width);
        }

        private void ShowToast(string message)
        {
            ToastText.Text = message;
            ToastBanner.IsVisible = true;
            _toastHideUtc = DateTime.UtcNow.AddSeconds(4.0);
        }

        private static readonly string DiagLogPath = System.IO.Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "Glyphix",
            "desktop-companion.log");
        private static readonly object DiagLogLock = new();
        private static bool _diagLogReset;

        private void EnqueueLog(string msg)
        {
            string line = $"[{DateTime.Now:HH:mm:ss}] {msg}\n";
            _logQueue.Enqueue(line);
            try
            {
                lock (DiagLogLock)
                {
                    string? dir = System.IO.Path.GetDirectoryName(DiagLogPath);
                    if (!string.IsNullOrEmpty(dir)) System.IO.Directory.CreateDirectory(dir);
                    if (!_diagLogReset)
                    {
                        _diagLogReset = true;
                        System.IO.File.WriteAllText(DiagLogPath, line);
                    }
                    else
                    {
                        System.IO.File.AppendAllText(DiagLogPath, line);
                    }
                }
            }
            catch { }
        }

        private void SaveSettings()
        {
            if (Program.SmokeTest) return;
            _settings.Direction = SyncModeToKey(_syncMode);
            _settings.PhoneIp = (PhoneIpEntry.Text ?? "").Trim();
            _settings.TypingSuppression = _typingSuppressionEnabled;
            _settings.Sensitivity = SensSlider.Value;
            _settings.Decay = DecaySlider.Value;
            _settings.SelectedHeader = _selectedHeaderKey;
            _settings.RgbBrightness = RgbBrightnessSlider.Value;
            _settings.DisabledOpenRgbDevices = _disabledOpenRgbDevices.ToList();
            _settings.HeaderConfigs = _headerConfigs.ToDictionary(kv => kv.Key, kv => kv.Value.Clone());
            _settings.Save();
        }

        private void Window_Closing(object? sender, WindowClosingEventArgs e)
        {
            StopLedFx();
            StopMesh();
            _projectMWindow?.Close();
            _renderTimer.Stop();
            _discoveryCts?.Cancel();
            SaveSettings();
            _isStreaming = false;
            _audioEngine.Dispose();
            _networkEngine.Dispose();
            _rgbManager.Dispose();
            _mouseTracker.Dispose();
        }
    }
}
