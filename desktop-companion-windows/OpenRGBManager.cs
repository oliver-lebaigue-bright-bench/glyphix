using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net.Sockets;
using System.Threading;
using System.Windows.Media;
using OpenRGB.NET;
using Color = System.Windows.Media.Color;

namespace GlyphixDesktopCompanion
{
    public sealed class OpenRgbDeviceSnapshot
    {
        public int Index { get; init; }
        public string Key { get; init; } = "";
        public string Name { get; init; } = "";
        public string DeviceType { get; init; } = "";
        public int LedCount { get; init; }
        public int ZoneCount { get; init; }
        public bool IsArgbFanController { get; init; }
        public bool IsMouseDevice { get; init; }
    }

    public class OpenRGBManager : IDisposable
    {
        private string _host = "127.0.0.1";
        private int _port = 6742;
        private volatile float _brightness = 1.0f;

        private readonly object _syncLock = new();
        private OpenRgbClient? _client;
        private Device[] _devices = Array.Empty<Device>();
        private HashSet<string> _disabledDeviceKeys = new(StringComparer.OrdinalIgnoreCase);
        private volatile bool _connected;
        private DateTime _lastSyncTime = DateTime.MinValue;
        private readonly Dictionary<string, CaseFanVisualizer> _fanVisualizers = new(StringComparer.OrdinalIgnoreCase);
        private readonly Dictionary<string, MouseRgbRenderer> _mouseRenderers = new(StringComparer.OrdinalIgnoreCase);
        private Dictionary<string, HeaderConfig> _headerConfigs = new(StringComparer.OrdinalIgnoreCase);
        private MouseRgbConfig _mouseConfig = new();

        public Action<List<string>>? OnHeadersDetected;
        public Action<List<OpenRgbDeviceSnapshot>>? OnDevicesChanged;
        public Action<string>? OnLog;

        public bool Connected => _connected;
        public string Host => _host;
        public int Port => _port;

        public float Brightness
        {
            get => _brightness;
            set => _brightness = Math.Clamp(value, 0.1f, 1.0f);
        }

        public void ConfigureEndpoint(string? host, int port)
        {
            _host = string.IsNullOrWhiteSpace(host) ? "127.0.0.1" : host.Trim();
            _port = port is > 0 and <= 65535 ? port : 6742;
        }

        public void SetDisabledDevices(IEnumerable<string> disabledKeys)
        {
            lock (_syncLock)
            {
                _disabledDeviceKeys = new HashSet<string>(disabledKeys ?? Enumerable.Empty<string>(), StringComparer.OrdinalIgnoreCase);
            }
        }

        public void SetDeviceEnabled(string deviceKey, bool enabled)
        {
            lock (_syncLock)
            {
                if (enabled)
                {
                    _disabledDeviceKeys.Remove(deviceKey);
                }
                else
                {
                    _disabledDeviceKeys.Add(deviceKey);
                    if (_connected && _client != null)
                    {
                        var dev = _devices.FirstOrDefault(d => string.Equals(FormatDeviceKey(d), deviceKey, StringComparison.OrdinalIgnoreCase));
                        if (dev != null && dev.Leds.Length > 0)
                        {
                            try { _client.UpdateLeds(dev.Index, new OpenRGB.NET.Color[dev.Leds.Length]); } catch { }
                        }
                    }
                }
            }
        }

        public static string FormatDeviceKey(Device dev) => $"{dev.Index}:{dev.Name}";

        public List<OpenRgbDeviceSnapshot> GetDeviceSnapshots()
        {
            lock (_syncLock)
            {
                return GetDeviceSnapshotsLocked();
            }
        }

