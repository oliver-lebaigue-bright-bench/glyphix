package com.glyphix.app.util;

/** An overlay may reduce its source opacity, never amplify it. */
public final class OverlayAppearance {
    public static final int DEFAULT_OPACITY = 65;
    private OverlayAppearance() {}
    public static int percent(int value) { return Math.max(20, Math.min(100, value)); }
    public static int alpha(int sourceAlpha, int percent) {
        return Math.round(Math.max(0, Math.min(255, sourceAlpha)) * OverlayAppearance.percent(percent) / 100f);
    }
}
