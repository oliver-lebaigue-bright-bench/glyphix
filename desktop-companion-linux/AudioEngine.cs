using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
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
        public string DisplayName => IsDefault ? $"{FriendlyName} (Default)" : FriendlyName;

        public AudioDeviceInfo(string id, string friendlyName, bool isDefault)
        {
            Id = id;
            FriendlyName = friendlyName;
            IsDefault = isDefault;
        }

        public override string ToString() => DisplayName;
    }

    /// <summary>
    /// Native Linux PipeWire / PulseAudio loopback audio capture engine using pactl + parec / pw-record.
    /// Captures 48 kHz mono 16-bit PCM directly from monitor sources for zero-latency FFT and UDP streaming.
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

            string sourceId = string.IsNullOrWhiteSpace(device?.Id) ? "@DEFAULT_MONITOR@" : device.Id;
            string? parec = FindBinary("parec");
            string? pwRecord = FindBinary("pw-record");

            ProcessStartInfo psi;
            if (parec != null)
            {
                psi = new ProcessStartInfo
                {
                    FileName = parec,
                    Arguments = $"--format=s16le --rate={TargetSampleRate} --channels=1 --latency-msec=12 -d \"{sourceId}\"",
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                };
            }
            else if (pwRecord != null)
            {
                string targetArg = sourceId == "@DEFAULT_MONITOR@" ? "" : $"--target=\"{sourceId}\" ";
                psi = new ProcessStartInfo
                {
                    FileName = pwRecord,
                    Arguments = $"{targetArg}--rate={TargetSampleRate} --channels=1 --format=s16 -",
                    RedirectStandardOutput = true,
                    RedirectStandardError = true,
                    UseShellExecute = false,
                    CreateNoWindow = true
                };
            }
            else
            {
                OnLog?.Invoke("Audio: Neither 'parec' (pipewire-pulse / pulseaudio-utils) nor 'pw-record' was found in PATH.");
                return false;
            }

            try
            {
                var proc = Process.Start(psi);
                if (proc == null)
                {
                    OnLog?.Invoke("Audio: Failed to launch loopback capture process.");
                    return false;
                }

                _captureProc = proc;
                _captureCts = new CancellationTokenSource();
                var token = _captureCts.Token;

                OnLog?.Invoke($"Audio: Linux loopback started on '{device?.FriendlyName ?? "Default Monitor"}' ({TargetSampleRate} Hz mono via {Path.GetFileName(psi.FileName)}).");

                Task.Run(() => CaptureLoop(proc, token), token);
                return true;
            }
            catch (Exception ex)
            {
                OnLog?.Invoke($"Audio: Loopback launch error: {ex.Message}");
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
                if (!ct.IsCancellationRequested)
                {
                    OnLog?.Invoke($"Audio: Capture stream ended ({ex.Message}).");
                }
            }
        }

        public void Stop()
        {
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

            if (frame.HasValue)
            {
                OnAudioAnalyzed?.Invoke(frame.Value);
            }
        }

        public static List<AudioDeviceInfo> GetOutputDevices()
        {
            var result = new List<AudioDeviceInfo>();
            string? pactl = FindBinary("pactl");

            if (pactl != null)
            {
                string defaultSink = RunQuick(pactl, "get-default-sink").Trim();
                string defaultMonitor = string.IsNullOrWhiteSpace(defaultSink) ? "" : $"{defaultSink}.monitor";

                string raw = RunQuick(pactl, "list short sources");
                foreach (string line in raw.Split('\n', StringSplitOptions.RemoveEmptyEntries))
                {
                    string[] parts = line.Split('\t', StringSplitOptions.RemoveEmptyEntries);
                    if (parts.Length < 2) continue;
                    string srcName = parts[1].Trim();
                    bool isMonitor = srcName.EndsWith(".monitor", StringComparison.OrdinalIgnoreCase);
                    if (!isMonitor) continue;

                    string friendly = FormatPulseName(srcName);
                    bool isDef = string.Equals(srcName, defaultMonitor, StringComparison.OrdinalIgnoreCase);
                    result.Add(new AudioDeviceInfo(srcName, friendly, isDef));
                }
            }

            if (result.Count == 0)
            {
                result.Add(new AudioDeviceInfo("@DEFAULT_MONITOR@", "System Default Output Monitor (PipeWire/Pulse)", true));
            }

            return result.OrderByDescending(d => d.IsDefault).ToList();
        }

        private static string FormatPulseName(string rawName)
        {
            string clean = rawName.Replace(".monitor", "", StringComparison.OrdinalIgnoreCase);
            clean = clean.Replace("alsa_output.", "", StringComparison.OrdinalIgnoreCase);
            clean = clean.Replace("bluez_output.", "Bluetooth · ", StringComparison.OrdinalIgnoreCase);
            clean = clean.Replace('_', ' ').Replace('.', ' ');
            return clean.Length > 46 ? clean[..46] + "…" : clean;
        }

        private static string RunQuick(string fileName, string args)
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
                p.WaitForExit(1500);
                return output;
            }
            catch
            {
                return string.Empty;
            }
        }

        private static string? FindBinary(string name)
        {
            string[] dirs = (Environment.GetEnvironmentVariable("PATH") ?? "/usr/bin:/usr/local/bin:/bin")
                .Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries);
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
