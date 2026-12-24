import com.glyphix.app.logic.studio.LightTimeline;
import com.glyphix.app.logic.studio.TimelineCodec;
import java.util.List;

public final class StudioFixture {
    public static void main(String[] args) {
        var timeline = new LightTimeline(3000, List.of(
            new LightTimeline.Track("zone_1", List.of(
                new LightTimeline.Keyframe(0, 0),
                new LightTimeline.Keyframe(1000, .5f))),
            new LightTimeline.Track("zone_2", List.of(
                new LightTimeline.Keyframe(500, 1)))));
        for (byte b : TimelineCodec.encode(timeline)) System.out.printf("%02x", Byte.toUnsignedInt(b));
        System.out.println();
    }
}
