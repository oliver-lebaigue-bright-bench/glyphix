package com.glyphix.app.logic.safety;

/**
 * Session-local monotonic deadline for the audio-reactive torch. A stopped
 * source must not leave the last nonzero level on. This is a conservative
 * software safeguard, not a medical or hardware safety certification.
 */
public final class TorchFrameWatchdog {
    public static final long FIRST_FRAME_TIMEOUT_MS = 1500L;
    public static final long FRAME_TIMEOUT_MS = 750L;
    public static final long CHECK_INTERVAL_MS = 100L;
    private boolean armed, seenFrame;
    private long anchorMs, lastCheckMs;

    /** Only the explicitly confirmed capture path may arm; repeat calls never extend a deadline. */
    public synchronized boolean armIfIdle(long nowMs) {
        if (nowMs < 0) { reset(); return false; }
        if (armed) return !shouldStop(nowMs);
        armed = true;
        seenFrame = false;
        anchorMs = lastCheckMs = nowMs;
        return true;
    }

    /** Old/future frames and clock regressions cannot keep a torch armed. */
    public synchronized boolean acceptFrame(long presentationMs, long nowMs) {
        if (!armed || shouldStop(nowMs)) return false;
        if (presentationMs < 0 || presentationMs > nowMs || nowMs-presentationMs >= FRAME_TIMEOUT_MS
                || (seenFrame && presentationMs < anchorMs)) {
            reset(); return false;
        }
        seenFrame = true;
        anchorMs = presentationMs; // The frame's due time, not the time a delayed callback finally ran.
        return true;
    }

    /** True exactly when an armed session crosses its deadline or the monotonic clock regresses. */
    public synchronized boolean shouldStop(long nowMs) {
        if (!armed) return false;
        if (nowMs < lastCheckMs || nowMs-anchorMs >= (seenFrame ? FRAME_TIMEOUT_MS : FIRST_FRAME_TIMEOUT_MS)) {
            reset(); return true;
        }
        lastCheckMs = nowMs;
        return false;
    }

    public synchronized boolean isArmed() { return armed; }
    public synchronized void reset() { armed = false; seenFrame = false; anchorMs = lastCheckMs = 0L; }
}
