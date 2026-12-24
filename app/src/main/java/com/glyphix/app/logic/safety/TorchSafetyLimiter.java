package com.glyphix.app.logic.safety;

/** A conservative precaution against rapid changes, not a medical safety guarantee. */
public final class TorchSafetyLimiter {
    private static final long MIN_NONZERO_CHANGE_MS = 500;
    private long lastNonzeroAttempt = -1;

    /** Record attempted nonzero changes. Turning off must always bypass this limiter. */
    public synchronized boolean allowNonzeroChange(long nowMs) {
        if (nowMs < 0 || (lastNonzeroAttempt >= 0 && (nowMs < lastNonzeroAttempt || nowMs-lastNonzeroAttempt < MIN_NONZERO_CHANGE_MS))) return false;
        lastNonzeroAttempt = nowMs;
        return true;
    }

    /** Only actual hardware-supported strength is considered. Binary hardware cannot dim. */
    public static int capStrength(int requested, int actualMax) {
        if (requested <= 0 || actualMax <= 0) return 0;
        int cap=Math.max(1,(int)Math.floor(actualMax*0.30));
        return Math.min(requested,cap);
    }
}
