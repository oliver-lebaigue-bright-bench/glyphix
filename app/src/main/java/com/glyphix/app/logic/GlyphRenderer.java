package com.glyphix.app.logic;

import com.glyphix.app.model.DeviceProfile;

import android.util.Log;
import java.util.Arrays;

/**
 * Handles glyph state computation, breathing effects, and frame rendering.
 */
public class GlyphRenderer {

    // Nothing Ketchum SDK hardware brightness range is 0..4095.
    public static final int MAX_BRIGHTNESS = 4095;
    private static final float PEAK_FALLOFF = 0.996f;
    private static final float EPSILON = 0.000001f;
    private static final float SILENCE_THRESHOLD = 0.0005f;
    private static final long BREATH_DELAY_MS = 2500L;

    private float mGamma;
    private float mSpectrumGain = 2.0f;
    private int mMaxBrightness = MAX_BRIGHTNESS;
    private boolean mIdleBreathingEnabled;
    private int mDeviceType;
    private String mIdlePattern = "pulse";

    private static final long PRESET_TRANSITION_MS = 450L;
    private float[] mPrevPresetLightState = new float[0];
    private long mPresetTransitionStartMs = 0L;
    private String mLastPresetKey = "";

    private float[] mCurrentLightState = new float[0];
    private float[] mZonePeaks = new float[0];
    private float[] mDecayedFrequencyState = new float[0];
    private int mLastHash = Integer.MIN_VALUE;
    private long mSilenceStartTimeMs = 0;
    private long mLastFrameMs = 0;
    private float mBreathingEnvelope = 0f;

    public GlyphRenderer(float gamma, boolean idleBreathingEnabled, int deviceType) {
        this.mGamma = gamma;
        this.mIdleBreathingEnabled = idleBreathingEnabled;
        this.mDeviceType = deviceType;
    }

    public void setIdleBreathingEnabled(boolean enabled) {
        mIdleBreathingEnabled = enabled;
        if (!enabled) {
            mSilenceStartTimeMs = 0;
        }
    }

    public void setIdlePattern(String pattern) {
        this.mIdlePattern = pattern;
    }

    public void setStrobeEnabled(boolean enabled) {
        // Compatibility with old callers. Dedicated rapid alternation is disabled in this release.
    }

    public void setGamma(float gamma) {
        mGamma = Math.max(0.2f, Math.min(5.0f, gamma));
        mLastHash = Integer.MIN_VALUE; // Force redraw with new gamma
    }

    public void setSpectrumGain(float gain) {
        mSpectrumGain = Math.max(0.25f, Math.min(12.0f, gain));
        mLastHash = Integer.MIN_VALUE;
    }

    public float getSpectrumGain() {
        return mSpectrumGain;
    }

    public void setMaxBrightness(int brightness) {
        mMaxBrightness = Math.max(0, Math.min(MAX_BRIGHTNESS, brightness));
        mLastHash = Integer.MIN_VALUE;
    }

    public void setDeviceType(int deviceType) {
        this.mDeviceType = deviceType;
        mLastHash = Integer.MIN_VALUE;
    }

    public void resetState(AudioProcessor.VisualizerConfig config) {
        if (config == null) {
            mCurrentLightState = new float[0];
            mZonePeaks = new float[0];
            mDecayedFrequencyState = new float[0];
            mPrevPresetLightState = new float[0];
            mPresetTransitionStartMs = 0L;
            mLastPresetKey = "";
        } else {
            int hardwareCount = DeviceProfile.getLedCount(mDeviceType);
            int targetCount = Math.max(config.zones.length, hardwareCount);
            if (mCurrentLightState.length > 0 && mLastPresetKey != null && !mLastPresetKey.isEmpty() && !mLastPresetKey.equals(config.presetKey)) {
                mPrevPresetLightState = Arrays.copyOf(mCurrentLightState, mCurrentLightState.length);
                mPresetTransitionStartMs = android.os.SystemClock.elapsedRealtime();
            }
            mLastPresetKey = config.presetKey;
            mCurrentLightState = new float[targetCount];
            mZonePeaks = new float[config.zones.length];
            Arrays.fill(mZonePeaks, EPSILON);
            mDecayedFrequencyState = new float[config.uniqueRanges.length];
        }
        mLastHash = Integer.MIN_VALUE;
        mSilenceStartTimeMs = 0;
        mLastFrameMs = 0;
        mBreathingEnvelope = 0f;
    }

