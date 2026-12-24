package com.glyphix.app.music;

import java.net.URI;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Pure allowlist for a shared video ID; a valid result is only a pending user-confirmation request. */
public final class MusicDeepLinkPolicy {
    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be"));
    private MusicDeepLinkPolicy() {}

    public static String videoId(String input) {
        if (input == null || input.length() > 2048) return null;
        try {
            URI uri = URI.create(input);
            if (uri.isOpaque() || !"https".equalsIgnoreCase(uri.getScheme()) ||
                    uri.getRawUserInfo() != null || uri.getHost() == null ||
                    (uri.getPort() != -1 && uri.getPort() != 443)) return null;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (!HOSTS.contains(host)) return null;
            String path = uri.getRawPath();
            if (path == null) return null;
            String candidate = null;
            if ("youtu.be".equals(host)) {
                if (!path.matches("/[A-Za-z0-9_-]{11}")) return null;
                candidate = path.substring(1);
            } else if ("/watch".equals(path)) {
                if (uri.getRawQuery() == null) return null;
                for (String item : uri.getRawQuery().split("&", -1)) {
                    int equals = item.indexOf('=');
                    String rawName = equals < 0 ? item : item.substring(0, equals);
                    if ("v".equals(URLDecoder.decode(rawName, "UTF-8"))) {
                        if (candidate != null || equals < 0) return null;
                        candidate = item.substring(equals + 1);
                    }
                }
            } else if (path.matches("/(v|embed|shorts|live)/[A-Za-z0-9_-]{11}")) {
                candidate = path.substring(path.lastIndexOf('/') + 1);
            }
            return candidate != null && candidate.matches("[A-Za-z0-9_-]{11}") ? candidate : null;
        } catch (Exception ex) { return null; }
    }
}
