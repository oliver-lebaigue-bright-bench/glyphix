using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace GlyphixDesktopCompanion
{
    public readonly struct AudioAnalysisFrame
    {
        public float[] Spectrum { get; }
        public float RawLevel { get; }
        public float Energy { get; }
        public float Pulse { get; }

        public AudioAnalysisFrame(float[] spectrum, float rawLevel, float energy, float pulse)
        {
            Spectrum = spectrum;
            RawLevel = rawLevel;
            Energy = energy;
            Pulse = pulse;
        }
    }

    public sealed class AudioDeviceInfo
    {
        public string Id { get; }
        public string FriendlyName { get; }
        public bool IsDefault { get; }
        public string DisplayName => IsDefault ? $"{FriendlyName} (Recommended)" : FriendlyName;

        public AudioDeviceInfo(string id, string friendlyName, bool isDefault)
        {
            Id = id;
            FriendlyName = friendlyName;
            IsDefault = isDefault;
        }

        public override string ToString() => DisplayName;
    }

    /// <summary>
    /// Native macOS CoreAudio / AVFoundation loopback capture engine.
    /// Auto-discovers BlackHole, Loopback, Soundflower, and CoreAudio inputs via ffmpeg AVFoundation (or sox rec).
    /// </summary>
    public class AudioEngine : IDisposable
    {
        public const int TargetSampleRate = 48000;
        private const int FftSize = 2048;
        private const int StreamChunkSamples = 512;

        private readonly object _dspLock = new();
        private readonly float[] _ringBuffer = new float[FftSize];
        private int _ringWritePos;
        private readonly float[] _hanningWindow = new float[FftSize];
        private readonly float[] _fftReal = new float[FftSize];
        private readonly float[] _fftImag = new float[FftSize];
        private readonly float[] _magnitudes = new float[FftSize / 2];
        private readonly PureBassEngine _bassEngine = new(TargetSampleRate);

        private Process? _captureProc;
        private CancellationTokenSource? _captureCts;

        private bool _inProcessActive;
        private NativePcmCallback? _pinnedPcmCb;
        private NativeLogCallback? _pinnedLogCb;
        private long _captureChunksCount;
        private int _capturePeakInt16;
        private long _lastCaptureDiagUtcTicks;
        private bool _silenceHintLogged;
        private string _activeDeviceSpec = "";

        [UnmanagedFunctionPointer(CallingConvention.Cdecl)]
        private delegate void NativePcmCallback(IntPtr data, int byteLength);

        [UnmanagedFunctionPointer(CallingConvention.Cdecl)]
        private delegate void NativeLogCallback(IntPtr utf8Message);

        [DllImport("libGlyphixMacAudio", CallingConvention = CallingConvention.Cdecl)]
        private static extern int glyphix_audio_list_devices(byte[] outBuf, int bufLen);

        [DllImport("libGlyphixMacAudio", CallingConvention = CallingConvention.Cdecl)]
        private static extern int glyphix_audio_start(
            [MarshalAs(UnmanagedType.LPUTF8Str)] string deviceSpec,
            NativePcmCallback pcmCb,
            NativeLogCallback logCb);

        [DllImport("libGlyphixMacAudio", CallingConvention = CallingConvention.Cdecl)]
        private static extern void glyphix_audio_stop();

        private volatile float _sensitivity = 1.0f;
        private volatile float _decayRate = 0.82f;
        private long _lastAnalysisTicks;
        private static readonly long MinAnalysisIntervalTicks = TimeSpan.FromMilliseconds(20).Ticks;

        public Action<AudioAnalysisFrame>? OnAudioAnalyzed;
        public Action<byte[]>? OnPcmChunkReady;
        public Action<string>? OnLog;

        public float Sensitivity
        {
            get => _sensitivity;
            set => _sensitivity = Math.Clamp(value, 0.1f, 3.0f);
        }

        public float DecayRate
        {
            get => _decayRate;
            set => _decayRate = Math.Clamp(value, 0.5f, 0.99f);
        }

        public AudioEngine()
        {
            for (int i = 0; i < FftSize; i++)
            {
                _hanningWindow[i] = (float)(0.5 * (1.0 - Math.Cos(2.0 * Math.PI * i / (FftSize - 1))));
            }
        }

        public void ResetDsp(int sampleRate = TargetSampleRate)
        {
            lock (_dspLock)
            {
                Array.Clear(_ringBuffer, 0, _ringBuffer.Length);
                _ringWritePos = 0;
                _lastAnalysisTicks = 0;
                _bassEngine.Reset(sampleRate);
            }
        }

        public bool StartLoopback(AudioDeviceInfo? device)
        {
            Stop();
            ResetDsp(TargetSampleRate);

            string deviceSpec = string.IsNullOrWhiteSpace(device?.Id) ? "system" : device.Id;
            _activeDeviceSpec = deviceSpec;
            _captureChunksCount = 0;
            _capturePeakInt16 = 0;
            _lastCaptureDiagUtcTicks = DateTime.UtcNow.Ticks;
            _silenceHintLogged = false;

            // Preferred path: in-process native CoreAudio dylib (proper macOS TCC attribution to .app bundle)
            if (OperatingSystem.IsMacOS() && HasInProcessAudioDylib())
            {
                try
                {
                    _pinnedPcmCb = OnNativePcmData;
                    _pinnedLogCb = ptr =>
                    {
                        string? msg = Marshal.PtrToStringUTF8(ptr);
                        if (!string.IsNullOrWhiteSpace(msg)) OnLog?.Invoke($"Audio: {msg}");
                    };
                    int rc = glyphix_audio_start(deviceSpec, _pinnedPcmCb, _pinnedLogCb);
                    if (rc == 0)
                    {
                        _inProcessActive = true;
                        OnLog?.Invoke($"Audio: In-process macOS CoreAudio capture started on '{device?.FriendlyName ?? "Mac System Audio"}' ({TargetSampleRate} Hz mono).");
                        return true;
                    }
                    OnLog?.Invoke($"Audio: In-process CoreAudio start returned status {rc}; trying fallback.");
                    _pinnedPcmCb = null;
                    _pinnedLogCb = null;
                }
                catch (Exception ex)
                {
                    OnLog?.Invoke($"Audio: In-process CoreAudio error ({ex.Message}); trying fallback.");
                    _pinnedPcmCb = null;
                    _pinnedLogCb = null;
                }
            }

            string? nativeHelper = FindNativeAudioHelper();
            string? ffmpeg = FindMacBinary("ffmpeg");
            string? rec = FindMacBinary("rec");

            ProcessStartInfo psi;
            if (nativeHelper != null)
            {
                psi = new ProcessStartInfo
                {
                    FileName = nativeHelper,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                };
                psi.ArgumentList.Add("--capture");
                psi.ArgumentList.Add(deviceSpec);
            }
            else if (ffmpeg != null)
            {
                string ffSpec = deviceSpec == "system" ? "0" : deviceSpec;
                psi = new ProcessStartInfo
                {
                    FileName = ffmpeg,
                    Arguments = $"-nostdin -hide_banner -loglevel error -f avfoundation -i \":{ffSpec}\" -ac 1 -ar {TargetSampleRate} -f s16le -",
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                };
            }
            else if (rec != null)
            {
                psi = new ProcessStartInfo
                {
                    FileName = rec,
                    Arguments = $"-q -c 1 -r {TargetSampleRate} -b 16 -e signed-integer -t raw -",
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                };
            }
            else
            {
                OnLog?.Invoke("Audio: Neither bundled 'glyphix-mac-audio' nor 'ffmpeg'/'sox' found.");
                return false;
            }

            try
            {
                var proc = Process.Start(psi);
                if (proc == null)
                {
                    OnLog?.Invoke("Audio: Failed to start macOS CoreAudio capture process.");
                    return false;
                }

                _captureProc = proc;
                _captureCts = new CancellationTokenSource();
                var token = _captureCts.Token;

                OnLog?.Invoke($"Audio: macOS capture started on '{device?.FriendlyName ?? "Mac System Audio"}' ({TargetSampleRate} Hz mono via {Path.GetFileName(psi.FileName)}).");
                Task.Run(() =>
                {
                    try
                    {
                        string? line;
                        while ((line = proc.StandardError.ReadLine()) != null)
                        {
                            if (!string.IsNullOrWhiteSpace(line))
                                OnLog?.Invoke($"Audio: {line.Trim()}");
                        }
                    }
                    catch { }
                }, token);
                Task.Run(() => CaptureLoop(proc, token), token);
                return true;
            }
            catch (Exception ex)
            {
                OnLog?.Invoke($"Audio: macOS capture error: {ex.Message}");
                Stop();
                return false;
            }
        }

        private void CaptureLoop(Process proc, CancellationToken ct)
        {
            const int chunkBytes = StreamChunkSamples * 2;
            byte[] buffer = new byte[chunkBytes];
            var stream = proc.StandardOutput.BaseStream;

            try
            {
                while (!ct.IsCancellationRequested && !proc.HasExited)
                {
                    int offset = 0;
                    while (offset < chunkBytes && !ct.IsCancellationRequested)
                    {
                        int read = stream.Read(buffer, offset, chunkBytes - offset);
                        if (read <= 0) return;
                        offset += read;
                    }

                    var chunkHandler = OnPcmChunkReady;
                    if (chunkHandler != null)
                    {
                        byte[] packet = new byte[chunkBytes];
                        Buffer.BlockCopy(buffer, 0, packet, 0, chunkBytes);
                        chunkHandler(packet);
                    }

                    ProcessIncomingPcm16(buffer, chunkBytes, TargetSampleRate);
                }
            }
            catch (Exception ex)
            {
                if (!ct.IsCancellationRequested) OnLog?.Invoke($"Audio: Capture ended ({ex.Message}).");
            }
        }

        private void OnNativePcmData(IntPtr dataPtr, int byteLength)
        {
            if (!_inProcessActive || dataPtr == IntPtr.Zero || byteLength <= 0) return;

            byte[] packet = new byte[byteLength];
            Marshal.Copy(dataPtr, packet, 0, byteLength);

            int peak = 0;
            int sampleCount = byteLength / 2;
            for (int i = 0; i < sampleCount; i++)
            {
                short s = (short)(packet[i * 2] | (packet[i * 2 + 1] << 8));
                int a = s == short.MinValue ? 32767 : Math.Abs((int)s);
                if (a > peak) peak = a;
            }

            long count = Interlocked.Increment(ref _captureChunksCount);
            int curMax;
            do
            {
                curMax = _capturePeakInt16;
                if (peak <= curMax) break;
            } while (Interlocked.CompareExchange(ref _capturePeakInt16, peak, curMax) != curMax);

            long nowTicks = DateTime.UtcNow.Ticks;
            if (nowTicks - _lastCaptureDiagUtcTicks >= TimeSpan.FromSeconds(4).Ticks)
            {
                _lastCaptureDiagUtcTicks = nowTicks;
                int windowPeak = Interlocked.Exchange(ref _capturePeakInt16, 0);
                float peakNorm = windowPeak / 32768f;
                OnLog?.Invoke($"Audio: Captured {count} chunks @ {TargetSampleRate} Hz (recent peak={peakNorm:0.000}).");
                if (windowPeak == 0 && _activeDeviceSpec == "system" && !_silenceHintLogged)
                {
                    _silenceHintLogged = true;
                    OnLog?.Invoke("Audio: System tap is currently silent (peak=0.000). Play audio on Mac and verify 'Glyphix Desktop Companion' is enabled under System Settings -> Privacy & Security -> Screen & System Audio Recording -> System Audio Recording Only.");
                }
            }

            var chunkHandler = OnPcmChunkReady;
            chunkHandler?.Invoke(packet);
            ProcessIncomingPcm16(packet, byteLength, TargetSampleRate);
        }

        public void Stop()
        {
            if (_inProcessActive)
            {
                _inProcessActive = false;
                try { glyphix_audio_stop(); } catch { }
                _pinnedPcmCb = null;
                _pinnedLogCb = null;
            }
            try { _captureCts?.Cancel(); } catch { }
            var proc = _captureProc;
            _captureProc = null;
            if (proc != null)
            {
                try { if (!proc.HasExited) proc.Kill(entireProcessTree: true); } catch { }
                try { proc.Dispose(); } catch { }
            }
            _captureCts?.Dispose();
            _captureCts = null;
        }

        public void ProcessIncomingPcm16(byte[] buffer, int length, int sampleRate = TargetSampleRate)
        {
            int sampleCount = length / 2;
            if (sampleCount <= 0) return;

            float[] mono = new float[sampleCount];
            for (int i = 0; i < sampleCount; i++)
            {
                short s = (short)(buffer[i * 2] | (buffer[i * 2 + 1] << 8));
                mono[i] = s / 32768f;
            }

            AnalyzeMonoSamples(mono, sampleRate);
        }

        private void AnalyzeMonoSamples(float[] mono, int sampleRate)
        {
            AudioAnalysisFrame? frame = null;

            lock (_dspLock)
            {
                double sumSq = 0;
                float peak = 0f;
                for (int i = 0; i < mono.Length; i++)
                {
                    float s = mono[i];
                    sumSq += s * s;
                    float abs = MathF.Abs(s);
                    if (abs > peak) peak = abs;

                    _ringBuffer[_ringWritePos] = s;
                    _ringWritePos = (_ringWritePos + 1) & (FftSize - 1);
                }

                long nowTicks = DateTime.UtcNow.Ticks;
                if (nowTicks - _lastAnalysisTicks < MinAnalysisIntervalTicks)
                    return;
                _lastAnalysisTicks = nowTicks;

                float rms = MathF.Sqrt((float)(sumSq / Math.Max(1, mono.Length)));

                for (int i = 0; i < FftSize; i++)
                {
                    int srcIdx = (_ringWritePos + i) & (FftSize - 1);
                    _fftReal[i] = _ringBuffer[srcIdx] * _hanningWindow[i];
                    _fftImag[i] = 0f;
                }

                FastFft.ComputeInPlace(_fftReal, _fftImag);

                int halfSize = FftSize / 2;
                float scale = 1.0f / (FftSize / 2f);
                for (int i = 0; i < halfSize; i++)
                {
                    float re = _fftReal[i];
                    float im = _fftImag[i];
                    _magnitudes[i] = MathF.Sqrt(re * re + im * im) * scale;
                }

                float[] spectrum = new float[64];
                const double minFreq = 40.0;
                const double maxFreq = 15000.0;
                double logStep = Math.Pow(maxFreq / minFreq, 1.0 / 63.0);
                double hzPerBin = sampleRate / (double)FftSize;

                for (int i = 0; i < 64; i++)
                {
                    double targetFreq = minFreq * Math.Pow(logStep, i);
                    double exactBin = Math.Clamp(targetFreq / hzPerBin, 0.0, halfSize - 1.0001);
                    int b0 = (int)exactBin;
                    int b1 = Math.Min(b0 + 1, halfSize - 1);
                    float frac = (float)(exactBin - b0);
                    spectrum[i] = _magnitudes[b0] * (1f - frac) + _magnitudes[b1] * frac;
                }

                float sensitivity = _sensitivity;
                float decay = _decayRate;
                float rawLevel = Math.Clamp((rms * 2.8f * 0.75f + peak * 1.5f * 0.25f) * sensitivity, 0f, 1f);
                float energy = Math.Clamp(rawLevel * 1.2f, 0f, 1f);
                float pulse = Math.Clamp(_bassEngine.Process(_magnitudes, sampleRate, decay) * sensitivity, 0f, 1f);

                frame = new AudioAnalysisFrame(spectrum, rawLevel, energy, pulse);
            }

            if (frame.HasValue) OnAudioAnalyzed?.Invoke(frame.Value);
        }

        public static List<AudioDeviceInfo> GetOutputDevices()
        {
            var result = new List<AudioDeviceInfo>();
            if (OperatingSystem.IsMacOS() && HasInProcessAudioDylib())
            {
                try
                {
                    byte[] buf = new byte[16384];
                    int written = glyphix_audio_list_devices(buf, buf.Length);
                    if (written > 0)
                    {
                        string text = Encoding.UTF8.GetString(buf, 0, written);
                        foreach (string rawLine in text.Split('\n'))
                        {
                            string line = rawLine.Trim();
                            if (string.IsNullOrEmpty(line)) continue;
                            string[] parts = line.Split('|');
                            if (parts.Length >= 3)
                            {
                                string id = parts[0].Trim();
                                string name = parts[1].Trim();
                                bool isDefault = parts[2].Trim() == "1";
                                if (!string.IsNullOrEmpty(id) && !string.IsNullOrEmpty(name))
                                    result.Add(new AudioDeviceInfo(id, name, isDefault));
                            }
                        }
                        if (result.Count > 0)
                            return result.OrderByDescending(d => d.Id == "system").ThenByDescending(d => d.IsDefault).ToList();
                    }
                }
                catch { }
            }

            string? nativeHelper = FindNativeAudioHelper();
            if (nativeHelper != null && OperatingSystem.IsMacOS())
            {
                string stdout = RunStdout(nativeHelper, "--list");
                foreach (string rawLine in stdout.Split('\n'))
                {
                    string line = rawLine.Trim();
                    if (string.IsNullOrEmpty(line)) continue;
                    string[] parts = line.Split('|');
                    if (parts.Length >= 3)
                    {
                        string id = parts[0].Trim();
                        string name = parts[1].Trim();
                        bool isDefault = parts[2].Trim() == "1";
                        if (!string.IsNullOrEmpty(id) && !string.IsNullOrEmpty(name))
                            result.Add(new AudioDeviceInfo(id, name, isDefault));
                    }
                }
                if (result.Count > 0)
                    return result.OrderByDescending(d => d.Id == "system").ThenByDescending(d => d.IsDefault).ToList();
            }

            string? ffmpeg = FindMacBinary("ffmpeg");

            if (ffmpeg != null && OperatingSystem.IsMacOS())
            {
                string stderr = RunStderr(ffmpeg, "-f avfoundation -list_devices true -i \"\"");
                bool inAudioSection = false;
                var rx = new Regex(@"\[(\d+)\]\s+(.+)$");

                foreach (string rawLine in stderr.Split('\n'))
                {
                    string line = rawLine.Trim();
                    if (line.Contains("AVFoundation audio devices:", StringComparison.OrdinalIgnoreCase))
                    {
                        inAudioSection = true;
                        continue;
                    }
                    if (!inAudioSection) continue;

                    var m = rx.Match(line);
                    if (m.Success)
                    {
                        string idx = m.Groups[1].Value;
                        string name = m.Groups[2].Value.Trim();
                        bool isLoopback = name.Contains("BlackHole", StringComparison.OrdinalIgnoreCase) ||
                                          name.Contains("Loopback", StringComparison.OrdinalIgnoreCase) ||
                                          name.Contains("Soundflower", StringComparison.OrdinalIgnoreCase) ||
                                          name.Contains("VB-Cable", StringComparison.OrdinalIgnoreCase);
                        result.Add(new AudioDeviceInfo(idx, name, isLoopback));
                    }
                }
            }

            if (result.Count == 0)
            {
                result.Add(new AudioDeviceInfo("system", "Mac System Audio (Direct CoreAudio Tap)", true));
            }

            return result.OrderByDescending(d => d.IsDefault).ToList();
        }

        private static string RunStdout(string fileName, string args)
        {
            try
            {
                using var p = Process.Start(new ProcessStartInfo
                {
                    FileName = fileName,
                    Arguments = args,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                });
                if (p == null) return string.Empty;
                string output = p.StandardOutput.ReadToEnd();
                p.WaitForExit(2000);
                return output;
            }
            catch { return string.Empty; }
        }

        private static bool HasInProcessAudioDylib()
        {
            string? procDir = Path.GetDirectoryName(Environment.ProcessPath);
            string[] candidates =
            {
                procDir != null ? Path.Combine(procDir, "libGlyphixMacAudio.dylib") : string.Empty,
                Path.Combine(AppContext.BaseDirectory, "libGlyphixMacAudio.dylib"),
            };
            foreach (string c in candidates)
            {
                if (!string.IsNullOrEmpty(c) && File.Exists(c)) return true;
            }
            return false;
        }

        private static string? FindNativeAudioHelper()
        {
            string? procDir = Path.GetDirectoryName(Environment.ProcessPath);
            string[] candidates =
            {
                procDir != null ? Path.Combine(procDir, "glyphix-mac-audio") : string.Empty,
                Path.Combine(AppContext.BaseDirectory, "glyphix-mac-audio"),
            };
            foreach (string c in candidates)
            {
                if (!string.IsNullOrEmpty(c) && File.Exists(c)) return c;
            }
            return null;
        }

        private static string RunStderr(string fileName, string args)
        {
            try
            {
                using var p = Process.Start(new ProcessStartInfo
                {
                    FileName = fileName,
                    Arguments = args,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                });
                if (p == null) return string.Empty;
                string err = p.StandardError.ReadToEnd();
                p.WaitForExit(2000);
                return err;
            }
            catch { return string.Empty; }
        }

        private static string? FindMacBinary(string name)
        {
            string home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            string[] extraDirs =
            {
                "/opt/homebrew/bin",
                "/usr/local/bin",
                Path.Combine(home, "homebrew", "bin"),
                "/usr/bin",
                "/bin"
            };
            var dirs = (Environment.GetEnvironmentVariable("PATH") ?? string.Empty)
                .Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries)
                .Concat(extraDirs);
            foreach (string dir in dirs)
            {
                string full = Path.Combine(dir, name);
                if (File.Exists(full)) return full;
            }
            return null;
        }

        public void Dispose() => Stop();
    }
}