        public void UpdateMouseConfig(MouseRgbConfig config)
        {
            lock (_syncLock)
            {
                _mouseConfig = config ?? new MouseRgbConfig();
                if (!_mouseConfig.Enabled && _connected && _client != null)
                {
                    foreach (var dev in _devices)
                    {
                        if (IsMouseDevice(dev) && dev.Leds.Length > 0)
                        {
                            try { _client.UpdateLeds(dev.Index, new OpenRGB.NET.Color[dev.Leds.Length]); } catch { }
                        }
                    }
                }
            }
        }

        private List<OpenRgbDeviceSnapshot> GetDeviceSnapshotsLocked()
        {
            if (!_connected) return new List<OpenRgbDeviceSnapshot>();
            return _devices.Select(dev => new OpenRgbDeviceSnapshot
            {
                Index = dev.Index,
                Key = FormatDeviceKey(dev),
                Name = string.IsNullOrWhiteSpace(dev.Name) ? $"Device #{dev.Index}" : dev.Name,
                DeviceType = dev.Type.ToString(),
                LedCount = dev.Leds.Length,
                ZoneCount = dev.Zones.Length,
                IsArgbFanController = IsFanDevice(dev),
                IsMouseDevice = IsMouseDevice(dev)
            }).ToList();
        }

        public void FlashAllLeds(Color color)
        {
            lock (_syncLock)
            {
                if (!_connected || _client == null) return;
                float br = _brightness;
                var scaled = new OpenRGB.NET.Color(
                    (byte)(color.R * br),
                    (byte)(color.G * br),
                    (byte)(color.B * br));

                foreach (var dev in _devices)
                {
                    if (dev.Leds.Length == 0 || _disabledDeviceKeys.Contains(FormatDeviceKey(dev))) continue;
                    try
                    {
                        var leds = new OpenRGB.NET.Color[dev.Leds.Length];
                        Array.Fill(leds, scaled);
                        _client.UpdateLeds(dev.Index, leds);
                    }
                    catch { }
                }
            }
        }

        public bool Connect(bool autoLaunch = true)
        {
            string host = _host;
            int port = _port;

            if (!IsPortOpen(host, port))
            {
                if (autoLaunch && (host == "127.0.0.1" || host.Equals("localhost", StringComparison.OrdinalIgnoreCase)))
                {
                    OnLog?.Invoke($"OpenRGB: Server not detected on {host}:{port}. Launching elevated...");
                    if (LaunchOpenRGBElevated())
                    {
                        var start = DateTime.UtcNow;
                        while ((DateTime.UtcNow - start).TotalSeconds < 8.0)
                        {
                            if (IsPortOpen(host, port))
                            {
                                Thread.Sleep(450);
                                break;
                            }
                            Thread.Sleep(500);
                        }
                    }
                    else
                    {
                        OnLog?.Invoke($"OpenRGB: Could not find or launch OpenRGB.exe. Start OpenRGB SDK Server manually on port {port}.");
                    }
                }
            }

            lock (_syncLock)
            {
                try
                {
                    CloseClientLocked();

                    var client = new OpenRgbClient(host, port, "GlyphixCompanion");
                    client.Connect();
                    var devices = client.GetAllControllerData();

                    foreach (var device in devices)
                    {
                        int modeIdx = FindDirectModeIndex(device);
                        if (modeIdx >= 0)
                        {
                            try { client.UpdateMode(device.Index, modeIdx); } catch { }
                        }
                    }

                    _client = client;
                    _devices = devices;
                    _connected = true;

                    ApplyZoneResizesLocked();
                    var headers = GetDetectedHeadersLocked();
                    var snapshots = GetDeviceSnapshotsLocked();
                    OnHeadersDetected?.Invoke(headers);
                    OnDevicesChanged?.Invoke(snapshots);

                    int fanControllers = _devices.Count(IsFanDevice);
                    int mouseControllers = _devices.Count(IsMouseDevice);
                    OnLog?.Invoke($"OpenRGB: Connected to {_devices.Length} device(s) ({mouseControllers} mouse/mousemat, {fanControllers} ARGB controller(s)) on {host}:{port}.");
                    return true;
                }
                catch (Exception ex)
                {
                    _connected = false;
                    CloseClientLocked();
                    OnDevicesChanged?.Invoke(new List<OpenRgbDeviceSnapshot>());
                    OnLog?.Invoke($"OpenRGB Connection Error: {ex.Message}");
                    return false;
                }
            }
        }

