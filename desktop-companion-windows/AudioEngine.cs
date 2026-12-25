using System;
using System.Collections.Generic;
using System.Linq;
using NAudio.CoreAudioApi;
using NAudio.Dsp;
using NAudio.Wave;
using Complex = NAudio.Dsp.Complex;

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

    public class AudioEngine : IDisposable
    {
        public const int TargetSampleRate = 48000;
        private const int FftSize = 2048;
        private const int FftLog2 = 11; // log2(2048)
        private const int StreamChunkSamples = 512;

        private readonly object _dspLock = new();
        private readonly float[] _ringBuffer = new float[FftSize];
        private int _ringWritePos;
        private readonly float[] _hanningWindow = new float[FftSize];
        private readonly Complex[] _fftBuffer = new Complex[FftSize];
        private readonly float[] _magnitudes = new float[FftSize / 2];
        private readonly PureBassEngine _bassEngine = new(TargetSampleRate);

        private WasapiLoopbackCapture? _capture;
        private int _captureSampleRate = TargetSampleRate;
        private int _captureChannels = 2;
        private WaveFormatEncoding _captureEncoding = WaveFormatEncoding.IeeeFloat;
        private int _captureBitsPerSample = 32;

        private readonly List<short> _outboundPcmBuffer = new(StreamChunkSamples * 4);
        private double _resamplePhase;
        private float _lastResampleSample;

        private volatile float _sensitivity = 1.0f;
        private volatile float _decayRate = 0.82f;
        private long _lastAnalysisTicks;
        private static readonly long MinAnalysisIntervalTicks = TimeSpan.FromMilliseconds(20).Ticks; // ~50 Hz max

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
                _outboundPcmBuffer.Clear();
                _resamplePhase = 0;
                _lastResampleSample = 0f;
                _lastAnalysisTicks = 0;
                _bassEngine.Reset(sampleRate);
            }
        }

        public void StartLoopback(MMDevice device)
        {
            Stop();

            _capture = new WasapiLoopbackCapture(device);
            var wf = _capture.WaveFormat;
            _captureSampleRate = wf.SampleRate;
            _captureChannels = Math.Max(1, wf.Channels);
            _captureEncoding = wf.Encoding;
            _captureBitsPerSample = wf.BitsPerSample;

            ResetDsp(_captureSampleRate);

            _capture.DataAvailable += OnCaptureDataAvailable;
            _capture.RecordingStopped += OnCaptureStopped;
            _capture.StartRecording();

            OnLog?.Invoke($"Audio: Loopback started on '{device.FriendlyName}' ({_captureSampleRate} Hz, {_captureChannels}ch, {_captureBitsPerSample}-bit {_captureEncoding}).");
        }

        public void Stop()
        {
            var cap = _capture;
            _capture = null;
            if (cap != null)
            {
                cap.DataAvailable -= OnCaptureDataAvailable;
                cap.RecordingStopped -= OnCaptureStopped;
                try { cap.StopRecording(); } catch { }
                try { cap.Dispose(); } catch { }
            }
        }

        /// <summary>
        /// Feeds mono 16-bit signed little-endian PCM bytes received over UDP (Phone -> PC)
        /// directly into the FFT, RMS/peak, and bass pulse analyzer.
        /// </summary>
        public void ProcessIncomingPcm16(byte[] buffer, int length, int sampleRate = TargetSampleRate)
        {
            if (buffer == null || length > buffer.Length || !LocalPcmPolicy.IsPcmLength(length)) return;
            int sampleCount = length / 2;

            float[] mono = new float[sampleCount];
            for (int i = 0; i < sampleCount; i++)
            {
                short s = (short)(buffer[i * 2] | (buffer[i * 2 + 1] << 8));
                mono[i] = s / 32768f;
            }

            AnalyzeMonoSamples(mono, sampleRate);
        }

        private void OnCaptureStopped(object? sender, StoppedEventArgs e)
        {
            if (e.Exception != null)
            {
                OnLog?.Invoke($"Audio capture stopped with error: {e.Exception.Message}");
            }
        }

        private void OnCaptureDataAvailable(object? sender, WaveInEventArgs e)
        {
            if (e.BytesRecorded <= 0) return;

            int bytesPerSample = Math.Max(1, _captureBitsPerSample / 8);
            int frameBytes = bytesPerSample * _captureChannels;
            int frameCount = e.BytesRecorded / frameBytes;
            if (frameCount <= 0) return;

            float[] mono = new float[frameCount];
            byte[] buf = e.Buffer;

            for (int i = 0; i < frameCount; i++)
            {
                float sum = 0f;
                int frameOffset = i * frameBytes;
                for (int c = 0; c < _captureChannels; c++)
                {
                    int idx = frameOffset + c * bytesPerSample;
                    if (bytesPerSample == 4 && _captureEncoding == WaveFormatEncoding.IeeeFloat)
                    {
                        sum += BitConverter.ToSingle(buf, idx);
                    }
                    else if (bytesPerSample == 4)
                    {
                        sum += BitConverter.ToInt32(buf, idx) / 2147483648f;
                    }
                    else if (bytesPerSample == 2)
                    {
                        sum += BitConverter.ToInt16(buf, idx) / 32768f;
                    }
                    else if (bytesPerSample == 3)
                    {
                        int sample24 = buf[idx] | (buf[idx + 1] << 8) | ((sbyte)buf[idx + 2] << 16);
                        sum += sample24 / 8388608f;
                    }
                }
                mono[i] = Math.Clamp(sum / _captureChannels, -1f, 1f);
            }

            // Stream resampled 48 kHz mono Int16 chunks to Phone if subscribed
            var chunkHandler = OnPcmChunkReady;
            if (chunkHandler != null)
            {
                EmitResampledPcmChunks(mono, _captureSampleRate, chunkHandler);
            }

            AnalyzeMonoSamples(mono, _captureSampleRate);
        }

        private void EmitResampledPcmChunks(float[] mono, int inputRate, Action<byte[]> onChunk)
        {
            if (inputRate == TargetSampleRate)
            {
                for (int i = 0; i < mono.Length; i++)
                {
                    _outboundPcmBuffer.Add(FloatToInt16(mono[i]));
                }
            }
            else
            {
                double step = (double)inputRate / TargetSampleRate;
                int len = mono.Length;

                while (_resamplePhase < len)
                {
                    int idx0 = (int)Math.Floor(_resamplePhase);
                    double frac = _resamplePhase - idx0;
                    float s0 = idx0 < 0 ? _lastResampleSample : mono[idx0];
                    float s1 = (idx0 + 1 < len) ? mono[idx0 + 1] : mono[len - 1];
                    float interp = (float)(s0 + (s1 - s0) * frac);
                    _outboundPcmBuffer.Add(FloatToInt16(interp));
                    _resamplePhase += step;
                }

                _resamplePhase -= len;
                _lastResampleSample = mono[len - 1];
            }

            while (_outboundPcmBuffer.Count >= StreamChunkSamples)
            {
                byte[] packet = new byte[StreamChunkSamples * 2];
                for (int i = 0; i < StreamChunkSamples; i++)
                {
                    short sample = _outboundPcmBuffer[i];
                    packet[i * 2] = (byte)(sample & 0xFF);
                    packet[i * 2 + 1] = (byte)((sample >> 8) & 0xFF);
                }
                _outboundPcmBuffer.RemoveRange(0, StreamChunkSamples);
                onChunk(packet);
            }
        }

        private static short FloatToInt16(float sample)
        {
            float clamped = Math.Clamp(sample, -1f, 1f);
            int scaled = (int)MathF.Round(clamped * 32767f);
            return (short)Math.Clamp(scaled, short.MinValue, short.MaxValue);
        }

        private void AnalyzeMonoSamples(float[] mono, int sampleRate)
        {
            AudioAnalysisFrame? frame = null;

            lock (_dspLock)
            {
                // Time-domain RMS and Peak on the incoming audio hop (NOT post-FFT)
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
                {
                    return;
                }
                _lastAnalysisTicks = nowTicks;

                float rms = MathF.Sqrt((float)(sumSq / Math.Max(1, mono.Length)));

                // Copy sliding ring buffer in chronological order with Hanning window
                for (int i = 0; i < FftSize; i++)
                {
                    int srcIdx = (_ringWritePos + i) & (FftSize - 1);
                    _fftBuffer[i].X = _ringBuffer[srcIdx] * _hanningWindow[i];
                    _fftBuffer[i].Y = 0f;
                }

                FastFourierTransform.FFT(true, FftLog2, _fftBuffer);

                int halfSize = FftSize / 2;
                float scale = 1.0f / (FftSize / 2f);
                for (int i = 0; i < halfSize; i++)
                {
                    float re = _fftBuffer[i].X;
                    float im = _fftBuffer[i].Y;
                    _magnitudes[i] = MathF.Sqrt(re * re + im * im) * scale;
                }

                // Map to 64 log-spaced bins (40 Hz - 15 kHz) with linear interpolation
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

        public void Dispose()
        {
            Stop();
        }

        public static List<AudioDeviceInfo> GetOutputDevices()
        {
            var result = new List<AudioDeviceInfo>();
            try
            {
                using var enumerator = new MMDeviceEnumerator();
                string? defaultId = null;
                try
                {
                    using var def = enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
                    defaultId = def?.ID;
                }
                catch { }

                foreach (var dev in enumerator.EnumerateAudioEndPoints(DataFlow.Render, DeviceState.Active))
                {
                    result.Add(new AudioDeviceInfo(dev.ID, dev.FriendlyName, dev.ID == defaultId));
                    dev.Dispose();
                }
            }
            catch { }

            return result;
        }

        public static MMDevice? FindDeviceById(string? deviceId)
        {
            try
            {
                using var enumerator = new MMDeviceEnumerator();
                if (!string.IsNullOrWhiteSpace(deviceId))
                {
                    try
                    {
                        var dev = enumerator.GetDevice(deviceId);
                        if (dev != null && dev.State == DeviceState.Active)
                            return dev;
                        dev?.Dispose();
                    }
                    catch { }
                }
                return enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            }
            catch
            {
                return null;
            }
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

    public class PureBassEngine
    {
        public int SampleRate { get; set; }
        private float _prevBass;
        private float _rollingFloor = 0.002f;
        private float _recentPeak = 0.03f;
        private DateTime _lastBeatTime = DateTime.MinValue;
        private float _smoothVal;

        public PureBassEngine(int sampleRate)
        {
            SampleRate = sampleRate;
        }

        public void Reset(int sampleRate)
        {
            SampleRate = sampleRate;
            _prevBass = 0f;
            _rollingFloor = 0.002f;
            _recentPeak = 0.03f;
            _lastBeatTime = DateTime.MinValue;
            _smoothVal = 0f;
        }

        public float Process(float[] magnitudes, int sampleRate, float decay = 0.82f)
        {
            SampleRate = sampleRate;
            int n = magnitudes.Length;
            double binFreq = (double)sampleRate / (n * 2);

            float subEnergy = 0f;
            float midEnergy = 0f;

            for (int i = 0; i < n; i++)
            {
                double freq = i * binFreq;
                if (freq >= 35.0 && freq <= 110.0) subEnergy += magnitudes[i];
                if (freq >= 300.0 && freq <= 3000.0) midEnergy += magnitudes[i];
            }

            if (midEnergy > subEnergy * 1.5f) subEnergy *= 0.1f;

            _rollingFloor = _rollingFloor * 0.95f + subEnergy * 0.05f;
            _recentPeak = Math.Max(subEnergy, _recentPeak * 0.985f);
            if (_recentPeak < 0.01f) _recentPeak = 0.01f;

            float delta = subEnergy - _prevBass;
            _prevBass = subEnergy;

            var now = DateTime.UtcNow;
            float threshold = Math.Max(0.003f, _rollingFloor * 1.30f);

            if (delta > threshold && subEnergy > 0.004f && (now - _lastBeatTime).TotalSeconds > 0.075)
            {
                _lastBeatTime = now;
                float flash = Math.Clamp(subEnergy / _recentPeak, 0.45f, 1.0f);
                if (flash > _smoothVal) _smoothVal = flash;
            }

            _smoothVal *= Math.Clamp(decay, 0.5f, 0.99f);
            return Math.Clamp(_smoothVal, 0f, 1f);
        }
    }
}
