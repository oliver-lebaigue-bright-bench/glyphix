package com.glyphix.app.logic.worlds;

/** Local, opt-in stereo preview. Never retains PCM or connects to an output device. */
public final class StereoVisualPreview {
    private static final long INTERVAL_MS = 500, MAX_AGE_MS = 1100;
    private static final int MAX_FFT = 2048;
    private static final double[] EDGES = {0, 60, 120, 250, 500, 1000, 2000, 4000, 96000};
    private static volatile boolean requested;
    private static WorldEnvelope latest;
    private static long timestamp = Long.MIN_VALUE;
    private StereoVisualPreview() {}
    public static boolean requested() { return requested; }
    public static synchronized void setRequested(boolean value) {
        if (requested != value) { requested = value; reset(); }
    }
    public static synchronized void reset() { latest = null; timestamp = Long.MIN_VALUE; }
    /** Called only by the existing local capture worker, with genuinely distinct L/R lanes. */
    public static synchronized void offer(short[] left, short[] right, int rate, long now) {
        if (!requested || left == null || right == null || left.length != right.length || left.length < 64 || left.length > 8192 || rate < 8000 || rate > 192000 || now < 0) { reset(); return; }
        if (timestamp != Long.MIN_VALUE && now >= timestamp && now - timestamp < INTERVAL_MS) return;
        latest = WorldEnvelope.stereo(bands(left, rate), bands(right, rate));
        timestamp = now;
    }
    public static synchronized WorldEnvelope current(long now) {
        if (!requested || latest == null || now < timestamp || now - timestamp > MAX_AGE_MS) return null;
        return latest;
    }
    static float[] bands(short[] samples, int rate) {
        int n = Integer.highestOneBit(Math.min(MAX_FFT, samples.length));
        double[] re = new double[n], im = new double[n];
        // Bounded FFT; use the last complete window and discard every PCM sample after analysis.
        for (int i=0;i<n;i++) re[i] = samples[samples.length-n+i]/32768.0 * (.5-.5*Math.cos(2*Math.PI*i/(n-1)));
        for (int i=1,j=0;i<n;i++) {
            int bit=n>>1; while((j&bit)!=0){ j^=bit; bit>>=1; } j^=bit;
            if(i<j){ double v=re[i];re[i]=re[j];re[j]=v; }
        }
        for(int len=2;len<=n;len<<=1) {
            for(int j=0;j<len/2;j++) {
                double theta=-2*Math.PI*j/len, c=Math.cos(theta), s=Math.sin(theta);
                for(int i=j;i<n;i+=len) {
                    int k=i+len/2; double a=c*re[k]-s*im[k], b=s*re[k]+c*im[k];
                    re[k]=re[i]-a; im[k]=im[i]-b; re[i]+=a; im[i]+=b;
                }
            }
        }
        float[] out=new float[WorldEnvelope.BANDS];
        for(int i=1;i<=n/2;i++) {
            double hz=i*(double)rate/n; int band=0;
            while(band<out.length-1 && hz>=EDGES[band+1]) band++;
            float level=(float)Math.min(1,4*Math.hypot(re[i],im[i])/n);
            out[band]=Math.max(out[band],level);
        }
        return out;
    }
}
