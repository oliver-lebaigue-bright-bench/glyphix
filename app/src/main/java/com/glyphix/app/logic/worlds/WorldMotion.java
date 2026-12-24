package com.glyphix.app.logic.worlds;

/**
 * Conservative on-screen preview constraint. At most one visual envelope update per
 * 500ms and a bounded ramp. Colour and background are never modulated; only small
 * geometric displacements are driven by this model. Not medical safety certification.
 */
public final class WorldMotion {
    public static final long MIN_INTERVAL_MS = 500L;
    public static final float MAX_LEVEL = .24f;
    public static final float MAX_STEP = .06f;
    public static final float MAX_PAN = .12f;
    public static final float MAX_PAN_STEP = .03f;
    private long lastTime = -1;
    private float[] bands = new float[WorldEnvelope.BANDS];
    private float pan = 0f;

    public static final class Frame {
        private final float[] bands;
        private final float pan;
        private Frame(float[] bands, float pan) { this.bands=bands.clone(); this.pan=pan; }
        public float band(int index) { return bands[index]; }
        public float pan() { return pan; }
        public float energy() { float sum=0; for(float level:bands) sum+=level; return sum/bands.length; }
    }
    public synchronized Frame reset() {
        bands = new float[WorldEnvelope.BANDS]; pan = 0; lastTime = -1;
        return new Frame(bands, pan);
    }
    public synchronized Frame update(WorldEnvelope target, long nowMillis, boolean reduceMotion) {
        if (reduceMotion || nowMillis < 0 || target == null || (lastTime >= 0 && nowMillis < lastTime)) return reset();
        if (lastTime >= 0 && nowMillis-lastTime < MIN_INTERVAL_MS) return new Frame(bands,pan);
        lastTime = nowMillis;
        for(int i=0;i<bands.length;i++) bands[i]=approach(bands[i], target.combined(i)*MAX_LEVEL, MAX_STEP);
        pan = approach(pan,target.balance()*MAX_PAN,MAX_PAN_STEP);
        return new Frame(bands,pan);
    }
    private static float approach(float old,float next,float step) {
        return old + Math.max(-step,Math.min(step,next-old));
    }
}
