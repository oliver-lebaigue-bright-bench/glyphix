package com.glyphix.app.logic.mesh;

import java.util.ArrayDeque;

/** A bounded session-local visual envelope queue. Never sends commands to hardware directly. */
public final class MeshPlaybackBuffer {
    private static final int CAPACITY = 64;
    private static final long MAX_FUTURE_US = 500_000;
    private static final long MAX_STALE_US = 250_000;
    private static final class Scheduled {
        final SpectrumFrame frame; final long localTime;
        Scheduled(SpectrumFrame frame, long localTime) { this.frame=frame; this.localTime=localTime; }
    }
    private final ArrayDeque<Scheduled> pending = new ArrayDeque<>();
    private long greatestSequence = -1, greatestPresentation = -1;
    private Scheduled rendered;

    /** The caller must map presentation time using the current authenticated session's clock. */
    public synchronized boolean offer(SpectrumFrame frame, long localPresentationMicros, long nowMicros) {
        if (frame == null || localPresentationMicros < 0 || nowMicros < 0) return false;
        if (frame.sequence() <= greatestSequence || localPresentationMicros < greatestPresentation) return false;
        if (localPresentationMicros > nowMicros && localPresentationMicros - nowMicros > MAX_FUTURE_US) return false;
        if (localPresentationMicros <= nowMicros && nowMicros - localPresentationMicros > MAX_STALE_US) return false;
        if (pending.size() >= CAPACITY) return false;
        pending.addLast(new Scheduled(frame,localPresentationMicros));
        greatestSequence = frame.sequence(); greatestPresentation = localPresentationMicros;
        return true;
    }

    /** Render the newest due envelope, or silence once the stream goes stale. */
    public synchronized float[] poll(long nowMicros) {
        if (nowMicros < 0) return new float[SpectrumFrame.BAND_COUNT];
        while (!pending.isEmpty() && pending.peekFirst().localTime <= nowMicros) rendered = pending.removeFirst();
        if (rendered == null || nowMicros < rendered.localTime || nowMicros-rendered.localTime > MAX_STALE_US)
            return new float[SpectrumFrame.BAND_COUNT];
        return rendered.frame.bands();
    }

    public synchronized void reset() {
        pending.clear(); rendered=null; greatestSequence=-1; greatestPresentation=-1;
    }
}
