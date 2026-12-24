package com.glyphix.app.logic.mesh;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;

/** Maps a peer's monotonic clock to our own. Samples must come from an authenticated paired session. */
public final class MeshClock {
    private static final long MAX_RTT_US = 500_000;
    private static final int CAPACITY = 12;
    private final List<Sample> samples = new ArrayList<>();
    private static final class Sample {
        final long rtt, offset;
        Sample(long rtt, long offset) { this.rtt = rtt; this.offset = offset; }
    }

    /** Four timestamps: local send, peer receive/send, local receive, all monotonic microseconds. */
    public synchronized boolean observe(long localSend, long peerReceive, long peerSend, long localReceive) {
        if (localSend < 0 || peerReceive < 0 || peerSend < peerReceive || localReceive < localSend) return false;
        long elapsed = localReceive - localSend;
        long processing = peerSend - peerReceive;
        if (processing > elapsed) return false;
        long rtt = elapsed - processing;
        if (rtt > MAX_RTT_US) return false;
        // Mean of two local-peer differences without adding potentially very large timestamps.
        long a = localSend - peerReceive, b = localReceive - peerSend;
        long offset = a / 2 + b / 2 + (a % 2 + b % 2) / 2;
        if (samples.size() == CAPACITY) samples.remove(0);
        samples.add(new Sample(rtt, offset));
        return true;
    }

    public synchronized OptionalLong offsetMicros() {
        if (samples.size() < 3) return OptionalLong.empty();
        List<Sample> byLatency = new ArrayList<>(samples);
        byLatency.sort(Comparator.comparingLong(s -> s.rtt));
        long[] candidates = {byLatency.get(0).offset, byLatency.get(1).offset, byLatency.get(2).offset};
        java.util.Arrays.sort(candidates);
        return OptionalLong.of(candidates[1]);
    }

    public synchronized OptionalLong toLocalMicros(long peerMicros) {
        OptionalLong offset = offsetMicros();
        if (peerMicros < 0 || !offset.isPresent()) return OptionalLong.empty();
        try {
            long mapped = Math.addExact(peerMicros, offset.getAsLong());
            return mapped < 0 ? OptionalLong.empty() : OptionalLong.of(mapped);
        } catch (ArithmeticException ex) { return OptionalLong.empty(); }
    }

    public synchronized void reset() { samples.clear(); }
}
