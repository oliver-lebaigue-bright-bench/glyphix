package com.glyphix.app.spotify;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** Pure validation for the exported Spotify PKCE callback; no provider/network access. */
public final class SpotifyOAuthPolicy {
    public static final long MAX_AGE_MS = 10 * 60 * 1000L;
    private static final int MAX_URI_LENGTH = 8192;
    private static final SecureRandom RANDOM = new SecureRandom();

    private SpotifyOAuthPolicy() {}
    public static String newState() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static boolean matchesState(String expected, String returned) {
        if (expected == null || returned == null || !expected.matches("[A-Za-z0-9_-]{43}") ||
                !returned.matches("[A-Za-z0-9_-]{43}")) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                returned.getBytes(StandardCharsets.US_ASCII));
    }

    public static boolean fresh(long createdAtMs, long nowMs) {
        return createdAtMs > 0 && nowMs >= createdAtMs && nowMs - createdAtMs <= MAX_AGE_MS;
    }

    public static boolean validVerifier(String verifier) {
        return verifier != null && verifier.matches("[A-Za-z0-9._~-]{43,128}");
    }

    public static final class Callback {
        public final String state;
        public final String code;
        public final boolean providerError;
        private Callback(String state, String code, boolean providerError) {
            this.state = state; this.code = code; this.providerError = providerError;
        }
    }

    /** Exact registered callback, single state and exactly one of code/error; never echo provider errors. */
    public static Callback parseCallback(String input) {
        if (input == null || input.length() > MAX_URI_LENGTH) return null;
        try {
            URI uri = URI.create(input);
            if (uri.isOpaque() || !"glyphix".equalsIgnoreCase(uri.getScheme()) ||
                    !"spotify-callback".equalsIgnoreCase(uri.getHost()) ||
                    uri.getRawUserInfo() != null || uri.getPort() != -1 ||
                    uri.getRawFragment() != null || (uri.getRawPath() != null && !uri.getRawPath().isEmpty()) ||
                    uri.getRawQuery() == null) return null;
            Map<String,String> params = new HashMap<>();
            for (String item : uri.getRawQuery().split("&", -1)) {
                int equals = item.indexOf('=');
                if (equals <= 0) return null;
                String name = URLDecoder.decode(item.substring(0, equals), "UTF-8");
                String value = URLDecoder.decode(item.substring(equals + 1), "UTF-8");
                if ("state".equals(name) || "code".equals(name) || "error".equals(name)) {
                    if (params.putIfAbsent(name, value) != null) return null;
                }
            }
            String state = params.get("state"), code = params.get("code"), error = params.get("error");
            if (state == null || !state.matches("[A-Za-z0-9_-]{43}")) return null;
            if ((code == null) == (error == null)) return null;
            if (error != null) {
                if (!error.matches("[A-Za-z0-9_.-]{1,128}")) return null;
                return new Callback(state, null, true);
            }
            if (code.isEmpty() || code.length() > 4096) return null;
            for (int i=0; i<code.length(); i++) {
                char c = code.charAt(i);
                if (c < 0x21 || c > 0x7e) return null;
            }
            return new Callback(state, code, false);
        } catch (Exception ex) { return null; }
    }
}
