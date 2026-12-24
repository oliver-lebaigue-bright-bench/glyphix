using System;

namespace GlyphixDesktopCompanion
{
    /// <summary>
    /// Pure managed radix-2 Cooley-Tukey FFT (no Windows/NAudio dependency) for Linux & macOS.
    /// </summary>
    public static class FastFft
    {
        public static void ComputeInPlace(float[] real, float[] imag)
        {
            int n = real.Length;
            int j = 0;
            for (int i = 1; i < n; i++)
            {
                int bit = n >> 1;
                while ((j & bit) != 0)
                {
                    j ^= bit;
                    bit >>= 1;
                }
                j ^= bit;

                if (i < j)
                {
                    (real[i], real[j]) = (real[j], real[i]);
                    (imag[i], imag[j]) = (imag[j], imag[i]);
                }
            }

            for (int len = 2; len <= n; len <<= 1)
            {
                double ang = -2.0 * Math.PI / len;
                float wlenRe = (float)Math.Cos(ang);
                float wlenIm = (float)Math.Sin(ang);

                int half = len >> 1;
                for (int i = 0; i < n; i += len)
                {
                    float wRe = 1f;
                    float wIm = 0f;
                    for (int k = 0; k < half; k++)
                    {
                        int uIdx = i + k;
                        int vIdx = uIdx + half;

                        float uRe = real[uIdx];
                        float uIm = imag[uIdx];
                        float vRe = real[vIdx] * wRe - imag[vIdx] * wIm;
                        float vIm = real[vIdx] * wIm + imag[vIdx] * wRe;

                        real[uIdx] = uRe + vRe;
                        imag[uIdx] = uIm + vIm;
                        real[vIdx] = uRe - vRe;
                        imag[vIdx] = uIm - vIm;

                        float nextWRe = wRe * wlenRe - wIm * wlenIm;
                        wIm = wRe * wlenIm + wIm * wlenRe;
                        wRe = nextWRe;
                    }
                }
            }
        }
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
