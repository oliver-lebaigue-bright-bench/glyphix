package com.glyphix.app.logic.worlds;

/**
 * Eight normalized visual levels per lane. Not audio samples. Live Mesh v1 supplies a
 * single envelope; represent that as centred mono rather than inventing stereo.
 */
public final class WorldEnvelope {
    public static final int BANDS = 8;
    private static final WorldEnvelope SILENT = new WorldEnvelope(new float[BANDS], new float[BANDS], false);
    private final float[] left;
    private final float[] right;
    private final boolean stereo;
    private WorldEnvelope(float[] left, float[] right, boolean stereo) {
        this.left = normalize(left);
        this.right = normalize(right);
        this.stereo = stereo;
    }
    public static WorldEnvelope silence() { return SILENT; }
    public static WorldEnvelope mono(float[] bands) { return new WorldEnvelope(bands, bands, false); }
    public static WorldEnvelope stereo(float[] left, float[] right) {
        if (left == null || right == null || left.length != BANDS || right.length != BANDS) return silence();
        return new WorldEnvelope(left, right, true);
    }
    private static float[] normalize(float[] values) {
        float[] result = new float[BANDS];
        if (values == null || values.length != BANDS) return result;
        for (int i = 0; i < BANDS; i++) result[i] = finiteUnit(values[i]);
        return result;
    }
    static float finiteUnit(float v) { return Float.isFinite(v) ? Math.max(0, Math.min(1, v)) : 0; }
    public float left(int band) { return left[band]; }
    public float right(int band) { return right[band]; }
    public float combined(int band) { return (left[band] + right[band]) / 2f; }
    public float leftLevel() { return average(left); }
    public float rightLevel() { return average(right); }
    public float energy() { return (leftLevel() + rightLevel()) / 2; }
    public boolean isStereo() { return stereo; }
    public float balance() {
        float l = leftLevel(), r = rightLevel();
        return stereo && l+r > 0.00001f ? (r-l)/(r+l) : 0;
    }
    private static float average(float[] values) {
        float sum = 0; for(float v : values) sum += v; return sum / values.length;
    }
    public static WorldEnvelope sample(float leftLevel, float rightLevel) {
        // Static synthetic visual reference, not a reconstruction of music or sound.
        float[] shape = {.76f,.91f,.64f,.38f,.58f,.41f,.25f,.31f};
        float[] l = new float[BANDS], r = new float[BANDS];
        for (int i=0;i<BANDS;i++) {
            l[i] = shape[i]*finiteUnit(leftLevel);
            r[i] = shape[i]*finiteUnit(rightLevel);
        }
        return stereo(l,r);
    }
}