    private float[] mNextStateBuffer = new float[0];
    private float[] mZoneStateBuffer = new float[0];
    private float[] mDecayedFreqBuffer = new float[0];
    private int[] mFrameColorsBuffer = new int[0];

    public int[] processFrame(float[] uniqueMagnitudes, AudioProcessor.VisualizerConfig config, long nowMs) {
        if (config == null || uniqueMagnitudes == null) {
            return new int[0];
        }

        try {
            int hardwareCount = DeviceProfile.getLedCount(mDeviceType);
            int outputCount = hardwareCount > 0 ? hardwareCount : config.zones.length;
            if (outputCount <= 0) {
                return new int[0];
            }

            ensureStateArrays(outputCount, config.zones.length, config.uniqueRanges.length);

            // Reuse buffers
            if (mNextStateBuffer.length != outputCount) {
                mNextStateBuffer = new float[outputCount];
            }
            if (mZoneStateBuffer.length != config.zones.length) {
                mZoneStateBuffer = new float[config.zones.length];
            }
            if (mDecayedFreqBuffer.length != config.uniqueRanges.length) {
                mDecayedFreqBuffer = new float[config.uniqueRanges.length];
            }
            if (mFrameColorsBuffer.length != outputCount) {
                mFrameColorsBuffer = new int[outputCount];
            }

            computeNextLightState(uniqueMagnitudes, config, outputCount, mNextStateBuffer);

            // Apply preset gradient transition on addressable bars
            applyPresetGradientTransition(mNextStateBuffer, nowMs);

            // Apply gamma to music state FIRST, before idle breathing, so breathing bypasses gamma
            for (int i = 0; i < mNextStateBuffer.length; i++) {
                mNextStateBuffer[i] = applyGamma(mNextStateBuffer[i]);
            }

            try {
                applyIdleBreathing(mNextStateBuffer, uniqueMagnitudes, nowMs);
            } catch (Exception e) {
                Log.e("GlyphRenderer", "Error applying idle breathing", e);
            }

            System.arraycopy(mNextStateBuffer, 0, mCurrentLightState, 0, Math.min(mNextStateBuffer.length, mCurrentLightState.length));

            buildFrameColors(mNextStateBuffer, outputCount, mFrameColorsBuffer);
            int frameHash = Arrays.hashCode(mFrameColorsBuffer);
            if (frameHash == mLastHash) {
                return null; // No change
            }

            mLastHash = frameHash;
            return mFrameColorsBuffer;
        } catch (Exception e) {
            Log.e("GlyphRenderer", "processFrame failed", e);
            return new int[0];
        }
    }

    public float[] getCurrentLightState() {
        return mCurrentLightState != null ? Arrays.copyOf(mCurrentLightState, mCurrentLightState.length) : new float[0];
    }

    private void computeNextLightState(float[] uniqueMagnitudes, AudioProcessor.VisualizerConfig config, int outputCount, float[] outState) {
        try {
            computeDecayedFrequencyState(uniqueMagnitudes, config, mDecayedFreqBuffer);

            int zoneCount = config.zones.length;
            for (int z = 0; z < zoneCount; z++) {
                float rawZonePeak = 0f;
                int[] overlappingRanges = config.zoneToRangeIndices[z];
                if (overlappingRanges != null) {
                    for (int rangeIndex : overlappingRanges) {
                        if (rangeIndex >= 0 && rangeIndex < mDecayedFreqBuffer.length) {
                            rawZonePeak = Math.max(rawZonePeak, mDecayedFreqBuffer[rangeIndex]);
                        }
                    }
                }

                mZonePeaks[z] = Math.max(rawZonePeak, mZonePeaks[z] * PEAK_FALLOFF);
                if (mZonePeaks[z] < EPSILON) {
                    mZonePeaks[z] = EPSILON;
                }

                // Combine adaptive peak tracking with direct amplitude so quiet passages stay calm
                // and strong beats still reach full brightness cleanly.
                float relative = Math.min(1f, rawZonePeak / mZonePeaks[z]);
                float absolute = Math.min(1f, rawZonePeak);
                float blended = relative * Math.min(1f, absolute * 2.5f + 0.35f);
                float shaped = blended * blended;
                float mapped = applyPercentSlice(shaped, config.zones[z]);
                mZoneStateBuffer[z] = mapped < EPSILON ? 0f : Math.min(1f, mapped);
            }

            mapZonesToHardwareChannels(mZoneStateBuffer, zoneCount, outputCount, mDeviceType, outState);
        } catch (Exception e) {
            Log.e("GlyphRenderer", "computeNextLightState failed", e);
        }
    }

