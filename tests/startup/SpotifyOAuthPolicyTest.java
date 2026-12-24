import com.glyphix.app.spotify.SpotifyOAuthPolicy;
public final class SpotifyOAuthPolicyTest {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    public static void main(String[] args) {
        String state = SpotifyOAuthPolicy.newState();
        String other = SpotifyOAuthPolicy.newState();
        check(state.length() == 43 && other.length() == 43 && !state.equals(other), "random 256 bit state");
        check(SpotifyOAuthPolicy.matchesState(state, state), "matching state");
        check(!SpotifyOAuthPolicy.matchesState(state, other), "different state");
        check(!SpotifyOAuthPolicy.matchesState(state, null), "missing state");
        check(!SpotifyOAuthPolicy.matchesState(state, state+"x"), "oversize state");
        check(!SpotifyOAuthPolicy.matchesState("bad", "bad"), "malformed state");
        check(SpotifyOAuthPolicy.validVerifier("a".repeat(43)), "valid verifier min");
        check(SpotifyOAuthPolicy.validVerifier("a".repeat(128)), "valid verifier max");
        check(!SpotifyOAuthPolicy.validVerifier("a".repeat(42)), "short verifier");
        check(!SpotifyOAuthPolicy.validVerifier("a".repeat(129)), "long verifier");
        check(!SpotifyOAuthPolicy.validVerifier("a".repeat(42)+"\n"), "unsafe verifier");
        long issued=1_000_000;
        check(SpotifyOAuthPolicy.fresh(issued, issued), "fresh");
        check(SpotifyOAuthPolicy.fresh(issued, issued+SpotifyOAuthPolicy.MAX_AGE_MS), "deadline");
        check(!SpotifyOAuthPolicy.fresh(issued, issued+SpotifyOAuthPolicy.MAX_AGE_MS+1), "expired");
        check(!SpotifyOAuthPolicy.fresh(issued, issued-1), "clock reversal");
        check(!SpotifyOAuthPolicy.fresh(0, issued), "missing timestamp");

        String base="glyphix://spotify-callback";
        String code="synthetic_code";
        var callback = SpotifyOAuthPolicy.parseCallback(base+"?code="+code+"&state="+state);
        check(callback != null && callback.code.equals(code) && callback.state.equals(state) && !callback.providerError, "valid callback");
        var error = SpotifyOAuthPolicy.parseCallback(base+"?error=access_denied&state="+state);
        check(error != null && error.providerError && error.code == null, "matching provider error");
        for (String invalid : new String[] {
            null, "", "glyphix:opaque?code="+code+"&state="+state,
            "https://spotify-callback?code="+code+"&state="+state,
            "glyphix://evil.invalid?code="+code+"&state="+state,
            "glyphix://spotify-callback.evil.invalid?code="+code+"&state="+state,
            "glyphix://evil@spotify-callback?code="+code+"&state="+state,
            base+":123?code="+code+"&state="+state,
            base+"/other?code="+code+"&state="+state,
            base+"?code="+code+"&state="+state+"#fragment",
            base+"?code="+code,
            base+"?state="+state,
            base+"?code="+code+"&state=too-short",
            base+"?code="+code+"&state="+state+"&state="+other,
            base+"?code="+code+"&state="+state+"&%73tate="+other,
            base+"?code="+code+"&code=other&state="+state,
            base+"?code="+code+"&error=access_denied&state="+state,
            base+"?error=access_denied&error=other&state="+state,
            base+"?code=&state="+state,
            base+"?error=&state="+state,
            base+"?code=bad%0d%0a&state="+state,
            base+"?code=bad%ZZ&state="+state,
            base+"?code="+"x".repeat(4097)+"&state="+state,
            base+"?code="+code+"&state="+state+"&ignored="+"x".repeat(8192)
        }) check(SpotifyOAuthPolicy.parseCallback(invalid) == null, "invalid callback rejected");
        System.out.println(checks+" Spotify OAuth policy checks passed");
    }
}
