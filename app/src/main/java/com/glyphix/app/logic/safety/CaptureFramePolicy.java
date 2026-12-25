package com.glyphix.app.logic.safety;

import java.util.ArrayDeque;

/** A retired capture or preset must never dispatch queued visual frames. */
public final class CaptureFramePolicy {
    public static final int MAX_PENDING = 128;
    private CaptureFramePolicy() {}
    public static boolean current(boolean running, int generation, int activeGeneration, int config, int activeConfig) {
        return running && generation == activeGeneration && config == activeConfig;
    }
    public static <T> void offerBounded(ArrayDeque<T> queue, T frame) {
        while (queue.size() >= MAX_PENDING) queue.removeFirst();
        queue.addLast(frame);
    }
    public static int latency(int value) { return Math.max(0, Math.min(500, value)); }
}