    /**
     * Maps preset zones onto every physical LED channel of the active Nothing device so
     * compact/custom presets (e.g. 5-zone NP1 or 3-zone NP3a) illuminate all strips instead
     * of leaving trailing LEDs dark.
     */
    static void mapZonesToHardwareChannels(
            float[] zoneValues,
            int zoneCount,
            int outputCount,
            int deviceType,
            float[] outState
    ) {
        if (zoneCount <= 0 || outputCount <= 0) {
            Arrays.fill(outState, 0f);
            return;
        }
        if (zoneCount == outputCount) {
            System.arraycopy(zoneValues, 0, outState, 0, outputCount);
            return;
        }
        // Device-aware semantic expansion for compact presets
        if ((deviceType == DeviceProfile.DEVICE_NP3A || deviceType == DeviceProfile.DEVICE_NP3APRO)
                && outputCount == 36 && zoneCount == 3) {
            // Strip C (large, 0..19) = zone 0, Strip A (medium, 20..30) = zone 1, Strip B (small, 31..35) = zone 2
            Arrays.fill(outState, 0, 20, zoneValues[0]);
            Arrays.fill(outState, 20, 31, zoneValues[1]);
            Arrays.fill(outState, 31, 36, zoneValues[2]);
            return;
        }
        if (deviceType == DeviceProfile.DEVICE_NP1 && outputCount == 15 && zoneCount == 5) {
            // np1s: [A1, B1, C1_ring, D1_battery, E1_dot] -> hardware [A1=0, B1=1, C1_1..4=2..5, E1=6, D1_1..8=7..14]
            outState[0] = zoneValues[0];
            outState[1] = zoneValues[1];
            Arrays.fill(outState, 2, 6, zoneValues[2]);
            outState[6] = zoneValues[4];
            Arrays.fill(outState, 7, 15, zoneValues[3]);
            return;
        }
        if (deviceType == DeviceProfile.DEVICE_NP2A && outputCount == 26 && zoneCount == 3) {
            // Large arc (0..23) = zone 0, straight medium (24) = zone 1, tiny dot/arc (25) = zone 2
            Arrays.fill(outState, 0, 24, zoneValues[0]);
            outState[24] = zoneValues[1];
            outState[25] = zoneValues[2];
            return;
        }
        if (zoneCount > outputCount) {
            // Legacy bar presets included the separate red recording indicator.
            if (deviceType == DeviceProfile.DEVICE_NP4A || deviceType == DeviceProfile.DEVICE_NP4B) {
                System.arraycopy(zoneValues, 0, outState, 0, outputCount);
                return;
            }
            // Downsample other oversized custom presets evenly.
            for (int i = 0; i < outputCount; i++) {
                int z = (i * zoneCount) / outputCount;
                outState[i] = zoneValues[Math.min(z, zoneCount - 1)];
            }
            return;
        }
        // Generic upsampling across all hardware channels
        for (int i = 0; i < outputCount; i++) {
            int z = (i * zoneCount) / outputCount;
            outState[i] = zoneValues[Math.min(z, zoneCount - 1)];
        }
    }

    private void computeDecayedFrequencyState(float[] uniqueMagnitudes, AudioProcessor.VisualizerConfig config, float[] outDecayed) {
        int len = mDecayedFrequencyState.length;
        float decay = config.decay;
        // Apply user sensitivity gain ONCE (not squared). Scale gently around 1.0..8.0 slider.
        float effectiveGain = Math.max(0.25f, mSpectrumGain * 0.65f);
        for (int i = 0; i < len; i++) {
            float raw = (i < uniqueMagnitudes.length) ? uniqueMagnitudes[i] : 0f;
            float current = raw * effectiveGain;
            mDecayedFrequencyState[i] = Math.max(mDecayedFrequencyState[i] * decay, current);
            outDecayed[i] = mDecayedFrequencyState[i] < EPSILON ? 0f : mDecayedFrequencyState[i];
        }
    }

