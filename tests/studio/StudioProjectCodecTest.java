import com.glyphix.app.logic.studio.*;
import java.io.*;
import java.util.*;

public class StudioProjectCodecTest {
    static int checks;
    static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    interface Throwing { void run() throws Exception; }
    static void rejects(Throwing action) throws Exception {
        try { action.run(); throw new AssertionError("Malformed project accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    public static void main(String[] args) throws Exception {
        StudioProject original = StudioEditor.example().withMetadata("Feadóg", "Colm");
        byte[] encoded = StudioProjectCodec.encode(original);
        StudioProject roundTrip = StudioProjectCodec.decode(encoded);
        check(roundTrip.title().equals("Feadóg"), "UTF-8 title");
        check(roundTrip.creator().equals("Colm"), "creator credit");
        check(roundTrip.timeline().tracks().size() == 3, "tracks retained");
        check(Arrays.equals(encoded, StudioProjectCodec.encode(roundTrip)), "deterministic encoding");
        check(StudioProjectCodec.read(new ByteArrayInputStream(encoded)).creator().equals("Colm"), "stream import");
        StudioProject legacy = StudioProjectCodec.decode(TimelineCodec.encode(original.timeline()));
        check(legacy.title().equals("Imported show") && legacy.creator().isEmpty(), "legacy import no attribution claim");
        byte[] tampered = encoded.clone();
        tampered[0] = 0;
        rejects(() -> StudioProjectCodec.decode(tampered));
        rejects(() -> StudioProjectCodec.decode(Arrays.copyOf(encoded, encoded.length + 1)));
        for (int len = 0; len < encoded.length; len++) {
            final int size = len;
            rejects(() -> StudioProjectCodec.decode(Arrays.copyOf(encoded, size)));
        }
        byte[] badMetadata = encoded.clone();
        badMetadata[4] = (byte)0xff; badMetadata[5] = (byte)0xff;
        rejects(() -> StudioProjectCodec.decode(badMetadata));
        byte[] invalidUtf8 = encoded.clone(); invalidUtf8[6] = (byte)0xff;
        rejects(() -> StudioProjectCodec.decode(invalidUtf8));
        rejects(() -> original.withMetadata("", ""));
        rejects(() -> original.withMetadata("Bad\u0001title", ""));
        rejects(() -> original.withMetadata("Good", "Name\u202e"));
        rejects(() -> original.withMetadata("£".repeat(StudioProject.MAX_TEXT_BYTES), ""));
        rejects(() -> original.withMetadata("Good", "\uD800"));
        byte[] large = new byte[StudioProjectCodec.MAX_BYTES + 100];
        ByteArrayInputStream oversize = new ByteArrayInputStream(large);
        rejects(() -> StudioProjectCodec.read(oversize));
        check(oversize.available() == 99, "stream does not read past limit + sentinel");
        // Maximum-size valid timelines can still be exported and read.
        var keys = new ArrayList<LightTimeline.Keyframe>();
        for (int i = 0; i < LightTimeline.MAX_KEYFRAMES; i++) keys.add(new LightTimeline.Keyframe(i, .25f));
        var track = new LightTimeline.Track("zone", keys);
        var big = new StudioProject("Big", "Creator", new LightTimeline(10000, List.of(track)));
        var restored = StudioProjectCodec.decode(StudioProjectCodec.encode(big));
        check(restored.timeline().tracks().get(0).keyframes().size() == 10_000, "large valid project");
        System.out.println(checks + " Studio project codec checks passed");
    }
}