        public void Disconnect()
        {
            lock (_syncLock)
            {
                TurnOffLedsLocked();
                _connected = false;
                CloseClientLocked();
                OnDevicesChanged?.Invoke(new List<OpenRgbDeviceSnapshot>());
            }
        }

        private void CloseClientLocked()
        {
            try { _client?.Dispose(); } catch { }
            _client = null;
            _devices = Array.Empty<Device>();
        }

        private static int FindDirectModeIndex(Device device)
        {
            string[] preferred = { "Direct", "Custom", "Static", "Manual" };
            foreach (string name in preferred)
            {
                for (int i = 0; i < device.Modes.Length; i++)
                {
                    if (device.Modes[i].Name.Equals(name, StringComparison.OrdinalIgnoreCase))
                        return i;
                }
            }
            return device.Modes.Length > 0 ? 0 : -1;
        }

        private static bool IsMouseDevice(Device dev)
        {
            if (dev.Type == DeviceType.Mouse || dev.Type == DeviceType.Mousemat)
                return true;

            string name = (dev.Name ?? string.Empty).ToLowerInvariant();
            string[] mouseKeywords =
            {
                "mouse", "mousemat", "deathadder", "viper", "basilisk", "naga", "mamba",
                "g502", "g pro", "superlight", "g305", "g703", "g903", "aerox", "rival",
                "sensei", "model o", "model d", "pulsefire", "scimitar", "dark core",
                "harpoon", "sabre", "katar", "gladius", "keris", "chakram", "kone", "burst"
            };
            return mouseKeywords.Any(k => name.Contains(k));
        }

        private static bool IsPortOpen(string host, int port)
        {
            try
            {
                using var client = new TcpClient();
                var result = client.BeginConnect(host, port, null, null);
                bool success = result.AsyncWaitHandle.WaitOne(TimeSpan.FromMilliseconds(300));
                if (!success) return false;
                client.EndConnect(result);
                return true;
            }
            catch { return false; }
        }

        private bool LaunchOpenRGBElevated()
        {
            string? exe = FindOpenRGBExecutable();
            if (exe == null) return false;

            try
            {
                var psi = new ProcessStartInfo
                {
                    FileName = exe,
                    Arguments = "--server --startminimized",
                    Verb = "runas",
                    UseShellExecute = true,
                    WorkingDirectory = Path.GetDirectoryName(exe) ?? string.Empty,
                    WindowStyle = ProcessWindowStyle.Minimized
                };
                Process.Start(psi);
                return true;
            }
            catch (Exception ex)
            {
                OnLog?.Invoke($"OpenRGB: Launch failed ({ex.Message}).");
                return false;
            }
        }