    private void applyIdleBreathing(float[] nextState, float[] uniqueMagnitudes, long nowMs) {
        long deltaMs = (mLastFrameMs > 0) ? Math.max(1L, Math.min(200L, nowMs - mLastFrameMs)) : 16L;
        mLastFrameMs = nowMs;

        boolean isSilent = true;
        for (float peak : uniqueMagnitudes) {
            if (peak * mSpectrumGain > SILENCE_THRESHOLD) {
                isSilent = false;
                break;
            }
        }

        if (isSilent) {
            if (mSilenceStartTimeMs == 0) {
                mSilenceStartTimeMs = nowMs;
            }
        } else {
            mSilenceStartTimeMs = 0;
        }

        long silenceDuration = (mSilenceStartTimeMs > 0) ? (nowMs - mSilenceStartTimeMs) : 0;
        boolean shouldBreathe = mIdleBreathingEnabled && (silenceDuration > BREATH_DELAY_MS);
        float targetEnvelope = shouldBreathe ? .4f : 0.0f;

        // Smooth envelope transition
        if (mBreathingEnvelope < targetEnvelope) {
            mBreathingEnvelope += (float) deltaMs / 2500f;
            if (mBreathingEnvelope > targetEnvelope) mBreathingEnvelope = targetEnvelope;
        } else if (mBreathingEnvelope > targetEnvelope) {
            mBreathingEnvelope -= (float) deltaMs / 300f;
            if (mBreathingEnvelope < targetEnvelope) mBreathingEnvelope = targetEnvelope;
        }

        if (mBreathingEnvelope > 0.01f) {
            int zoneCount = nextState.length;
            for (int i = 0; i < zoneCount; i++) {
                float intensity = switch (mIdlePattern) {
                    case "wave", "sweep" -> {
                        double timeProg = (double) (nowMs % 2000L) / 2000L;
                        float phaseShift = (float) i / zoneCount;
                        yield (float) (0.1 + 0.5 * Math.sin(2.0 * Math.PI * (timeProg - phaseShift)));
                    }
                    case "scanner", "circular" -> {
                        double timeProg = (double) (nowMs % 2500L) / 2500L;
                        float scannerPos = (float) (0.5 + 0.5 * Math.sin(2.0 * Math.PI * timeProg));
                        float ledPos = (float) i / zoneCount;
                        float dist = Math.abs(ledPos - scannerPos);
                        yield (float) Math.exp(-dist * dist * 40.0);
                    }
                    case "zebra" -> {
                        double timeProg = (double) (nowMs % 2500L) / 2500L;
                        boolean even = (i % 2 == 0);
                        double sinVal = Math.sin(2.0 * Math.PI * timeProg);
                        yield even ? (float) (0.5 + 0.5 * sinVal) : (float) (0.5 - 0.5 * sinVal);
                    }
                    case "heartbeat" -> {
                        double t = (double) (nowMs % 2000L) / 2000L;
                        float val = 0f;
                        if (t < 0.12) val = (float) Math.sin(Math.PI * t / 0.12);
                        else if (t > 0.22 && t < 0.34) val = (float) Math.sin(Math.PI * (t - 0.22) / 0.12) * 0.7f;
                        yield val;
                    }
                    case "orbit" -> {
                        double t = (double) (nowMs % 3000L) / 3000L;
                        float pos1 = (float) t;
                        float pos2 = 1.0f - (float) t;
                        float ledPos = (float) i / zoneCount;
                        float d1 = Math.abs(ledPos - pos1);
                        float d2 = Math.abs(ledPos - pos2);
                        yield (float) (Math.exp(-d1 * d1 * 60.0) + Math.exp(-d2 * d2 * 60.0));
                    }
                    case "rain" -> {
                        double t = (double) (nowMs % 2000L) / 2000L;
                        float ledPos = (float) i / zoneCount;
                        float dropPos = (float) t;
                        float dist = Math.abs(ledPos - dropPos);
                        yield (float) Math.exp(-dist * dist * 100.0);
                    }
                    default -> {
                        double timeProg = (double) (nowMs % 3000L) / 3000L;
                        float phaseShift = (float) i * 0.02f;
                        yield (float) (0.2 + 0.5 * Math.sin(2.0 * Math.PI * (timeProg + phaseShift) - Math.PI / 2.0));
                    }
                };

                float breathVal = (0.02f + Math.max(0f, intensity) * 0.48f) * mBreathingEnvelope;
                if (nextState[i] < breathVal) {
                    nextState[i] = breathVal;
                }
            }
        }
    }

