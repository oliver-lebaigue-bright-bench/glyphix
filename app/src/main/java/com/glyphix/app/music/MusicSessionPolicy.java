package com.glyphix.app.music;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Local-only restrictions for the optional music service session. Never a Glyphix identity. */
public final class MusicSessionPolicy {
    public static final String MUSIC_ORIGIN = "https://music.youtube.com";
    private static final Set<String> NAVIGATION_HOSTS = new LinkedHashSet<>(Arrays.asList(
            "accounts.google.com", "consent.google.com", "accounts.youtube.com",
            "consent.youtube.com", "music.youtube.com", "www.youtube.com"));
    private static final Set<String> SESSION_COOKIES = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "SAPISID", "APISID", "SID", "HSID", "SSID", "SIDCC", "LOGIN_INFO",
            "__Secure-1PAPISID", "__Secure-3PAPISID", "__Secure-1PSID", "__Secure-3PSID",
            "__Secure-1PSIDTS", "__Secure-3PSIDTS", "__Secure-1PSIDCC", "__Secure-3PSIDCC")));
    private static final int MAX_RAW_BYTES = 65536, MAX_HEADER_BYTES = 32768, MAX_VALUE_BYTES = 8192;
    private MusicSessionPolicy() {}

    private static String httpsHost(String url) {
        if (url == null || url.length() > 4096) return null;
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null ||
                    (uri.getPort() != -1 && uri.getPort() != 443) || uri.getHost() == null) return null;
            return uri.getHost().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ex) { return null; }
    }

    public static boolean permitsNavigation(String url) { return NAVIGATION_HOSTS.contains(httpsHost(url)); }
    public static boolean isMusicOrigin(String url) { return "music.youtube.com".equals(httpsHost(url)); }
    public static Set<String> sessionCookieNames() { return SESSION_COOKIES; }

    /** Caller must query ONLY MUSIC_ORIGIN, never Google's credential-entry or an arbitrary URL. */
    public static String scopedSessionCookies(String raw) {
        if (raw == null || raw.length() > MAX_RAW_BYTES) return null;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isISOControl(c)) return null;
        }
        Map<String,String> selected = new LinkedHashMap<>();
        for (String part : raw.split(";")) {
            int equals = part.indexOf('=');
            if (equals <= 0) continue;
            String name = part.substring(0, equals).trim();
            if (!SESSION_COOKIES.contains(name)) continue;
            String value = part.substring(equals + 1).trim();
            if (value.isEmpty() || value.length() > MAX_VALUE_BYTES) return null;
            for (int i=0; i<value.length(); i++) {
                char c = value.charAt(i);
                if (c < 0x21 || c > 0x7e || c == '"' || c == ',' || c == '\\') return null;
            }
            String previous = selected.putIfAbsent(name, value);
            if (previous != null && !previous.equals(value)) return null;
        }
        if (!selected.containsKey("SAPISID") && !selected.containsKey("__Secure-3PAPISID") &&
                !selected.containsKey("__Secure-1PAPISID")) return null;
        StringBuilder safe = new StringBuilder();
        for (Map.Entry<String,String> entry : selected.entrySet()) {
            if (safe.length() > 0) safe.append("; ");
            safe.append(entry.getKey()).append('=').append(entry.getValue());
            if (safe.length() > MAX_HEADER_BYTES) return null;
        }
        return safe.toString();
    }
}
