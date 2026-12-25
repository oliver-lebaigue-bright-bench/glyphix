using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using Brushes = System.Windows.Media.Brushes;
using CheckBox = System.Windows.Controls.CheckBox;
using Color = System.Windows.Media.Color;
using Panel = System.Windows.Controls.Panel;
using RadioButton = System.Windows.Controls.RadioButton;
using Rectangle = System.Windows.Shapes.Rectangle;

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
        private readonly KeyboardHookWatcher _keyboardHook;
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
        private SolidColorBrush _offDotBrush = new(Color.FromRgb(22, 24, 30));
        private SolidColorBrush _peakDotBrush = FreezeBrush(Colors.White);
        private readonly SolidColorBrush _statusDotBrush;
        private readonly SolidColorBrush _startBtnBgBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _startBtnFgBrush = new(Colors.Black);
        private readonly SolidColorBrush _statusPillFgBrush = new(Color.FromRgb(0x94, 0xA3, 0xB8));
        private readonly SolidColorBrush _statusPillBorderBrush = new(Color.FromArgb(0x66, 0x28, 0x2C, 0x34));

        // Live Mouse Preview Brushes (Zero-Allocation 60 FPS updates)
        private readonly SolidColorBrush _mouseWheelBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseLogoBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseLogoGlowBrush = new(Color.FromArgb(0x38, 0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseStripBrush = new(Color.FromRgb(0xD5, 0xFC, 0x2D));
        private readonly SolidColorBrush _mouseStripGlowBrush = new(Color.FromArgb(0x40, 0xD5, 0xFC, 0x2D));

        private List<Rectangle[]> _spectrumRects = new();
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
        private volatile SyncMode _syncMode = SyncMode.PhoneToPc;
        private volatile bool _openRgbWanted;
        private volatile bool _typingSuppressionEnabled = true;
        private volatile bool _fanVizEnabled = true;
        private volatile bool _rgbSuppressedBlackoutSent;
        private long _lastKeyTicksUtc;
        private long _packetsReceivedCount;
        private long _lastPacketReportTicksUtc;
        private DateTime _lastIdleMouseSyncUtc = DateTime.MinValue;
        private string? _connectedPhoneIp;

        private HeaderConfig _activeDefaultHeaderConfig = new();
        private string _selectedHeaderKey = SyncAllHeader;

        private CancellationTokenSource? _discoveryCts;
        private bool _isDiscovering;

        private double _animPhase;
        private double _idleFanAngle;
        private double _md3ShapeAngle;
        private float _smoothedMd3Pulse = 1.0f;
        private float _smoothedGlassAmp = 1.0f;
        private DateTime _lastFrameTimeUtc = DateTime.UtcNow;

        private static readonly string[] RadarDots = { ".  ", ".. ", "...", " ..", "  ." };

        public MainWindow()
        {
            _settings = AppSettings.Load();
            ApplyAppAppearance(_settings.ThemeName, _settings.FontName, rebuildVisuals: false);

            InitializeComponent();

            _statusDotBrush = new SolidColorBrush(Color.FromRgb(100, 116, 139));
            StatusDot.Fill = _statusDotBrush;
            StartBtn.Background = _startBtnBgBrush;
            StartBtn.Foreground = _startBtnFgBrush;
            StatusPill.Foreground = _statusPillFgBrush;
            StatusPillBorder.BorderBrush = _statusPillBorderBrush;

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

            RebuildSpectrumBrushes();
            UpdateGlassOrbsVisibility();

            _keyboardHook = new KeyboardHookWatcher(() => Interlocked.Exchange(ref _lastKeyTicksUtc, DateTime.UtcNow.Ticks));

            _audioEngine.OnLog = EnqueueLog;
            _audioEngine.OnAudioAnalyzed = OnAudioFrameAnalyzed;

            _networkEngine.OnLog = EnqueueLog;
            _networkEngine.OnAudioDataReceived = OnUdpAudioReceived;

            _rgbManager.OnLog = EnqueueLog;
            _rgbManager.OnHeadersDetected = headers => Dispatcher.BeginInvoke(() => ApplyDetectedHeaders(headers));
            _rgbManager.OnDevicesChanged = devices => Dispatcher.BeginInvoke(() => RenderOpenRgbDevices(devices));

            InitializeUI();

            PcIpText.Text = $"{_networkEngine.LocalIP} : {NetworkEngine.UdpPort}";

            if (_settings.OpenRgbEnabled)
            {
                Task.Run(() => ConnectOpenRgbBackground(autoLaunch: false));
            }

            CompositionTarget.Rendering += OnRendering;
            PreviewKeyDown += MainWindow_PreviewKeyDown;
        }

        private void MainWindow_PreviewKeyDown(object sender, System.Windows.Input.KeyEventArgs e)
        {
            if (System.Windows.Input.Keyboard.Modifiers == System.Windows.Input.ModifierKeys.Control)
            {
                if (e.Key == System.Windows.Input.Key.D1) { NavSyncTab.IsChecked = true; e.Handled = true; }
                else if (e.Key == System.Windows.Input.Key.D2) { NavOpenRgbTab.IsChecked = true; e.Handled = true; }
                else if (e.Key == System.Windows.Input.Key.D3) { NavFansTab.IsChecked = true; e.Handled = true; }
                else if (e.Key == System.Windows.Input.Key.D4) { NavSettingsTab.IsChecked = true; e.Handled = true; }
            }
        }

        // =====================================================================
        // MONITOR-AWARE WINDOW SIZING & FRAMELESS MAXIMIZE FIX (WM_GETMINMAXINFO)
        // =====================================================================
        private void Window_Loaded(object sender, RoutedEventArgs e)
        {
            var workArea = SystemParameters.WorkArea;
            double maxW = Math.Max(MinWidth, workArea.Width - 40);
            double maxH = Math.Max(MinHeight, workArea.Height - 40);

            if (Width > maxW) Width = maxW;
            if (Height > maxH) Height = maxH;

            Left = workArea.Left + Math.Max(0, (workArea.Width - Width) / 2.0);
            Top = workArea.Top + Math.Max(0, (workArea.Height - Height) / 2.0);

            var handle = new WindowInteropHelper(this).Handle;
            HwndSource.FromHwnd(handle)?.AddHook(WindowProc);
        }

        private IntPtr WindowProc(IntPtr hwnd, int msg, IntPtr wParam, IntPtr lParam, ref bool handled)
        {
            const int WM_GETMINMAXINFO = 0x0024;
            if (msg == WM_GETMINMAXINFO)
            {
                WmGetMinMaxInfo(hwnd, lParam);
                handled = true;
            }
            return IntPtr.Zero;
        }

        private static void WmGetMinMaxInfo(IntPtr hwnd, IntPtr lParam)
        {
            var mmi = Marshal.PtrToStructure<MINMAXINFO>(lParam);
            const uint MONITOR_DEFAULTTONEAREST = 0x00000002;
            IntPtr monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST);

            if (monitor != IntPtr.Zero)
            {
                var monitorInfo = new MONITORINFO { cbSize = Marshal.SizeOf<MONITORINFO>() };
                if (GetMonitorInfo(monitor, ref monitorInfo))
                {
                    RECT rcWorkArea = monitorInfo.rcWork;
                    RECT rcMonitorArea = monitorInfo.rcMonitor;
                    mmi.ptMaxPosition.x = Math.Abs(rcWorkArea.left - rcMonitorArea.left);
                    mmi.ptMaxPosition.y = Math.Abs(rcWorkArea.top - rcMonitorArea.top);
                    mmi.ptMaxSize.x = Math.Abs(rcWorkArea.right - rcWorkArea.left);
                    mmi.ptMaxSize.y = Math.Abs(rcWorkArea.bottom - rcWorkArea.top);
                }
            }

            Marshal.StructureToPtr(mmi, lParam, true);
        }

        [DllImport("user32.dll")]
        private static extern IntPtr MonitorFromWindow(IntPtr hwnd, uint dwFlags);

        [DllImport("user32.dll", CharSet = CharSet.Auto)]
        private static extern bool GetMonitorInfo(IntPtr hMonitor, ref MONITORINFO lpmi);

        [StructLayout(LayoutKind.Sequential)]
        private struct POINT { public int x; public int y; }

        [StructLayout(LayoutKind.Sequential)]
        private struct MINMAXINFO
        {
            public POINT ptReserved;
            public POINT ptMaxSize;
            public POINT ptMaxPosition;
            public POINT ptMinTrackSize;
            public POINT ptMaxTrackSize;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct RECT { public int left, top, right, bottom; }

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Auto)]
        private struct MONITORINFO
        {
            public int cbSize;
            public RECT rcMonitor;
            public RECT rcWork;
            public uint dwFlags;
        }

        private static SolidColorBrush FreezeBrush(Color color)
        {
            var b = new SolidColorBrush(color);
            b.Freeze();
            return b;
        }

        // =====================================================================
        // THEME & FONT SYSTEM (With Smooth 460ms Animated Transitions)
        // =====================================================================
        private void ApplyAppAppearance(string? themeName, string? fontName, bool rebuildVisuals = true, bool animateTheme = false)
        {
            var appRes = System.Windows.Application.Current.Resources;
            ThemeManager.ApplyTheme(appRes, themeName, animate: animateTheme);
            ThemeManager.ApplyFont(appRes, fontName);

            if (rebuildVisuals)
            {
                RebuildSpectrumBrushes(animate: animateTheme);
                UpdateGlassOrbsVisibility(animate: animateTheme);
                UpdateActionButtonsVisualState(animate: animateTheme);
                UpdateStatusPillVisualState(animate: animateTheme);
                if (animateTheme)
                {
                    AnimateThemeFlourish();
                }
            }
        }

        private static void AnimateBrushColor(SolidColorBrush brush, Color target, bool animate, int durationMs = 460)
        {
            if (animate)
            {
                brush.BeginAnimation(SolidColorBrush.ColorProperty, new ColorAnimation
                {
                    To = target,
                    Duration = TimeSpan.FromMilliseconds(durationMs),
                    EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
                });
            }
            else
            {
                brush.BeginAnimation(SolidColorBrush.ColorProperty, null);
                brush.Color = target;
            }
        }

        private void AnimateThemeFlourish()
        {
            // Subtle tactile pop on the active theme badge + brief momentum nudge on MD3 shapes
            if (ActiveThemeBadge?.Parent is Border badgeBorder)
            {
                var scale = new ScaleTransform(1, 1);
                badgeBorder.RenderTransformOrigin = new System.Windows.Point(0.5, 0.5);
                badgeBorder.RenderTransform = scale;

                var popX = new DoubleAnimationUsingKeyFrames();
                popX.KeyFrames.Add(new EasingDoubleKeyFrame(1.14, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(110))));
                popX.KeyFrames.Add(new EasingDoubleKeyFrame(1.0, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(320)), new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.45 }));

                var popY = new DoubleAnimationUsingKeyFrames();
                popY.KeyFrames.Add(new EasingDoubleKeyFrame(1.14, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(110))));
                popY.KeyFrames.Add(new EasingDoubleKeyFrame(1.0, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(320)), new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.45 }));

                scale.BeginAnimation(ScaleTransform.ScaleXProperty, popX);
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, popY);
            }

            _md3ShapeAngle = (_md3ShapeAngle + 45.0) % 360.0;
        }

        private void RebuildSpectrumBrushes(bool animate = false)
        {
            var p = ThemeManager.CurrentPalette;
            Color primary = p.Primary;
            Color baseDark = p.IsGlass ? Color.FromRgb(26, 36, 48) : Color.FromRgb(30, 32, 38);

            if (_gradientBrushes.Length != 8)
            {
                _gradientBrushes = new SolidColorBrush[8];
                for (int i = 0; i < 8; i++)
                {
                    _gradientBrushes[i] = new SolidColorBrush(baseDark);
                }
            }

            for (int i = 0; i < 8; i++)
            {
                double t = i / 7.0;
                double mix = 0.34 + 0.66 * Math.Pow(t, 0.75);
                byte r = (byte)Math.Clamp(baseDark.R + (primary.R - baseDark.R) * mix, 0, 255);
                byte g = (byte)Math.Clamp(baseDark.G + (primary.G - baseDark.G) * mix, 0, 255);
                byte b = (byte)Math.Clamp(baseDark.B + (primary.B - baseDark.B) * mix, 0, 255);
                AnimateBrushColor(_gradientBrushes[i], Color.FromRgb(r, g, b), animate);
            }

            Color offTarget = p.IsGlass ? Color.FromArgb(0x38, 0xFF, 0xFF, 0xFF) : Color.FromRgb(20, 22, 27);
            AnimateBrushColor(_offDotBrush, offTarget, animate);
            _peakDotBrush = FreezeBrush(Colors.White);
        }

        private void InvalidateSpectrumCache()
        {
            for (int i = 0; i < _lastLitCounts.Length; i++)
            {
                _lastLitCounts[i] = -1;
                _lastPeakIndices[i] = -1;
            }
        }

        private void UpdateGlassOrbsVisibility(bool animate = false)
        {
            if (GlassOrbsCanvas == null) return;
            bool isGlass = ThemeManager.CurrentPalette.IsGlass;

            if (!animate)
            {
                GlassOrbsCanvas.BeginAnimation(UIElement.OpacityProperty, null);
                GlassOrbsCanvas.Opacity = isGlass ? 1.0 : 0.0;
                GlassOrbsCanvas.Visibility = isGlass ? Visibility.Visible : Visibility.Collapsed;
                return;
            }

            if (isGlass)
            {
                GlassOrbsCanvas.Visibility = Visibility.Visible;
                GlassOrbsCanvas.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation
                {
                    From = GlassOrbsCanvas.Opacity,
                    To = 1.0,
                    Duration = TimeSpan.FromMilliseconds(520),
                    EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
                });
            }
            else if (GlassOrbsCanvas.Visibility == Visibility.Visible)
            {
                var fadeOut = new DoubleAnimation
                {
                    From = GlassOrbsCanvas.Opacity,
                    To = 0.0,
                    Duration = TimeSpan.FromMilliseconds(360),
                    EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }
                };
                fadeOut.Completed += (_, _) =>
                {
                    if (!ThemeManager.CurrentPalette.IsGlass)
                    {
                        GlassOrbsCanvas.Visibility = Visibility.Collapsed;
                    }
                };
                GlassOrbsCanvas.BeginAnimation(UIElement.OpacityProperty, fadeOut);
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
                // Restore header configs
                _headerConfigs.Clear();
                foreach (var kv in _settings.HeaderConfigs)
                {
                    _headerConfigs[kv.Key] = kv.Value.Clone();
                }
                if (!_headerConfigs.ContainsKey(SyncAllHeader))
                {
                    _headerConfigs[SyncAllHeader] = new PersistedHeaderConfig();
                }

                HeaderCombo.ItemsSource = _detectedHeaders;
                string initialHeader = _detectedHeaders.Contains(_settings.SelectedHeader)
                    ? _settings.SelectedHeader
                    : _detectedHeaders[0];
                HeaderCombo.SelectedItem = initialHeader;
                _selectedHeaderKey = initialHeader;

                // Restore global settings
                PhoneIpEntry.Text = _settings.PhoneIp ?? string.Empty;
                OpenRgbEnable.IsChecked = _settings.OpenRgbEnabled;
                OpenRgbTabEnable.IsChecked = _settings.OpenRgbEnabled;
                _openRgbWanted = _settings.OpenRgbEnabled;
                TypingSuppression.IsChecked = _settings.TypingSuppression;
                _typingSuppressionEnabled = _settings.TypingSuppression;

                // Restore OpenRGB & Mouse settings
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

                // Restore Theme & Font selection tiles
                string activeTheme = ThemeManager.GetPalette(_settings.ThemeName).Name;
                ActiveThemeBadge.Text = activeTheme;
                SelectRadioByTag(ThemePickerGrid, activeTheme);
                SelectRadioByTag(FontPickerGrid, string.IsNullOrWhiteSpace(_settings.FontName) ? "Segoe UI" : _settings.FontName);

                // Populate audio devices
                RefreshAudioDevices(_settings.AudioDeviceId);

                // Apply header config to fan controls
                LoadHeaderConfigIntoUi(initialHeader);

                // Apply sync mode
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

            RebuildSpectrumCanvas(SpectrumCanvas.ActualWidth > 10 ? SpectrumCanvas.ActualWidth : 440);
            RebuildFanCanvas(FanPresetMaps.ResolveLedCount(_selectedRingLedDisplay));
            PushHeaderConfigsToRgbManager();
            UpdateFansTabVisibility();
            UpdateActionButtonsVisualState();
            UpdateStatusPillVisualState();
        }

        private static void SelectRadioByTag(Panel container, string tagValue)
        {
            foreach (var child in container.Children)
            {
                if (child is RadioButton rb && rb.Tag is string tag)
                {
                    if (string.Equals(tag, tagValue, StringComparison.OrdinalIgnoreCase))
                    {
                        rb.IsChecked = true;
                        return;
                    }
                }
            }
        }

        private void RefreshAudioDevices(string? preferredDeviceId = null)
        {
            string? targetId = preferredDeviceId ?? (AudioSourceCombo.SelectedItem as AudioDeviceInfo)?.Id;
            _audioDevices = AudioEngine.GetOutputDevices();
            AudioSourceCombo.ItemsSource = _audioDevices;

            if (_audioDevices.Count == 0)
            {
                AudioSourceCombo.SelectedIndex = -1;
                EnqueueLog("Audio: No active Windows output devices found.");
                return;
            }

            AudioDeviceInfo? match = null;
            if (!string.IsNullOrWhiteSpace(targetId))
            {
                match = _audioDevices.FirstOrDefault(d => d.Id == targetId);
            }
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
                    Canvas.SetBottom(r, d * 14.5 + 2);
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
                Stroke = FreezeBrush(Color.FromRgb(34, 38, 46)),
                StrokeThickness = 2,
                Fill = FreezeBrush(Color.FromRgb(10, 11, 14))
            };
            Canvas.SetLeft(outer, cx - 74);
            Canvas.SetTop(outer, cy - 74);
            FanCanvas.Children.Add(outer);

            var innerTrack = new Ellipse
            {
                Width = 116,
                Height = 116,
                Stroke = FreezeBrush(Color.FromArgb(0x28, 0xFF, 0xFF, 0xFF)),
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
                Stroke = FreezeBrush(Color.FromRgb(44, 48, 60)),
                StrokeThickness = 1.5,
                Fill = FreezeBrush(Color.FromRgb(18, 20, 26))
            };
            Canvas.SetLeft(hub, cx - 29);
            Canvas.SetTop(hub, cy - 29);
            FanCanvas.Children.Add(hub);

            _fanHubLabel = new TextBlock
            {
                Text = FormatHubLabel(_selectedHeaderKey),
                FontFamily = ThemeManager.GetNTypeFontFamily(),
                FontSize = 9.5,
                FontWeight = FontWeights.SemiBold,
                Foreground = FreezeBrush(Color.FromRgb(164, 176, 196)),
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
                var glow = new Ellipse
                {
                    Width = glowDiameter,
                    Height = glowDiameter,
                    Fill = glowBrush,
                    IsHitTestVisible = false
                };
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
                    Stroke = FreezeBrush(Color.FromRgb(16, 18, 24)),
                    StrokeThickness = 0.8
                };
                Canvas.SetLeft(dot, x - halfDot);
                Canvas.SetTop(dot, y - halfDot);
                FanCanvas.Children.Add(dot);
            }
        }

        private string FormatHubLabel(string? header)
        {
            if (string.IsNullOrWhiteSpace(header) ||
                header.Contains("Sync All", StringComparison.OrdinalIgnoreCase))
                return "FAN 1";

            if (header.StartsWith("No ", StringComparison.OrdinalIgnoreCase) ||
                header.StartsWith("OpenRGB", StringComparison.OrdinalIgnoreCase))
                return "OFFLINE";

            string firstToken = header.Split(' ', StringSplitOptions.RemoveEmptyEntries).FirstOrDefault() ?? "FAN 1";
            return firstToken.Length > 8 ? firstToken[..8].ToUpperInvariant() : firstToken.ToUpperInvariant();
        }

        // =====================================================================
        // BACKGROUND AUDIO / NETWORK / OPENRGB PIPELINE
        // =====================================================================
        private static SyncMode ParseSyncMode(string? direction)
        {
            if (string.Equals(direction, "PC_TO_PHONE", StringComparison.OrdinalIgnoreCase))
                return SyncMode.PcToPhone;
            if (string.Equals(direction, "DESKTOP_ONLY", StringComparison.OrdinalIgnoreCase))
                return SyncMode.DesktopOnly;
            return SyncMode.PhoneToPc;
        }

        private static string SyncModeToKey(SyncMode mode) => mode switch
        {
            SyncMode.PcToPhone => "PC_TO_PHONE",
            SyncMode.DesktopOnly => "DESKTOP_ONLY",
            _ => "PHONE_TO_PC"
        };

        private void OnUdpAudioReceived(byte[] buffer, int length, System.Net.IPEndPoint remote)
        {
            if (!_isStreaming || _syncMode != SyncMode.PhoneToPc) return;

            long count = Interlocked.Increment(ref _packetsReceivedCount);
            if (count == 1)
            {
                string phoneIp = remote.Address.ToString();
                _connectedPhoneIp = phoneIp;
                EnqueueLog($"Phone stream connected from {phoneIp}");
                Dispatcher.BeginInvoke(() =>
                {
                    if (_isStreaming && _syncMode == SyncMode.PhoneToPc)
                    {
                        StatusPill.Text = "CONNECTED";
                        HeroHeadlineText.Text = $"Connected · {phoneIp}";
                        HeroSubtitleText.Text = "Receiving 48kHz UDP audio stream from Nothing Phone";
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
                    Dispatcher.BeginInvoke(() =>
                    {
                        if (_isStreaming && _syncMode == SyncMode.PhoneToPc)
                        {
                            HeroSubtitleText.Text = $"Active stream · {count:N0} UDP packets received";
                        }
                    });
                }
            }

            _audioEngine.ProcessIncomingPcm16(buffer, length, AudioEngine.TargetSampleRate);
        }

        private void OnAudioFrameAnalyzed(AudioAnalysisFrame frame)
        {
            if (!_isStreaming) return;
            if (_syncMode == SyncMode.DesktopOnly)
            {
                _meshHost?.PublishSpectrum(frame.Spectrum);
                _ledFx?.PublishSpectrum(frame.Spectrum);
            }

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
                        ambient,
                        themeBaseColor,
                        frame.RawLevel,
                        frame.Energy,
                        frame.Pulse,
                        frame.Spectrum,
                        decay,
                        cfg,
                        mouseActivity);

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
                    cfg.FanRingSize,
                    frame.RawLevel,
                    frame.Energy,
                    frame.Pulse,
                    cfg.Mode,
                    cfg.Theme,
                    cfg.CustomColor,
                    cfg.Clockwise,
                    cfg.Speed,
                    0,
                    Math.Max(1, cfg.FanCount),
                    frame.Spectrum,
                    decay);
            }

            if (mousePreview == null && _activeMouseConfig.Enabled)
            {
                mousePreview = _localMouseRenderer.RenderMouseLeds(
                    3,
                    _activeMouseConfig,
                    themeBaseColor,
                    frame.RawLevel,
                    frame.Energy,
                    frame.Pulse,
                    frame.Spectrum,
                    mouseActivity);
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
        // 60 FPS UI RENDER LOOP
        // =====================================================================
        private void OnRendering(object? sender, EventArgs e)
        {
            var now = DateTime.UtcNow;
            double dt = Math.Clamp((now - _lastFrameTimeUtc).TotalSeconds, 0.001, 0.05);
            _lastFrameTimeUtc = now;
            _animPhase += dt * 4.2;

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
            float audioEnergy = 0f;
            float pulse = 0f;
            if (_isStreaming)
            {
                lock (_frameLock)
                {
                    audioEnergy = _latestAudioEnergy;
                    pulse = _latestPulse;
                }
            }

            // Smooth gentle continuous rotation (accelerates subtly with audio energy!)
            double rotSpeed = 14.0 + audioEnergy * 65.0 + pulse * 40.0;
            _md3ShapeAngle = (_md3ShapeAngle + rotSpeed * dt) % 360.0;

            if (BrandShapeRotate != null)
                BrandShapeRotate.Angle = (_md3ShapeAngle * 0.45) % 360.0;

            if (SyncPage.Visibility == Visibility.Visible && Md3PulseRotate != null && Md3PulseScale != null)
            {
                Md3PulseRotate.Angle = _md3ShapeAngle;
                float targetScale = _isStreaming
                    ? 1.0f + Math.Clamp(pulse * 0.24f + audioEnergy * 0.14f, 0f, 0.32f)
                    : 1.0f + (float)(Math.Sin(_animPhase * 1.0) * 0.045);
                _smoothedMd3Pulse += (targetScale - _smoothedMd3Pulse) * (float)Math.Clamp(dt * 14.0, 0.05, 0.45);
                Md3PulseScale.ScaleX = _smoothedMd3Pulse;
                Md3PulseScale.ScaleY = _smoothedMd3Pulse;
            }

            if (FansPage.Visibility == Visibility.Visible && FansEmptyState.Visibility == Visibility.Visible && FansEmptyScallopRotate != null)
            {
                FansEmptyScallopRotate.Angle = _md3ShapeAngle * 0.85;
            }

            if (OpenRgbPage.Visibility == Visibility.Visible && OpenRgbEmptyState.Visibility == Visibility.Visible && OpenRgbEmptyShapeRotate != null)
            {
                OpenRgbEmptyShapeRotate.Angle = _md3ShapeAngle * 0.65;
            }
        }

        private static void AnimateEntrance(UIElement element, double slideY = 14, int durationMs = 240, int delayMs = 0)
        {
            if (element == null) return;

            var tg = new TransformGroup();
            var translate = new TranslateTransform(0, slideY);
            var scale = new ScaleTransform(0.985, 0.985);
            tg.Children.Add(scale);
            tg.Children.Add(translate);

            element.RenderTransformOrigin = new System.Windows.Point(0.5, 0.5);
            element.RenderTransform = tg;
            element.Opacity = 0;

            var begin = TimeSpan.FromMilliseconds(delayMs);
            var dur = TimeSpan.FromMilliseconds(durationMs);
            var ease = new CubicEase { EasingMode = EasingMode.EaseOut };

            element.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, dur) { BeginTime = begin, EasingFunction = ease });
            translate.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(slideY, 0, dur) { BeginTime = begin, EasingFunction = ease });
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(0.985, 1.0, dur) { BeginTime = begin, EasingFunction = ease });
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, new DoubleAnimation(0.985, 1.0, dur) { BeginTime = begin, EasingFunction = ease });
        }

        private void AnimateTopBarTitle()
        {
            if (TopBarTitle == null || TopBarTitleOffset == null) return;
            var dur = TimeSpan.FromMilliseconds(200);
            var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
            TopBarTitle.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, dur) { EasingFunction = ease });
            TopBarTitleOffset.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(-10, 0, dur) { EasingFunction = ease });
        }

        private void FlushLogs()
        {
            if (_logQueue.IsEmpty) return;

            int appended = 0;
            while (appended < 20 && _logQueue.TryDequeue(out string? msg))
            {
                LogBox.AppendText(msg);
                appended++;
            }

            if (appended > 0)
            {
                if (LogBox.Text.Length > 24000)
                {
                    LogBox.Text = LogBox.Text[^16000..];
                }
                LogBox.ScrollToEnd();
            }
        }

        private void UpdateStatusAndAnimations()
        {
            var p = ThemeManager.CurrentPalette;

            if (_isStreaming)
            {
                double pulse = Math.Sin(_animPhase * 3.0) * 0.5 + 0.5;
                Color activeCol = p.Primary;
                _statusDotBrush.Color = Color.FromArgb(
                    (byte)(155 + pulse * 100),
                    activeCol.R,
                    activeCol.G,
                    activeCol.B);
            }
            else if (_isDiscovering)
            {
                double pulse = Math.Sin(_animPhase * 5.0) * 0.5 + 0.5;
                Color c = p.Primary;
                _statusDotBrush.Color = Color.FromArgb((byte)(140 + pulse * 115), c.R, c.G, c.B);
                string radar = RadarDots[(int)(_animPhase * 1.8) % RadarDots.Length];
                StatusPill.Text = $"SEARCHING {radar}";
            }
            else
            {
                _statusDotBrush.Color = p.Muted;
                double breath = 0.96 + (Math.Sin(_animPhase * 1.1) * 0.5 + 0.5) * 0.08;
                FabIdleBreathScale.ScaleX = breath;
                FabIdleBreathScale.ScaleY = breath;
            }
        }

        private void UpdateGlassOrbs(double dt)
        {
            if (GlassOrbsCanvas.Visibility != Visibility.Visible) return;
            double w = GlassOrbsCanvas.ActualWidth;
            double h = GlassOrbsCanvas.ActualHeight;
            if (w < 10 || h < 10) return;

            float targetAmp = 1.0f;
            if (_isStreaming)
            {
                lock (_frameLock)
                {
                    targetAmp = 1.0f + Math.Clamp(_latestAudioEnergy * 0.28f, 0f, 0.28f);
                }
            }
            _smoothedGlassAmp += (targetAmp - _smoothedGlassAmp) * (float)Math.Clamp(dt * 4.0, 0.02, 0.2);

            double t1 = _animPhase * 0.28;
            double t2 = _animPhase * 0.19;
            double t3 = _animPhase * 0.23;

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

        private void UpdateSpectrumUi(DateTime now, double dt)
        {
            if (SyncPage.Visibility != Visibility.Visible) return;
            int numCols = _spectrumRects.Count;
            if (numCols == 0) return;

            float sensitivity = _audioEngine.Sensitivity;
            bool audioActive;
            float[] snapshot = new float[64];

            lock (_frameLock)
            {
                audioActive = _isStreaming && (now - _lastPacketTimeUtc).TotalSeconds < 0.5;
                if (audioActive)
                {
                    Array.Copy(_latestSpectrum, snapshot, 64);
                }
            }

            for (int i = 0; i < numCols; i++)
            {
                float target;
                if (audioActive)
                {
                    double srcPos = numCols > 1 ? (i * 63.0 / (numCols - 1)) : 0;
                    int idx0 = (int)srcPos;
                    int idx1 = Math.Min(63, idx0 + 1);
                    float frac = (float)(srcPos - idx0);
                    float raw = snapshot[idx0] * (1f - frac) + snapshot[idx1] * frac;
                    target = Math.Clamp(raw * 15f * sensitivity, 0f, 1f);

                    if (target > _displaySpectrum[i])
                        _displaySpectrum[i] = _displaySpectrum[i] * 0.35f + target * 0.65f;
                    else
                        _displaySpectrum[i] = Math.Max(0f, _displaySpectrum[i] * 0.82f);

                    float val = _displaySpectrum[i];
                    if (val >= _peaks[i])
                    {
                        _peaks[i] = val;
                        _peakHolds[i] = now.AddSeconds(0.30);
                    }
                    else if (now > _peakHolds[i])
                    {
                        _peaks[i] = Math.Max(0f, _peaks[i] - (float)(1.6 * dt));
                    }
                }
                else
                {
                    float wave = (float)((Math.Sin(_animPhase * 1.15 + i * 0.24) * 0.5 + 0.5) * 0.34 + 0.12);
                    _displaySpectrum[i] = _displaySpectrum[i] * 0.85f + wave * 0.15f;
                    _peaks[i] = Math.Max(0f, _peaks[i] * 0.90f);
                }

                int dots = Math.Clamp((int)(_displaySpectrum[i] * 8.0f), 0, 8);
                int peakIdx = Math.Clamp((int)(_peaks[i] * 7.99f), 0, 7);

                if (dots == _lastLitCounts[i] && peakIdx == _lastPeakIndices[i])
                    continue;

                _lastLitCounts[i] = dots;
                _lastPeakIndices[i] = peakIdx;

                var col = _spectrumRects[i];
                for (int d = 0; d < 8; d++)
                {
                    if (d < dots)
                        col[d].Fill = _gradientBrushes[d];
                    else if (d == peakIdx && peakIdx > 0 && peakIdx >= dots)
                        col[d].Fill = _peakDotBrush;
                    else
                        col[d].Fill = _offDotBrush;
                }
            }
        }

        private void UpdateFanPreviewUi(DateTime now, double dt)
        {
            if (FansPage.Visibility != Visibility.Visible || !_hasDetectedFanDevices) return;
            int numDots = _fanDotBrushes.Length;
            if (numDots == 0) return;

            if (!_fanVizEnabled)
            {
                Color off = Color.FromRgb(28, 30, 38);
                Color noGlow = Color.FromArgb(0, 0, 0, 0);
                for (int i = 0; i < numDots; i++)
                {
                    _fanDotBrushes[i].Color = off;
                    _fanGlowBrushes[i].Color = noGlow;
                }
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
                    Color c = activeColors[Math.Clamp(srcIdx, 0, srcCount - 1)];
                    SetFanDotColor(i, c);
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
                        ? Color.FromRgb(
                            (byte)(baseCol.R * brightness),
                            (byte)(baseCol.G * brightness),
                            (byte)(baseCol.B * brightness))
                        : Color.FromRgb(28, 30, 38);
                    SetFanDotColor(i, c, brightness);
                }
            }
        }

        private void UpdateMousePreviewAndIdleSync(DateTime now)
        {
            bool previewVisible = OpenRgbPage.Visibility == Visibility.Visible;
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
                previewCols = _localMouseRenderer.RenderMouseLeds(
                    3,
                    _activeMouseConfig,
                    themeCol,
                    0f,
                    0f,
                    ambientIdlePulse,
                    null,
                    activity);

                // Drive connected OpenRGB mice on cursor/click even while audio is on standby
                if (shouldSyncIdleHardware && (now - _lastIdleMouseSyncUtc).TotalMilliseconds >= 33)
                {
                    _lastIdleMouseSyncUtc = now;
                    HeaderConfig cfg = _activeDefaultHeaderConfig;
                    Task.Run(() => _rgbManager.Sync(
                        Color.FromRgb(0, 0, 0),
                        themeCol,
                        0f,
                        0f,
                        0f,
                        null,
                        _audioEngine.DecayRate,
                        cfg,
                        activity));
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

                if (activity.ClickFlash > 0.25f)
                    MouseActivityReadout.Text = "CLICK PULSE";
                else if (activity.Velocity > 0.15f)
                    MouseActivityReadout.Text = $"MOVE {(int)(activity.Velocity * 100)}%";
                else
                    MouseActivityReadout.Text = audioActive ? "AUDIO SYNC" : "LIVE MOUSE";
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
        private void Start_Click(object sender, RoutedEventArgs e)
        {
            if (_isStreaming) { StopStreaming(); return; }
            string description = _syncMode == SyncMode.PhoneToPc
                ? "Listen for raw PCM audio from a phone on this trusted private network? The first valid source is retained until you stop; it is not authenticated or encrypted."
                : _syncMode == SyncMode.PcToPhone
                    ? "Send captured playback audio to the entered private LAN address? This stream is not encrypted. Only use content you have permission to share, with a trusted device."
                    : "Start local visual analysis of the selected playback device?";
            var consent = System.Windows.MessageBox.Show(
                description + "\n\nLighting effects may flash and be unsuitable for photosensitive people. Stop immediately if uncomfortable. Continue?",
                "Start audio visualization", MessageBoxButton.YesNo, MessageBoxImage.Warning, MessageBoxResult.No);
            if (consent == MessageBoxResult.Yes) StartStreaming();
        }

        private void StartStreaming()
        {
            Interlocked.Exchange(ref _packetsReceivedCount, 0);
            Interlocked.Exchange(ref _lastPacketReportTicksUtc, DateTime.UtcNow.Ticks);
            _connectedPhoneIp = null;
            _rgbSuppressedBlackoutSent = false;

            if (_syncMode == SyncMode.PhoneToPc)
            {
                _audioEngine.OnPcmChunkReady = null;
                _audioEngine.ResetDsp(AudioEngine.TargetSampleRate);

                if (!_networkEngine.StartListener())
                {
                    System.Windows.MessageBox.Show(
                        $"Could not bind private LAN UDP port {NetworkEngine.UdpPort}. Check your network connection and that another Glyphix companion is not listening.",
                        "Listener Error",
                        MessageBoxButton.OK,
                        MessageBoxImage.Error);
                    return;
                }

                _isStreaming = true;
                _networkEngine.StartDiscoveryResponder();
                StatusPill.Text = $"LISTENING :{NetworkEngine.UdpPort}";
                HeroHeadlineText.Text = $"Listening on :{NetworkEngine.UdpPort}";
                HeroSubtitleText.Text = $"Waiting for Nothing Phone audio at {_networkEngine.LocalIP}";
                SpectrumModeBadge.Text = "WAITING...";
            }
            else if (_syncMode == SyncMode.PcToPhone)
            {
                if (!NetworkEngine.TryParseEndpoint(PhoneIpEntry.Text, out string host, out int port))
                {
                    System.Windows.MessageBox.Show(
                        "Enter a numeric private IPv4 address and valid optional port (or click Discover) first.",
                        "Missing Phone IP",
                        MessageBoxButton.OK,
                        MessageBoxImage.Warning);
                    return;
                }

                var selectedDev = AudioSourceCombo.SelectedItem as AudioDeviceInfo;
                var mmDevice = AudioEngine.FindDeviceById(selectedDev?.Id);
                if (mmDevice == null)
                {
                    System.Windows.MessageBox.Show(
                        "No active Windows playback audio device was found.",
                        "Audio Device Error",
                        MessageBoxButton.OK,
                        MessageBoxImage.Error);
                    return;
                }

                if (!_networkEngine.StartSender(host, port))
                {
                    mmDevice.Dispose();
                    System.Windows.MessageBox.Show(
                        $"Could not initialize UDP target '{host}:{port}'.",
                        "Network Error",
                        MessageBoxButton.OK,
                        MessageBoxImage.Error);
                    return;
                }

                try
                {
                    _audioEngine.OnPcmChunkReady = chunk => _networkEngine.SendAudioChunk(chunk);
                    _audioEngine.StartLoopback(mmDevice);
                }
                catch (Exception ex)
                {
                    _networkEngine.StopSender();
                    _audioEngine.OnPcmChunkReady = null;
                    EnqueueLog($"Audio capture failed: {ex.Message}");
                    System.Windows.MessageBox.Show(
                        $"Failed to start WASAPI loopback capture:\n{ex.Message}",
                        "Audio Capture Error",
                        MessageBoxButton.OK,
                        MessageBoxImage.Error);
                    return;
                }

                _isStreaming = true;
                StatusPill.Text = "STREAMING";
                HeroHeadlineText.Text = $"Streaming · {host}";
                HeroSubtitleText.Text = $"Capturing {selectedDev?.FriendlyName ?? "Windows Audio"} → UDP :{port}";
                SpectrumModeBadge.Text = "LIVE 60 FPS";
            }
            else
            {
                var selectedDev = AudioSourceCombo.SelectedItem as AudioDeviceInfo;
                var mmDevice = AudioEngine.FindDeviceById(selectedDev?.Id);
                if (mmDevice == null)
                {
                    System.Windows.MessageBox.Show(
                        "No active Windows playback audio device was found.",
                        "Audio Device Error",
                        MessageBoxButton.OK,
                        MessageBoxImage.Error);
                    return;
                }

                try
                {
                    _audioEngine.OnPcmChunkReady = null;
                    _audioEngine.StartLoopback(mmDevice);
                }
                catch (Exception ex)
                {
                    EnqueueLog($"Audio capture failed: {ex.Message}");
                    System.Windows.MessageBox.Show(
                        $"Failed to start WASAPI loopback capture:\n{ex.Message}",
                        "Audio Capture Error",
                        MessageBoxButton.OK,
                        MessageBoxImage.Error);
                    return;
                }

                _isStreaming = true;
                StatusPill.Text = "DESKTOP SYNC";
                HeroHeadlineText.Text = "Desktop Sync Active";
                HeroSubtitleText.Text = $"Capturing {selectedDev?.FriendlyName ?? "Windows Audio"} → Local OpenRGB & Spectrum";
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

            if (_typingSuppressionEnabled)
            {
                _keyboardHook.Start();
            }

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
            var info = new TextBlock { Text = "Start Desktop Only capture first. Live Mesh shares eight visual levels, never audio. Pair only devices you trust.", TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0,0,0,12) };
            var address = new System.Windows.Controls.TextBox { Text = Glyphix.LiveMesh.MeshWire.IsLocal(_networkEngine.LocalIP) ? _networkEngine.LocalIP : "127.0.0.1" };
            var code = new System.Windows.Controls.TextBox { IsReadOnly = true, Text = "", Margin = new Thickness(0,8,0,8) };
            var status = new TextBlock { Text = "Not sharing", TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0,8,0,8) };
            var pair = new System.Windows.Controls.Button { Content = "Create private invitation", Margin = new Thickness(0,8,0,0) };
            var copy = new System.Windows.Controls.Button { Content = "Copy pairing code", IsEnabled = false };
            var stop = new System.Windows.Controls.Button { Content = "Stop sharing", Margin = new Thickness(0,8,0,0) };
            panel.Children.Add(info);
            panel.Children.Add(new TextBlock { Text = "Private LAN IPv4 address" });
            panel.Children.Add(address); panel.Children.Add(pair); panel.Children.Add(code); panel.Children.Add(copy); panel.Children.Add(status); panel.Children.Add(stop);
            dialog.Content = panel;
            _meshWindow = dialog;
            var timer = new System.Windows.Threading.DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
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
            copy.Click += async (_, _) => { try { System.Windows.Clipboard.SetText(code.Text ?? ""); } catch (Exception) { status.Text = "Clipboard unavailable; select and copy the code manually."; } await Task.CompletedTask; };
            stop.Click += (_, _) => dialog.Close();
            dialog.Closed += (_, _) =>
            {
                timer.Stop(); _meshWindow = null; code.Text = "";
                Interlocked.Exchange(ref _meshHost, null)?.Dispose();
            };
            timer.Start(); dialog.Owner = this; dialog.Show();
        }

        private void StopStreaming()
        {
            StopLedFx();
            StopMesh();
            _projectMWindow?.Close();
            _isStreaming = false;
            _connectedPhoneIp = null;
            _audioEngine.OnPcmChunkReady = null;
            _audioEngine.Stop();
            _networkEngine.StopListener();
            _networkEngine.StopDiscoveryResponder();
            _networkEngine.StopSender();
            _keyboardHook.Stop();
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
                AnimateBrushColor(_startBtnBgBrush, p.Error, animate, 320);
                AnimateBrushColor(_startBtnFgBrush, p.OnError, animate, 320);
                FabWaveformIcon.Visibility = Visibility.Collapsed;
                FabStopIcon.Visibility = Visibility.Visible;
                StartBtnLabel.Text = _syncMode switch
                {
                    SyncMode.PhoneToPc => "STOP LISTENER",
                    SyncMode.PcToPhone => "STOP STREAMING",
                    _ => "STOP SYNC"
                };
            }
            else
            {
                AnimateBrushColor(_startBtnBgBrush, p.Primary, animate, 420);
                AnimateBrushColor(_startBtnFgBrush, p.OnPrimary, animate, 420);
                FabWaveformIcon.Visibility = Visibility.Visible;
                FabStopIcon.Visibility = Visibility.Collapsed;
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

            if (_isStreaming || _isDiscovering)
            {
                AnimateBrushColor(_statusPillFgBrush, p.Primary, animate, 380);
            }
            else
            {
                AnimateBrushColor(_statusPillFgBrush, p.OnSurfaceVariant, animate, 380);
            }
        }

        // =====================================================================
        // DISCOVERY
        // =====================================================================
        private async void Discover_Click(object sender, RoutedEventArgs e)
        {
            if (_isDiscovering)
            {
                _discoveryCts?.Cancel();
                return;
            }

            _isDiscovering = true;
            _discoveryCts = new CancellationTokenSource();
            DiscoverBtn.Content = "Cancel";
            StatusPill.Text = "SEARCHING...";
            UpdateStatusPillVisualState();

            string? foundIp = null;
            try
            {
                foundIp = await _networkEngine.DiscoverPhoneAsync(_discoveryCts.Token);
            }
            catch (OperationCanceledException)
            {
                EnqueueLog("Discovery cancelled.");
            }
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
                HeroSubtitleText.Text = $"Discovered Nothing Phone at {foundIp}";
                EnqueueLog($"Discovery: Found Nothing Phone at {foundIp}");
                SaveSettings();
            }
            else if (!_isStreaming)
            {
                StatusPill.Text = "STANDBY";
                EnqueueLog("Discovery: No Nothing Phone detected on local subnet.");
            }

            UpdateStatusPillVisualState();
        }

        // =====================================================================
        // OPENRGB, MICE & PER-HEADER CONFIG WIRING
        // =====================================================================
        private void OpenRgb_Toggle(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            SetOpenRgbEnabled(OpenRgbEnable.IsChecked == true);
        }

        private void OpenRgbTab_Toggle(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            SetOpenRgbEnabled(OpenRgbTabEnable.IsChecked == true);
        }

        private void SetOpenRgbEnabled(bool enabled)
        {
            _suppressUiEvents = true;
            try
            {
                OpenRgbEnable.IsChecked = enabled;
                OpenRgbTabEnable.IsChecked = enabled;
            }
            finally
            {
                _suppressUiEvents = false;
            }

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
                    Dispatcher.BeginInvoke(() =>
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

        private void ScanRgb_Click(object sender, RoutedEventArgs e)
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
                Dispatcher.BeginInvoke(() =>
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
                OpenRgbEmptyState.Visibility = Visibility.Visible;
                OpenRgbDeviceListPanel.Visibility = Visibility.Collapsed;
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

            OpenRgbEmptyState.Visibility = Visibility.Collapsed;
            OpenRgbDeviceListPanel.Visibility = Visibility.Visible;
            OpenRgbTestBtn.IsEnabled = true;
            OpenRgbBlackoutBtn.IsEnabled = true;

            int count = _openRgbDevices.Count;
            for (int i = 0; i < count; i++)
            {
                var dev = _openRgbDevices[i];
                CornerRadius cr = count == 1
                    ? new CornerRadius(20)
                    : (i == 0
                        ? new CornerRadius(20, 20, 6, 6)
                        : (i == count - 1 ? new CornerRadius(6, 6, 20, 20) : new CornerRadius(6)));

                var rowBorder = new Border
                {
                    CornerRadius = cr,
                    Padding = new Thickness(16, 12, 16, 12),
                    Margin = new Thickness(0, 0, 0, i < count - 1 ? 3 : 0),
                    BorderThickness = new Thickness(0)
                };
                rowBorder.SetResourceReference(Border.BackgroundProperty, "SurfaceContainerBrush");

                var dock = new DockPanel();

                var toggle = new CheckBox
                {
                    IsChecked = !_disabledOpenRgbDevices.Contains(dev.Key),
                    Style = (Style)FindResource("MockupPillToggleStyle"),
                    VerticalAlignment = VerticalAlignment.Center
                };
                string deviceKey = dev.Key;
                string deviceName = dev.Name;
                toggle.Checked += (_, _) =>
                {
                    _disabledOpenRgbDevices.Remove(deviceKey);
                    _rgbManager.SetDeviceEnabled(deviceKey, true);
                    SaveSettings();
                    EnqueueLog($"OpenRGB: Enabled '{deviceName}'.");
                };
                toggle.Unchecked += (_, _) =>
                {
                    _disabledOpenRgbDevices.Add(deviceKey);
                    _rgbManager.SetDeviceEnabled(deviceKey, false);
                    SaveSettings();
                    EnqueueLog($"OpenRGB: Disabled '{deviceName}'.");
                };
                DockPanel.SetDock(toggle, Dock.Right);
                dock.Children.Add(toggle);

                var infoStack = new StackPanel
                {
                    VerticalAlignment = VerticalAlignment.Center,
                    Margin = new Thickness(0, 0, 12, 0)
                };

                var titleRow = new StackPanel { Orientation = System.Windows.Controls.Orientation.Horizontal };
                var nameText = new TextBlock
                {
                    Text = dev.Name,
                    Style = (Style)FindResource("SettingTitleStyle"),
                    TextTrimming = TextTrimming.CharacterEllipsis,
                    MaxWidth = 220
                };
                titleRow.Children.Add(nameText);

                string roleTag = dev.IsMouseDevice
                    ? (dev.DeviceType.Equals("Mousemat", StringComparison.OrdinalIgnoreCase) ? "MOUSEMAT" : "MOUSE")
                    : (dev.IsArgbFanController ? "ARGB FAN" : dev.DeviceType.ToUpperInvariant());

                var roleBadge = new Border
                {
                    CornerRadius = new CornerRadius(6),
                    Padding = new Thickness(6, 1.5, 6, 1.5),
                    Margin = new Thickness(8, 0, 0, 0),
                    VerticalAlignment = VerticalAlignment.Center
                };
                roleBadge.SetResourceReference(Border.BackgroundProperty, dev.IsMouseDevice ? "PrimaryContainerBrush" : "SurfaceHighBrush");
                var roleBadgeText = new TextBlock
                {
                    Text = roleTag,
                    FontFamily = ThemeManager.GetNTypeFontFamily(),
                    FontSize = 9,
                    FontWeight = FontWeights.Bold
                };
                roleBadgeText.SetResourceReference(TextBlock.ForegroundProperty, dev.IsMouseDevice ? "PrimaryBrush" : "TextSecondaryBrush");
                roleBadge.Child = roleBadgeText;
                titleRow.Children.Add(roleBadge);

                var metaText = new TextBlock
                {
                    Text = $"{dev.LedCount} LEDs · {dev.ZoneCount} zone{(dev.ZoneCount == 1 ? "" : "s")}",
                    Style = (Style)FindResource("SettingSubtitleStyle"),
                    Margin = new Thickness(0, 2, 0, 0)
                };

                infoStack.Children.Add(titleRow);
                infoStack.Children.Add(metaText);
                dock.Children.Add(infoStack);

                rowBorder.Child = dock;
                OpenRgbDeviceListPanel.Children.Add(rowBorder);
                AnimateEntrance(rowBorder, slideY: 10, durationMs: 220, delayMs: Math.Min(i * 45, 220));
            }
        }

        private void MouseConfig_Changed(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            ApplyMouseConfigFromUi(save: true);
        }

        private void MouseEffectTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string effectDisplay)
            {
                _selectedMouseEffectDisplay = effectDisplay;
                ApplyMouseConfigFromUi(save: true);
            }
        }

        private void MouseColorPicker_Click(object sender, RoutedEventArgs e)
        {
            using var dialog = new System.Windows.Forms.ColorDialog
            {
                FullOpen = true,
                Color = System.Drawing.Color.FromArgb(_mouseCustomColor.R, _mouseCustomColor.G, _mouseCustomColor.B)
            };

            if (dialog.ShowDialog() == System.Windows.Forms.DialogResult.OK)
            {
                _mouseCustomColor = Color.FromRgb(dialog.Color.R, dialog.Color.G, dialog.Color.B);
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
            MouseColorSwatchBtn.Background = FreezeBrush(color);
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

        private async void OpenRgbTestFlash_Click(object sender, RoutedEventArgs e)
        {
            if (!_rgbManager.Connected) return;

            OpenRgbTestBtn.IsEnabled = false;
            OpenRgbTestBtn.Content = "Flashing...";
            Color flashCol = ThemeManager.CurrentPalette.Primary;

            await Task.Run(async () =>
            {
                _rgbManager.FlashAllLeds(flashCol);
                await Task.Delay(550);
                if (!_isStreaming)
                {
                    _rgbManager.TurnOffLeds();
                }
            });

            EnqueueLog($"OpenRGB: Sent test flash ({PersistedHeaderConfig.ToHex(flashCol)}) to active controllers.");
            OpenRgbTestBtn.Content = "Test Flash";
            OpenRgbTestBtn.IsEnabled = _rgbManager.Connected;
        }

        private void OpenRgbBlackout_Click(object sender, RoutedEventArgs e)
        {
            if (!_rgbManager.Connected) return;
            Task.Run(() => _rgbManager.TurnOffLeds());
            EnqueueLog("OpenRGB: Sent blackout to all LEDs.");
        }

        private void RgbBrightnessSlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
        {
            if (RgbBrightnessText == null) return;
            RgbBrightnessText.Text = $"{(int)Math.Round(RgbBrightnessSlider.Value * 100)}%";
            _rgbManager.Brightness = (float)RgbBrightnessSlider.Value;
            if (!_suppressUiEvents)
            {
                _settings.RgbBrightness = RgbBrightnessSlider.Value;
            }
        }

        private void ApplyOpenRgbEndpoint_Click(object sender, RoutedEventArgs e)
        {
            string host = string.IsNullOrWhiteSpace(OpenRgbHostEntry.Text) ? "127.0.0.1" : OpenRgbHostEntry.Text.Trim();
            if (!int.TryParse(OpenRgbPortEntry.Text.Trim(), out int port) || port < 1 || port > 65535)
            {
                System.Windows.MessageBox.Show(
                    "Enter a valid OpenRGB SDK port number (1–65535, default 6742).",
                    "Invalid Port",
                    MessageBoxButton.OK,
                    MessageBoxImage.Warning);
                return;
            }

            _settings.OpenRgbHost = host;
            _settings.OpenRgbPort = port;
            _rgbManager.ConfigureEndpoint(host, port);
            OpenRgbEndpointCaption.Text = $"OPENRGB SDK // {host}:{port}";
            SaveSettings();
            EnqueueLog($"OpenRGB: Updated SDK endpoint to {host}:{port}.");

            if (_openRgbWanted)
            {
                ScanRgb_Click(sender, e);
            }
        }

        private bool ConnectOpenRgbBackground(bool autoLaunch) => _rgbManager.Connect(autoLaunch);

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

                string chosen = _detectedHeaders.Contains(_selectedHeaderKey)
                    ? _selectedHeaderKey
                    : _detectedHeaders[0];
                _selectedHeaderKey = chosen;
                HeaderCombo.SelectedItem = chosen;

                PersistedHeaderConfig seed = _headerConfigs.TryGetValue(SyncAllHeader, out var sa)
                    ? sa
                    : new PersistedHeaderConfig();

                foreach (string h in _detectedHeaders)
                {
                    if (!_headerConfigs.ContainsKey(h))
                    {
                        _headerConfigs[h] = seed.Clone();
                    }
                }

                LoadHeaderConfigIntoUi(chosen);
                if (_fanHubLabel != null) _fanHubLabel.Text = FormatHubLabel(chosen);
            }
            finally
            {
                _suppressUiEvents = false;
            }

            UpdateFansTabVisibility();
            PushHeaderConfigsToRgbManager();
        }

        private void UpdateFansTabVisibility()
        {
            if (FansEmptyState == null || FansStudioContent == null) return;

            if (_hasDetectedFanDevices)
            {
                bool wasHidden = FansStudioContent.Visibility != Visibility.Visible;
                FansEmptyState.Visibility = Visibility.Collapsed;
                FansStudioContent.Visibility = Visibility.Visible;
                if (wasHidden && FansPage.Visibility == Visibility.Visible)
                {
                    AnimateEntrance(FansStudioContent, slideY: 14, durationMs: 260);
                }
            }
            else
            {
                bool wasHidden = FansEmptyState.Visibility != Visibility.Visible;
                FansStudioContent.Visibility = Visibility.Collapsed;
                FansEmptyState.Visibility = Visibility.Visible;
                FansEmptySubtitle.Text = _rgbManager.Connected
                    ? "OpenRGB is connected, but no ARGB fan headers were found. Click below to scan again after connecting ARGB fan controllers."
                    : "Scan your OpenRGB SDK controllers to detect connected ARGB fan headers and unlock radial lighting controls.";
                if (wasHidden && FansPage.Visibility == Visibility.Visible)
                {
                    AnimateEntrance(FansEmptyState, slideY: 12, durationMs: 240);
                }
            }
        }

        private void HeaderCombo_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (HeaderCombo.SelectedItem is not string header || string.IsNullOrWhiteSpace(header)) return;

            _selectedHeaderKey = header;
            _settings.SelectedHeader = header;

            _suppressUiEvents = true;
            try
            {
                LoadHeaderConfigIntoUi(header);
                if (_fanHubLabel != null) _fanHubLabel.Text = FormatHubLabel(header);
            }
            finally
            {
                _suppressUiEvents = false;
            }

            int leds = FanPresetMaps.ResolveLedCount(_selectedRingLedDisplay);
            if (leds != _currentPreviewLedCount) RebuildFanCanvas(leds);

            PushHeaderConfigsToRgbManager();
            SaveSettings();
        }

        private void LoadHeaderConfigIntoUi(string headerKey)
        {
            if (!_headerConfigs.TryGetValue(headerKey, out var cfg))
            {
                cfg = _headerConfigs.TryGetValue(SyncAllHeader, out var sa)
                    ? sa.Clone()
                    : new PersistedHeaderConfig();
                _headerConfigs[headerKey] = cfg;
            }

            FanVizEnable.IsChecked = cfg.Enabled;
            _fanVizEnabled = cfg.Enabled;
            FanClockwise.IsChecked = cfg.Clockwise;

            _selectedModeDisplay = FanPresetMaps.ModeDisplays.Contains(cfg.ModeDisplay)
                ? cfg.ModeDisplay
                : FanPresetMaps.ModeDisplays[0];
            _selectedThemeDisplay = FanPresetMaps.ThemeDisplays.Contains(cfg.ThemeDisplay)
                ? cfg.ThemeDisplay
                : FanPresetMaps.ThemeDisplays[0];
            _selectedRingLedDisplay = FanPresetMaps.RingLedDisplays.Contains(cfg.RingLedDisplay)
                ? cfg.RingLedDisplay
                : FanPresetMaps.RingLedDisplays[2];
            _selectedFanCountDisplay = FanPresetMaps.FanCountDisplays.Contains(cfg.FanCountDisplay)
                ? cfg.FanCountDisplay
                : FanPresetMaps.FanCountDisplays[0];

            SelectRadioByTag(FanModeGrid, _selectedModeDisplay);
            SelectRadioByTag(FanColorThemeGrid, _selectedThemeDisplay);
            SelectRadioByTag(RingLedGrid, _selectedRingLedDisplay);
            SelectRadioByTag(FanCountGrid, _selectedFanCountDisplay);

            SpeedSlider.Value = Math.Clamp(cfg.Speed, 0.2, 3.0);
            SpeedText.Text = $"{SpeedSlider.Value:0.00}x";

            _customColor = PersistedHeaderConfig.ParseHexColor(cfg.CustomHex, Colors.White);
            _customHex = PersistedHeaderConfig.ToHex(_customColor);
            CustomColorDot.Fill = FreezeBrush(_customColor);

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
                    if (!h.Contains("Sync All", StringComparison.OrdinalIgnoreCase))
                    {
                        _headerConfigs[h] = cfg.Clone();
                    }
                }
            }

            _activeDefaultHeaderConfig = cfg.ToHeaderConfig();
            PushHeaderConfigsToRgbManager();
            SaveSettings();
        }

        private void PushHeaderConfigsToRgbManager()
        {
            var mapped = new Dictionary<string, HeaderConfig>(StringComparer.OrdinalIgnoreCase);
            foreach (var kv in _headerConfigs)
            {
                mapped[kv.Key] = kv.Value.ToHeaderConfig();
            }
            Task.Run(() => _rgbManager.UpdateHeaderConfigs(mapped));
        }

        // =====================================================================
        // NAVIGATION & WINDOW CHROME HANDLERS
        // =====================================================================
        private void NavTab_Checked(object sender, RoutedEventArgs e)
        {
            if (SyncPage == null || OpenRgbPage == null || FansPage == null || SettingsPage == null) return;

            SyncPage.Visibility = sender == NavSyncTab ? Visibility.Visible : Visibility.Collapsed;
            OpenRgbPage.Visibility = sender == NavOpenRgbTab ? Visibility.Visible : Visibility.Collapsed;
            FansPage.Visibility = sender == NavFansTab ? Visibility.Visible : Visibility.Collapsed;
            SettingsPage.Visibility = sender == NavSettingsTab ? Visibility.Visible : Visibility.Collapsed;

            UIElement? activePage = null;
            if (sender == NavSyncTab)
            {
                TopBarTitle.Text = "Dashboard";
                activePage = SyncPage;
            }
            else if (sender == NavOpenRgbTab)
            {
                TopBarTitle.Text = "OpenRGB & Mice";
                activePage = OpenRgbPage;
            }
            else if (sender == NavFansTab)
            {
                TopBarTitle.Text = "ARGB Fans";
                activePage = FansPage;
            }
            else if (sender == NavSettingsTab)
            {
                TopBarTitle.Text = "Settings";
                activePage = SettingsPage;
                LogBox.ScrollToEnd();
            }

            if (activePage != null && !_suppressUiEvents)
            {
                AnimateEntrance(activePage, slideY: 14, durationMs: 240);
                AnimateTopBarTitle();
            }
        }

        private void JumpToOpenRgb_Click(object sender, RoutedEventArgs e) => NavOpenRgbTab.IsChecked = true;
        private void JumpToFans_Click(object sender, RoutedEventArgs e) => NavFansTab.IsChecked = true;

        private void Minimize_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;

        private void MaxRestore_Click(object sender, RoutedEventArgs e)
        {
            WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
        }

        private void Close_Click(object sender, RoutedEventArgs e) => Close();

        private void Window_StateChanged(object? sender, EventArgs e)
        {
            RootWindowBorder.BorderThickness = WindowState == WindowState.Maximized
                ? new Thickness(0)
                : new Thickness(1);
        }

        // =====================================================================
        // SYNC, AUDIO, FAN & APPEARANCE EVENT HANDLERS
        // =====================================================================
        private void SyncDir_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents || PcIpBox == null || PhoneIpBox == null || AudioSourceBox == null || DesktopOnlyBox == null) return;

            if (RbPhoneToPc.IsChecked == true) _syncMode = SyncMode.PhoneToPc;
            else if (RbPcToPhone.IsChecked == true) _syncMode = SyncMode.PcToPhone;
            else _syncMode = SyncMode.DesktopOnly;

            _settings.Direction = SyncModeToKey(_syncMode);
            ApplyDirectionUi(animate: true);
            UpdateActionButtonsVisualState();
            SaveSettings();
        }

        private void ApplyDirectionUi(bool animate = false)
        {
            if (_syncMode == SyncMode.PhoneToPc)
            {
                PcIpBox.Visibility = Visibility.Visible;
                AudioSourceBox.Visibility = Visibility.Collapsed;
                PhoneIpBox.Visibility = Visibility.Collapsed;
                DesktopOnlyBox.Visibility = Visibility.Collapsed;
                AudioSourceCombo.IsEnabled = false;
                RefreshAudioBtn.IsEnabled = false;
                HeroCaptionText.Text = "Phone to PC · OpenRGB Sync";
                SidebarModeText.Text = "Phone → PC";
                if (!_isStreaming)
                {
                    HeroHeadlineText.Text = "Standby";
                    HeroSubtitleText.Text = $"Ready to receive UDP audio at {_networkEngine.LocalIP}:{NetworkEngine.UdpPort}";
                }
                if (animate) AnimateEntrance(PcIpBox, slideY: 8, durationMs: 200);
            }
            else if (_syncMode == SyncMode.PcToPhone)
            {
                PcIpBox.Visibility = Visibility.Collapsed;
                AudioSourceBox.Visibility = Visibility.Visible;
                PhoneIpBox.Visibility = Visibility.Visible;
                DesktopOnlyBox.Visibility = Visibility.Collapsed;
                AudioSourceCombo.IsEnabled = !_isStreaming;
                RefreshAudioBtn.IsEnabled = !_isStreaming;
                HeroCaptionText.Text = "PC to Phone · Glyph Stream";
                SidebarModeText.Text = "PC → Phone";
                if (!_isStreaming)
                {
                    HeroHeadlineText.Text = "Standby";
                    HeroSubtitleText.Text = "Stream Windows loopback audio directly to Nothing Phone Glyphs";
                }
                if (animate)
                {
                    AnimateEntrance(AudioSourceBox, slideY: 8, durationMs: 190);
                    AnimateEntrance(PhoneIpBox, slideY: 10, durationMs: 220, delayMs: 35);
                }
            }
            else
            {
                PcIpBox.Visibility = Visibility.Collapsed;
                AudioSourceBox.Visibility = Visibility.Visible;
                PhoneIpBox.Visibility = Visibility.Collapsed;
                DesktopOnlyBox.Visibility = Visibility.Visible;
                AudioSourceCombo.IsEnabled = !_isStreaming;
                RefreshAudioBtn.IsEnabled = !_isStreaming;
                HeroCaptionText.Text = "Desktop Only · Local PC Sync";
                SidebarModeText.Text = "Desktop Only";
                if (!_isStreaming)
                {
                    HeroHeadlineText.Text = "Standby";
                    HeroSubtitleText.Text = "Sync Windows audio directly to PC OpenRGB mice, fans & spectrum";
                }
                if (animate)
                {
                    AnimateEntrance(AudioSourceBox, slideY: 8, durationMs: 190);
                    AnimateEntrance(DesktopOnlyBox, slideY: 10, durationMs: 220, delayMs: 35);
                }
            }
        }

        private void RefreshAudio_Click(object sender, RoutedEventArgs e)
        {
            RefreshAudioDevices();
            EnqueueLog($"Audio: Found {_audioDevices.Count} active output device(s).");
        }

        private void AudioSource_Changed(object sender, SelectionChangedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (AudioSourceCombo.SelectedItem is AudioDeviceInfo info)
            {
                _settings.AudioDeviceId = info.Id;
                SaveSettings();
            }
        }

        private void PhoneIpEntry_TextChanged(object sender, TextChangedEventArgs e)
        {
            if (_suppressUiEvents) return;
            _settings.PhoneIp = PhoneIpEntry.Text.Trim();
        }

        private void TypingSuppression_Toggle(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;

            bool enabled = TypingSuppression.IsChecked == true;
            _typingSuppressionEnabled = enabled;
            _settings.TypingSuppression = enabled;
            SaveSettings();

            if (_isStreaming)
            {
                if (enabled) _keyboardHook.Start();
                else _keyboardHook.Stop();
            }
        }

        private void UpdateSensitivityReadout(double value)
        {
            SensText.Text = $"{value:0.00}x";
            if (SensQualText != null)
            {
                SensQualText.Text = value < 0.75 ? "Subtle" : (value < 1.65 ? "Balanced" : "High");
            }
        }

        private void SensSlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
        {
            if (SensText == null) return;
            UpdateSensitivityReadout(SensSlider.Value);
            _audioEngine.Sensitivity = (float)SensSlider.Value;
            if (!_suppressUiEvents)
            {
                _settings.Sensitivity = SensSlider.Value;
            }
        }

        private void DecaySlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
        {
            if (DecayText == null) return;
            DecayText.Text = $"{(int)Math.Round(DecaySlider.Value * 100)}%";
            _audioEngine.DecayRate = (float)DecaySlider.Value;
            if (!_suppressUiEvents)
            {
                _settings.Decay = DecaySlider.Value;
            }
        }

        private void SpeedSlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
        {
            if (SpeedText == null) return;
            SpeedText.Text = $"{SpeedSlider.Value:0.00}x";
            if (!_suppressUiEvents)
            {
                SaveCurrentHeaderConfigFromUi();
            }
        }

        private void FanConfig_Changed(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            SaveCurrentHeaderConfigFromUi();
        }

        private void FanModeTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string modeDisplay)
            {
                _selectedModeDisplay = modeDisplay;
                SaveCurrentHeaderConfigFromUi();
            }
        }

        private void FanColorTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string themeDisplay)
            {
                _selectedThemeDisplay = themeDisplay;
                if (string.Equals(themeDisplay, "Custom Spectrum Color...", StringComparison.OrdinalIgnoreCase))
                {
                    OpenSpectrumChooser();
                    return;
                }

                Color presetCol = FanPresetMaps.GetPresetColor(themeDisplay, _customColor);
                UpdateColorSwatch(presetCol);
                SaveCurrentHeaderConfigFromUi();
            }
        }

        private void RingLedTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string ledDisplay)
            {
                _selectedRingLedDisplay = ledDisplay;
                int leds = FanPresetMaps.ResolveLedCount(ledDisplay);
                if (leds != _currentPreviewLedCount)
                {
                    RebuildFanCanvas(leds);
                }
                SaveCurrentHeaderConfigFromUi();
            }
        }

        private void FanCountTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string countDisplay)
            {
                _selectedFanCountDisplay = countDisplay;
                SaveCurrentHeaderConfigFromUi();
            }
        }

        private void ThemeTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string themeName)
            {
                _settings.ThemeName = themeName;
                ActiveThemeBadge.Text = themeName;
                ApplyAppAppearance(themeName, _settings.FontName, rebuildVisuals: true, animateTheme: true);
                SaveSettings();
                EnqueueLog($"Appearance: Switched theme to '{themeName}'.");
            }
        }

        private void FontTile_Checked(object sender, RoutedEventArgs e)
        {
            if (_suppressUiEvents) return;
            if (sender is RadioButton rb && rb.Tag is string fontName)
            {
                _settings.FontName = fontName;
                ApplyAppAppearance(_settings.ThemeName, fontName, rebuildVisuals: false);
                SaveSettings();
                EnqueueLog($"Appearance: Switched font to '{fontName}'.");
            }
        }

        private void ColorPicker_Click(object sender, RoutedEventArgs e) => OpenSpectrumChooser();

        private void OpenSpectrumChooser()
        {
            using var dialog = new System.Windows.Forms.ColorDialog
            {
                FullOpen = true,
                Color = System.Drawing.Color.FromArgb(_customColor.R, _customColor.G, _customColor.B)
            };

            if (dialog.ShowDialog() == System.Windows.Forms.DialogResult.OK)
            {
                _customColor = Color.FromRgb(dialog.Color.R, dialog.Color.G, dialog.Color.B);
                _customHex = PersistedHeaderConfig.ToHex(_customColor);
                CustomColorDot.Fill = FreezeBrush(_customColor);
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
            ColorSwatchBtn.Background = FreezeBrush(color);
            ColorSwatchBtn.Content = hex;

            double lum = (0.299 * color.R + 0.587 * color.G + 0.114 * color.B) / 255.0;
            ColorSwatchBtn.Foreground = lum > 0.55 ? Brushes.Black : Brushes.White;
        }

        private async void CopyIp_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                string ip = _networkEngine.LocalIP;
                System.Windows.Clipboard.SetText(ip);
                EnqueueLog($"Copied PC IP ({ip}) to clipboard.");
                var p = ThemeManager.CurrentPalette;
                CopyIpBtn.Content = "Copied!";
                CopyIpBtn.Background = FreezeBrush(p.Primary);
                CopyIpBtn.Foreground = FreezeBrush(p.OnPrimary);
                await Task.Delay(1500);
                CopyIpBtn.Content = "Copy IP";
                CopyIpBtn.ClearValue(BackgroundProperty);
                CopyIpBtn.ClearValue(ForegroundProperty);
            }
            catch (Exception ex)
            {
                EnqueueLog($"Clipboard error: {ex.Message}");
            }
        }

        private async void CopyLogs_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                System.Windows.Clipboard.SetText(LogBox.Text);
                CopyLogsBtn.Content = "Copied!";
                await Task.Delay(1200);
                CopyLogsBtn.Content = "Copy";
            }
            catch { }
        }

        private void ClearLogs_Click(object sender, RoutedEventArgs e) => LogBox.Clear();

        private void SpectrumCanvas_SizeChanged(object sender, SizeChangedEventArgs e)
        {
            if (Math.Abs(e.NewSize.Width - e.PreviousSize.Width) > 4)
            {
                RebuildSpectrumCanvas(e.NewSize.Width);
            }
        }

        private void EnqueueLog(string msg)
        {
            _logQueue.Enqueue($"[{DateTime.Now:HH:mm:ss}] {msg}\n");
        }

        private void SaveSettings()
        {
            _settings.Direction = SyncModeToKey(_syncMode);
            _settings.PhoneIp = PhoneIpEntry.Text.Trim();
            _settings.OpenRgbEnabled = _openRgbWanted;
            _settings.TypingSuppression = _typingSuppressionEnabled;
            _settings.Sensitivity = SensSlider.Value;
            _settings.Decay = DecaySlider.Value;
            _settings.RgbBrightness = RgbBrightnessSlider.Value;
            _settings.DisabledOpenRgbDevices = _disabledOpenRgbDevices.ToList();
            _settings.SelectedHeader = _selectedHeaderKey;
            _settings.HeaderConfigs = _headerConfigs.ToDictionary(
                kv => kv.Key,
                kv => kv.Value.Clone(),
                StringComparer.OrdinalIgnoreCase);
            _settings.Save();
        }

        private void Window_Closing(object? sender, CancelEventArgs e)
        {
            StopLedFx();
            StopMesh();
            _projectMWindow?.Close();
            CompositionTarget.Rendering -= OnRendering;
            _discoveryCts?.Cancel();
            SaveSettings();

            _isStreaming = false;
            _audioEngine.OnPcmChunkReady = null;
            _audioEngine.Dispose();
            _networkEngine.Dispose();
            _keyboardHook.Dispose();
            _rgbManager.Dispose();
        }
    }
}