    private void buildFrameColors(float[] normalizedLightState, int expectedLength, int[] outColors) {
        int count = Math.min(normalizedLightState.length, expectedLength);
        float multiplier = (float) mMaxBrightness;
        for (int i = 0; i < count; i++) {
            int val = (int) (Math.max(0f, Math.min(1f, normalizedLightState[i])) * multiplier);
            outColors[i] = Math.max(0, Math.min(MAX_BRIGHTNESS, val));
        }
    }

    private float applyGamma(float normalizedValue) {
        if (normalizedValue <= 0f) {
            return 0f;
        }
        return (float) Math.pow(Math.min(1f, normalizedValue), mGamma);
    }

    private void ensureStateArrays(int outputCount, int zoneCount, int uniqueRangeCount) {
        if (mCurrentLightState.length == outputCount
                && mZonePeaks.length == zoneCount
                && mDecayedFrequencyState.length == uniqueRangeCount) {
            return;
        }

        mCurrentLightState = new float[outputCount];
        mZonePeaks = new float[zoneCount];
        Arrays.fill(mZonePeaks, EPSILON);
        mDecayedFrequencyState = new float[uniqueRangeCount];
        mLastHash = Integer.MIN_VALUE;
    }

    private static float applyPercentSlice(float normalizedValue, AudioProcessor.ZoneSpec zone) {
        if (!zone.hasPercentSlice()) {
            return normalizedValue;
        }

        float low = Math.min(zone.lowPercent, zone.highPercent);
        float high = Math.max(zone.lowPercent, zone.highPercent);
        float percent = normalizedValue * 100f;

        if (percent <= low) {
            return 0f;
        }
        if (percent >= high || high == low) {
            return 1f;
        }
        return (percent - low) / (high - low);
    }

    private void applyPresetGradientTransition(float[] stateBuffer, long nowMs) {
        if (mPresetTransitionStartMs <= 0L || mPrevPresetLightState.length == 0) return;
        long elapsed = nowMs - mPresetTransitionStartMs;
        if (elapsed < 0L || elapsed >= PRESET_TRANSITION_MS) {
            mPresetTransitionStartMs = 0L;
            mPrevPresetLightState = new float[0];
            return;
        }

        float progress = (float) elapsed / (float) PRESET_TRANSITION_MS;
        applyDeviceGradientTransition(stateBuffer, progress);
    }

    private void applyDeviceGradientTransition(float[] stateBuffer, float progress) {
        switch (mDeviceType) {
            case DeviceProfile.DEVICE_NP2:
                applySegmentGradient(stateBuffer, 3, 18, progress);
                applySegmentGradient(stateBuffer, 25, 32, progress);
                break;
            case DeviceProfile.DEVICE_NP1:
                applySegmentGradient(stateBuffer, 2, 5, progress);
                applySegmentGradient(stateBuffer, 7, 14, progress);
                break;
            case DeviceProfile.DEVICE_NP2A:
                applySegmentGradient(stateBuffer, 0, 23, progress);
                break;
            case DeviceProfile.DEVICE_NP3A:
            case DeviceProfile.DEVICE_NP3APRO:
                applySegmentGradient(stateBuffer, 0, 19, progress);
                applySegmentGradient(stateBuffer, 20, 30, progress);
                applySegmentGradient(stateBuffer, 31, 35, progress);
                break;
            case DeviceProfile.DEVICE_NP4A:
                applySegmentGradient(stateBuffer, 0, 5, progress);
                break;
            case DeviceProfile.DEVICE_NP4B:
                applySegmentGradient(stateBuffer, 0, 3, progress);
                break;
            default:
                break;
        }
    }

    private void applySegmentGradient(float[] stateBuffer, int startZone, int endZone, float progress) {
        int count = endZone - startZone + 1;
        if (count <= 0) return;
        for (int i = startZone; i <= endZone; i++) {
            if (i >= stateBuffer.length) break;
            float prevVal = (i < mPrevPresetLightState.length) ? mPrevPresetLightState[i] : 0f;
            float newVal = stateBuffer[i];

            float segmentFraction = (float) (i - startZone) / (float) Math.max(1, count - 1);
            float waveParam = (progress * 1.5f - segmentFraction * 0.5f);
            float clamped = Math.max(0f, Math.min(1f, waveParam));
            float smoothT = clamped * clamped * (3f - 2f * clamped);

            stateBuffer[i] = prevVal * (1f - smoothT) + newVal * smoothT;
        }
    }
}
