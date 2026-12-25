package com.glyphix.app.logic.device;

/** Normalizes platform readings; unknown data is never converted into a fabricated value. */
public final class DeviceReading {
    private DeviceReading() {}
    public static int percent(long value, long total) {
        if (total <= 0 || value < 0 || value > total) return -1;
        return (int)Math.round(100.0 * ((double)value / total));
    }
    public static Double celsius(int tenths) {
        if (tenths < -400 || tenths > 1000) return null;
        return tenths / 10.0;
    }
    public static long used(long total, long available) {
        return total > 0 && available >= 0 && available <= total ? total - available : -1;
    }
    public static boolean validRefreshRate(float hz) {
        return Float.isFinite(hz) && hz > 0 && hz <= 1000;
    }
    /** A reported Android battery condition is not a capacity measurement. */
    public static String batteryCondition(int value) {
        return switch (value) {
            case 2 -> "Normal";
            case 3 -> "Overheat reported";
            case 4 -> "Dead battery reported";
            case 5 -> "Overvoltage reported";
            case 6 -> "Unspecified failure reported";
            case 7 -> "Cold reported";
            default -> "Not reported";
        };
    }
}