        private static string? FindOpenRGBExecutable()
        {
            string[] candidates =
            {
                @"C:\Program Files\OpenRGB\OpenRGB.exe",
                @"C:\Program Files (x86)\OpenRGB\OpenRGB.exe",
                @"C:\OpenRGB\OpenRGB.exe",
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), @"Programs\OpenRGB\OpenRGB.exe"),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), @"OpenRGB\OpenRGB.exe"),
            };
            return candidates.FirstOrDefault(File.Exists);
        }

        public List<string> GetDetectedHeaders()
        {
            lock (_syncLock)
            {
                return GetDetectedHeadersLocked();
            }
        }

        private List<string> GetDetectedHeadersLocked()
        {
            if (!_connected) return new List<string> { "No OpenRGB Connected" };

            var headers = new List<string>();
            foreach (var dev in _devices)
            {
                foreach (var zone in dev.Zones)
                {
                    if (IsFanZone(zone, dev))
                    {
                        string key = FormatHeaderKey(zone, dev);
                        if (!headers.Contains(key, StringComparer.OrdinalIgnoreCase))
                        {
                            headers.Add(key);
                        }
                    }
                }
            }

            if (headers.Count == 0) return new List<string> { "No ARGB Devices Connected" };
            if (headers.Count > 1) headers.Insert(0, "All Connected ARGB (Sync All)");
            return headers;
        }

        public static string FormatHeaderKey(Zone zone, Device dev) => $"{zone.Name} ({dev.Name})";

        private static bool IsFanDevice(Device dev)
        {
            string devTypeStr = dev.Type.ToString().ToLowerInvariant();
            if (devTypeStr.Contains("cooler") || devTypeStr.Contains("case") ||
                devTypeStr.Contains("strip") || devTypeStr.Contains("dram") ||
                devTypeStr.Contains("fan") || devTypeStr.Contains("accessory"))
                return true;

            return dev.Zones.Any(z => IsFanZone(z, dev));
        }

        private static bool IsFanZone(Zone zone, Device dev)
        {
            string name = (zone.Name ?? string.Empty).ToLowerInvariant();
            string[] nonFan = { "jrgb", "12v", "onboard", "audio", "pcie", "io_cover", "chipset", "pch", "logo" };
            if (nonFan.Any(ex => name.Contains(ex))) return false;

            if (zone.Type == ZoneType.Single && zone.LedCount <= 1) return false;

            string devTypeStr = dev.Type.ToString().ToLowerInvariant();
            if (devTypeStr.Contains("cooler") || devTypeStr.Contains("case") ||
                devTypeStr.Contains("strip") || devTypeStr.Contains("dram") ||
                devTypeStr.Contains("fan") || devTypeStr.Contains("accessory"))
                return true;

            string[] fanKeywords =
            {
                "rainbow", "jrainbow", "d_led", "add_header", "add_gen2", "addr_led",
                "addressable", "argb", "polychrome", "fan", "cooler", "pump",
                "aio", "commander", "unifan", "hub", "node"
            };
            return fanKeywords.Any(k => name.Contains(k));
        }

        public void UpdateHeaderConfigs(Dictionary<string, HeaderConfig> configs)
        {
            lock (_syncLock)
            {
                _headerConfigs = new Dictionary<string, HeaderConfig>(configs, StringComparer.OrdinalIgnoreCase);
                if (_connected)
                {
                    ApplyZoneResizesLocked();
                }
            }
        }

        private void ApplyZoneResizesLocked()
        {
            if (!_connected || _client == null) return;
            bool resizedAny = false;

            foreach (var dev in _devices)
            {
                for (int z = 0; z < dev.Zones.Length; z++)
                {
                    var zone = dev.Zones[z];
                    if (!IsFanZone(zone, dev)) continue;

                    var cfg = GetZoneConfigLocked(zone, dev, null);
                    int needed = Math.Max(1, cfg.FanRingSize * cfg.FanCount);
                    if (zone.LedCount < needed)
                    {
                        try
                        {
                            _client.ResizeZone(dev.Index, z, needed);
                            resizedAny = true;
                            OnLog?.Invoke($"OpenRGB: Resized zone '{zone.Name}' to {needed} LEDs.");
                        }
                        catch { }
                    }
                }
            }

            if (resizedAny)
            {
                try { _devices = _client.GetAllControllerData(); } catch { }
            }
        }

        private HeaderConfig GetZoneConfigLocked(Zone zone, Device dev, HeaderConfig? fallback)
        {
            string exactKey = FormatHeaderKey(zone, dev);
            if (_headerConfigs.TryGetValue(exactKey, out var exact)) return exact;

            if (_headerConfigs.TryGetValue("All Connected ARGB (Sync All)", out var syncAll))
                return syncAll;

            return fallback ?? new HeaderConfig();
        }

        private static int ResolveRingSize(int totalLeds, int userSetting)
        {
            if (userSetting is 8 or 12 or 16 or 20 or 24 or 32)
                return Math.Min(userSetting, Math.Max(4, totalLeds));

            int[] candidates = { 16, 12, 8, 24, 32, 20 };
            foreach (int c in candidates)
            {
                if (totalLeds % c == 0) return c;
            }
            return totalLeds <= 32 ? Math.Max(4, totalLeds) : 16;
        }

        public Dictionary<string, List<Color>>? Sync(
            Color ambient,
            Color baseThemeColor,
            float rawLevel,
            float energy,
            float pulse,
            float[]? spectrum,
            float decayRate,
            HeaderConfig defaultConfig,
            MouseActivitySnapshot mouseActivity)
        {
            if (!_connected) return null;

            lock (_syncLock)
            {
                if (!_connected || _client == null) return null;
                var now = DateTime.UtcNow;
                if ((now - _lastSyncTime).TotalMilliseconds < 20) return null;

                var previews = new Dictionary<string, List<Color>>(StringComparer.OrdinalIgnoreCase);
                int globalFanIdx = 0;
                float br = _brightness;
                Color scaledAmbient = Color.FromRgb(
                    (byte)(ambient.R * br),
                    (byte)(ambient.G * br),
                    (byte)(ambient.B * br));

                foreach (var dev in _devices)
                {
                    if (dev.Leds.Length == 0) continue;
                    if (_disabledDeviceKeys.Contains(FormatDeviceKey(dev))) continue;

                    var leds = new OpenRGB.NET.Color[dev.Leds.Length];

                    if (IsMouseDevice(dev))
                    {
                        if (!_mouseConfig.Enabled) continue;

                        var renderer = GetMouseRendererLocked(FormatDeviceKey(dev));
                        var mouseColors = renderer.RenderMouseLeds(
                            dev.Leds.Length,
                            _mouseConfig,
                            baseThemeColor,
                            rawLevel,
                            energy,
                            pulse,
                            spectrum,
                            mouseActivity);

                        for (int i = 0; i < Math.Min(leds.Length, mouseColors.Count); i++)
                        {
                            leds[i] = new OpenRGB.NET.Color(
                                (byte)(mouseColors[i].R * br),
                                (byte)(mouseColors[i].G * br),
                                (byte)(mouseColors[i].B * br));
                        }

                        if (!previews.ContainsKey("__mouse__"))
                        {
                            previews["__mouse__"] = mouseColors;
                        }

                        try
                        {
                            _client.UpdateLeds(dev.Index, leds);
                        }
                        catch (Exception ex)
                        {
                            OnLog?.Invoke($"OpenRGB: Lost connection while syncing mouse ({ex.Message}).");
                            _connected = false;
                            CloseClientLocked();
                            OnDevicesChanged?.Invoke(new List<OpenRgbDeviceSnapshot>());
                            return null;
                        }
                        continue;
                    }

                    int zStart = 0;

                    for (int z = 0; z < dev.Zones.Length; z++)
                    {
                        var zone = dev.Zones[z];
                        int zLen = (int)zone.LedCount;
                        if (zLen <= 0) continue;

                        if (IsFanZone(zone, dev))
                        {
                            var cfg = GetZoneConfigLocked(zone, dev, defaultConfig);
                            if (!cfg.Enabled)
                            {
                                FillZone(leds, zStart, zLen, scaledAmbient);
                                zStart += zLen;
                                continue;
                            }

                            var viz = GetVisualizerLocked(FormatHeaderKey(zone, dev));
                            int ringSize = ResolveRingSize(zLen, cfg.FanRingSize);
                            int fanCount = Math.Max(1, zLen / ringSize);

                            for (int f = 0; f < fanCount; f++)
                            {
                                var fanColors = viz.RenderFanRing(
                                    ringSize,
                                    rawLevel,
                                    energy,
                                    pulse,
                                    cfg.Mode,
                                    cfg.Theme,
                                    cfg.CustomColor,
                                    cfg.Clockwise,
                                    cfg.Speed,
                                    globalFanIdx + f,
                                    Math.Max(fanCount, cfg.FanCount),
                                    spectrum,
                                    decayRate);

                                if (f == 0)
                                {
                                    string key = FormatHeaderKey(zone, dev);
                                    previews[key] = fanColors;
                                    if (!previews.ContainsKey("__all__"))
                                        previews["__all__"] = fanColors;
                                }

                                for (int i = 0; i < Math.Min(fanColors.Count, ringSize); i++)
                                {
                                    int idx = zStart + f * ringSize + i;
                                    if (idx < leds.Length)
                                    {
                                        leds[idx] = new OpenRGB.NET.Color(
                                            (byte)(fanColors[i].R * br),
                                            (byte)(fanColors[i].G * br),
                                            (byte)(fanColors[i].B * br));
                                    }
                                }
                            }

                            int covered = fanCount * ringSize;
                            if (covered < zLen)
                            {
                                FillZone(leds, zStart + covered, zLen - covered, scaledAmbient);
                            }

                            globalFanIdx += fanCount;
                        }
                        else
                        {
                            FillZone(leds, zStart, zLen, scaledAmbient);
                        }

                        zStart += zLen;
                    }

                    if (zStart < leds.Length)
                    {
                        FillZone(leds, zStart, leds.Length - zStart, scaledAmbient);
                    }

                    try
                    {
                        _client.UpdateLeds(dev.Index, leds);
                    }
                    catch (Exception ex)
                    {
                        OnLog?.Invoke($"OpenRGB: Lost connection while syncing ({ex.Message}).");
                        _connected = false;
                        CloseClientLocked();
                        OnDevicesChanged?.Invoke(new List<OpenRgbDeviceSnapshot>());
                        return null;
                    }
                }

                _lastSyncTime = now;
                return previews;
            }
        }

        private static void FillZone(OpenRGB.NET.Color[] leds, int start, int len, Color color)
        {
            var orgbColor = new OpenRGB.NET.Color(color.R, color.G, color.B);
            int end = Math.Min(leds.Length, start + len);
            for (int i = start; i < end; i++)
            {
                leds[i] = orgbColor;
            }
        }

        private CaseFanVisualizer GetVisualizerLocked(string key)
        {
            if (!_fanVisualizers.TryGetValue(key, out var viz))
            {
                viz = new CaseFanVisualizer();
                _fanVisualizers[key] = viz;
            }
            return viz;
        }

        private MouseRgbRenderer GetMouseRendererLocked(string key)
        {
            if (!_mouseRenderers.TryGetValue(key, out var renderer))
            {
                renderer = new MouseRgbRenderer();
                _mouseRenderers[key] = renderer;
            }
            return renderer;
        }

        public void TurnOffLeds()
        {
            lock (_syncLock)
            {
                TurnOffLedsLocked();
            }
        }

        private void TurnOffLedsLocked()
        {
            if (!_connected || _client == null) return;
            foreach (var dev in _devices)
            {
                if (dev.Leds.Length == 0) continue;
                try
                {
                    var blackLeds = new OpenRGB.NET.Color[dev.Leds.Length];
                    _client.UpdateLeds(dev.Index, blackLeds);
                }
                catch { }
            }
        }

        public void Dispose()
        {
            Disconnect();
        }
    }

    public class HeaderConfig
    {
        public string Mode { get; set; } = "vu_meter";
        public string Theme { get; set; } = "white";
        public Color CustomColor { get; set; } = Colors.White;
        public int FanRingSize { get; set; } = 16;
        public int FanCount { get; set; } = 1;
        public bool Clockwise { get; set; } = true;
        public float Speed { get; set; } = 1.0f;
        public bool Enabled { get; set; } = true;
    }
}
