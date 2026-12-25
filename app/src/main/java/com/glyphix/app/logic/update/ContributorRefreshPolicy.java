package com.glyphix.app.logic.update;

/** GitHub contributor statistics are cached and refreshed at most once per hour. */
public final class ContributorRefreshPolicy {
    public static final long INTERVAL_MS = 60L * 60L * 1000L;
    private ContributorRefreshPolicy() {}
    public static boolean due(long now, long lastAttempt) {
        return lastAttempt <= 0 || now < lastAttempt || now - lastAttempt >= INTERVAL_MS;
    }
    public static boolean validLogin(String value) {
        return value != null && value.length() <= 80 && value.matches("[A-Za-z0-9][A-Za-z0-9-]*(?:\\[bot\\])?");
    }
    public static boolean validCount(long value) { return value >= 0 && value <= Integer.MAX_VALUE; }
}
