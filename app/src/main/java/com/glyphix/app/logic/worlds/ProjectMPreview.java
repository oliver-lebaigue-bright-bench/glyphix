package com.glyphix.app.logic.worlds;

/** Optional native preview, no audio samples enter this interface. */
public final class ProjectMPreview implements AutoCloseable {
    public static final int WIDTH = 256, HEIGHT = 144;
    private static volatile Boolean loaded;
    private long handle;
    public static synchronized boolean isAvailable() {
        if (loaded == null) {
            try { System.loadLibrary("glyphix_projectm_preview"); loaded = true; }
            catch (UnsatisfiedLinkError | SecurityException error) { loaded = false; }
        }
        return loaded;
    }
    public static ProjectMPreview open() {
        if (!isAvailable()) return null;
        try {
            long handle = nativeOpen();
            return handle == 0 ? null : new ProjectMPreview(handle);
        } catch (LinkageError error) { return null; }
    }
    private ProjectMPreview(long handle) { this.handle = handle; }
    public synchronized int[] render(float energy) {
        if (handle == 0) return null;
        int[] pixels = new int[WIDTH * HEIGHT];
        try { return nativeRender(handle, energy, pixels) ? pixels : null; }
        catch (LinkageError error) { return null; }
    }
    @Override public synchronized void close() {
        if (handle != 0) {
            try { nativeClose(handle); }
            catch (LinkageError ignored) { /* Native implementation unavailable. */ }
            finally { handle = 0; }
        }
    }
    private static native long nativeOpen();
    private static native boolean nativeRender(long handle, float energy, int[] pixels);
    private static native void nativeClose(long handle);
}
