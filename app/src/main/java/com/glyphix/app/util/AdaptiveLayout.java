package com.glyphix.app.util;

/** Width policy for the phone UI on foldables and tablets. Dp values only. */
public final class AdaptiveLayout {
    private static final int TABLET = 600;
    private static final int MAX_CONTENT = 840;
    private AdaptiveLayout() {}
    public static int contentWidthDp(int available) {
        return available <= 0 ? 1 : Math.min(MAX_CONTENT, available);
    }
    public static int edgeDp(int available, int compactEdge) {
        int base = Math.max(0, Math.min(24, compactEdge));
        return available >= TABLET ? Math.max(24, base) : base;
    }
}
