import com.glyphix.app.music.MusicSessionPolicy;

public final class MusicSessionPolicyTest {
    private static int checks;
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }

    public static void main(String[] args) {
        String origin = MusicSessionPolicy.MUSIC_ORIGIN;
        check(MusicSessionPolicy.isMusicOrigin(origin + "/library"), "exact secure music origin");
        check(MusicSessionPolicy.isMusicOrigin("https://MUSIC.YOUTUBE.COM:443/"), "normalized host and standard port");
        check(MusicSessionPolicy.permitsNavigation("https://accounts.google.com/ServiceLogin"), "provider login origin");
        check(MusicSessionPolicy.permitsNavigation("https://consent.youtube.com/"), "provider consent origin");
        check(!MusicSessionPolicy.isMusicOrigin("https://accounts.google.com/"), "credential entry page is not music");
        for (String invalid : new String[] {
                null, "", "http://music.youtube.com", "https://music.youtube.com.evil.invalid/",
                "https://evil.invalid/?continue=https://music.youtube.com",
                "https://music.youtube.com@evil.invalid", "https://evil.invalid@music.youtube.com",
                "https://music.youtube.com:8443", "https://music.youtube.com.",
                "file:///music.youtube.com", "javascript:music.youtube.com",
                "https://music.youtube.com\\@evil.invalid", "https://%6dusic.youtube.com",
                "https://music.youtube.com/%", "https://music.youtube.com\n.evil.invalid",
                "https://example.invalid"
        }) {
            check(!MusicSessionPolicy.isMusicOrigin(invalid), "reject deceptive/non-HTTPS origin");
            check(!MusicSessionPolicy.permitsNavigation(invalid), "reject untrusted navigation");
        }

        // Synthetic fixture values only; never use real session credentials in tests.
        String safe = MusicSessionPolicy.scopedSessionCookies(
            "SAPISID=fixture_a; __Secure-3PAPISID=fixture_b; SID=fixture_c; __Host-GAPS=discard; TRACKING=discard; PREF=discard");
        check("SAPISID=fixture_a; __Secure-3PAPISID=fixture_b; SID=fixture_c".equals(safe), "narrow allowlist");
        check("SAPISID=a".equals(MusicSessionPolicy.scopedSessionCookies("SAPISID=a; SAPISID=a")), "identical duplicate deduplicated");
        check("__Secure-3PAPISID=a".equals(MusicSessionPolicy.scopedSessionCookies("__Secure-3PAPISID=a")), "secure cookie recognized");
        check("__Secure-1PAPISID=a".equals(MusicSessionPolicy.scopedSessionCookies("__Secure-1PAPISID=a")), "secure first-party cookie recognized");
        check("SAPISID=a=b".equals(MusicSessionPolicy.scopedSessionCookies("SAPISID=a=b")), "equals retained in allowed value");
        check(MusicSessionPolicy.scopedSessionCookies("NOT_SAPISID=fixture; OTHER=SAPISID=fixture") == null, "substring does not count as auth");
        check(MusicSessionPolicy.scopedSessionCookies("SAPISID=one; SAPISID=two") == null, "ambiguous duplicate rejected");
        check(MusicSessionPolicy.scopedSessionCookies("SAPISID=") == null, "empty auth rejected");
        check(MusicSessionPolicy.scopedSessionCookies("SAPISID=fixture\r\nX-Unsafe=yes") == null, "header injection rejected");
        check(MusicSessionPolicy.scopedSessionCookies("SAPISID=a b") == null, "invalid cookie octet rejected");
        check(MusicSessionPolicy.scopedSessionCookies("SAPISID="+"x".repeat(8193)) == null, "value limit");
        check(MusicSessionPolicy.scopedSessionCookies("SAPISID=x; ignored="+"x".repeat(65536)) == null, "raw header limit");
        String huge = "SAPISID="+"x".repeat(8192)+"; SID="+"x".repeat(8192)+
            "; HSID="+"x".repeat(8192)+"; SSID="+"x".repeat(8192);
        check(MusicSessionPolicy.scopedSessionCookies(huge) == null, "filtered header limit");
        check(!MusicSessionPolicy.sessionCookieNames().contains("__Host-GAPS"), "login credential-entry cookie not copied");
        check(!MusicSessionPolicy.sessionCookieNames().contains("PREF"), "tracking/profile preferences not copied");
        check(MusicSessionPolicy.scopedSessionCookies(null) == null, "null safe");
        System.out.println(checks + " music-session origin and cookie-policy checks passed");
    }
}
