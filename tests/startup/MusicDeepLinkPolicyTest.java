import com.glyphix.app.music.MusicDeepLinkPolicy;
public final class MusicDeepLinkPolicyTest {
    static int checks;
    static void check(boolean ok,String label) { if (!ok) throw new AssertionError(label); checks++; }
    public static void main(String[] args) {
        // Synthetic ID fixture — no music/media is retrieved.
        String id="abcdefghijk";
        for (String valid : new String[] {
            "https://music.youtube.com/watch?v="+id,
            "https://www.youtube.com/watch?feature=share&v="+id,
            "https://youtu.be/"+id+"?si=synthetic",
            "https://m.youtube.com/shorts/"+id,
            "https://youtube.com/embed/"+id,
            "https://youtube.com/v/"+id,
            "https://youtube.com/live/"+id
        }) check(id.equals(MusicDeepLinkPolicy.videoId(valid)), "valid scoped music link");
        for (String invalid : new String[] {
            null, "", "mailto:opaque?v="+id, "javascript:alert(1)", "file:///watch?v="+id,
            "http://youtube.com/watch?v="+id, "https://youtube.com.evil.invalid/watch?v="+id,
            "https://evil.invalid/?v="+id, "https://evil.invalid/"+id,
            "https://youtube.com@evil.invalid/watch?v="+id, "https://evil@youtube.com/watch?v="+id,
            "https://youtube.com:8443/watch?v="+id, "https://youtube.com./watch?v="+id,
            "https://youtube.com/watch?xv="+id, "https://youtube.com/watch?v="+id+"&v=abcdefghijX",
            "https://youtube.com/watch?v="+id+"&%76=abcdefghijX", "https://youtube.com/watch?v="+id+"&v",
            "https://youtube.com/watch?v=short", "https://youtube.com/watch?v="+id+"x",
            "https://youtube.com/watch?v=abcdefghij%2F", "https://youtube.com/playlist?v="+id,
            "https://youtube.com/other/"+id, "https://youtu.be/other/"+id,
            "https://youtu.be/"+id+"/extra", "https://youtu.be/"+id+"?oversize="+"x".repeat(2048),
            "glyphix://spotify-callback?v="+id
        }) check(MusicDeepLinkPolicy.videoId(invalid)==null,"invalid/opaque/oversized link rejected");
        System.out.println(checks+" music shared-link policy checks passed");
    }
}
