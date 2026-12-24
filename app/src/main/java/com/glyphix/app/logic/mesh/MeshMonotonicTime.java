package com.glyphix.app.logic.mesh;

/** Session timing uses elapsed time, not the wall clock or timezone. */
public final class MeshMonotonicTime {
    private static final long ORIGIN=System.nanoTime();
    private MeshMonotonicTime(){}
    public static long micros(){return Math.max(0,(System.nanoTime()-ORIGIN)/1000);}
    public static long millis(){return micros()/1000;}
}
