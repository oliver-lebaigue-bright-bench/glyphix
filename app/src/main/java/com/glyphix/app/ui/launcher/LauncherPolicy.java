package com.glyphix.app.ui.launcher;

import java.util.Locale;

/** A launch gate is app-local convenience, never an Android-wide security mechanism. */
public final class LauncherPolicy {
    private LauncherPolicy() {}

    public static boolean matches(String label, String query) {
        return label != null && label.toLowerCase(Locale.ROOT)
            .contains(query == null ? "" : query.trim().toLowerCase(Locale.ROOT));
    }

    /** Keep system, security and known supervision tools freely reachable in the launcher. */
    public static boolean eligibleForGate(String packageName, String label, boolean systemApp) {
        if (systemApp || packageName == null || packageName.trim().isEmpty() || label == null
                || label.trim().isEmpty() || packageName.equals("com.glyphix.app")) return false;
        String identity = (packageName + " " + label).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        for (String marker : new String[]{"qustodio", "familylink", "parental", "parentcontrol", "familycontrol", "kidscontrol",
                "screentime", "supervision", "devicepolicy", "devicemanagement", "deviceadmin", "security", "antivirus",
                "authenticator", "emergency", "safety", "settings", "kaspersky", "norton", "barkparent", "netnanny", "ourpact"}) {
            if (identity.contains(marker)) return false;
        }
        return true;
    }

    /** A cancellation, stale request, or unaccepted terms must never authorize the operation. */
    public static boolean authorize(boolean pending, boolean success, boolean termsAccepted, boolean secureDevice) {
        return pending && success && termsAccepted && secureDevice;
    }
}
