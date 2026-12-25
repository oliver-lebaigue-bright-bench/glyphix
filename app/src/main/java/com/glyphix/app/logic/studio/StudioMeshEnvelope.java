package com.glyphix.app.logic.studio;

import java.util.Arrays;

/** A bounded visual-only timeline show for paired screen previews; no physical-light commands. */
public final class StudioMeshEnvelope {
    public static final long INTERVAL_MS = 500;
    public static final long MAX_SHOW_MS = 15 * 60 * 1000;
    public static final float MAX_LEVEL = .35f, MAX_DELTA = .08f;
    private final LightTimeline timeline;
    private final float[] current = new float[8];
    private long last = -1;
    public StudioMeshEnvelope(LightTimeline timeline) {
        if (timeline == null) throw new IllegalArgumentException("Missing show");
        this.timeline = timeline;
    }
    public long durationMs() { return Math.min(timeline.durationMs(), MAX_SHOW_MS); }
    public boolean finished(long elapsed) { return elapsed < 0 || elapsed >= durationMs(); }
    public float[] sample(long elapsed) {
        if (finished(elapsed) || (last >= 0 && elapsed < last)) { reset(); return current.clone(); }
        if (last >= 0 && elapsed-last < INTERVAL_MS) return current.clone();
        float[] target = new float[8];
        float[] lanes = timeline.previewAt(elapsed);
        for (int i=0;i<lanes.length;i++) {
            int group=(int)((long)i*8/lanes.length);
            float level=lanes[i];
            if (Float.isFinite(level)) target[group]=Math.max(target[group],Math.max(0,Math.min(MAX_LEVEL,level*MAX_LEVEL)));
        }
        for (int i=0;i<8;i++) current[i] += Math.max(-MAX_DELTA, Math.min(MAX_DELTA,target[i]-current[i]));
        last=elapsed;
        return current.clone();
    }
    public void reset() { Arrays.fill(current,0);last=-1; }
}
