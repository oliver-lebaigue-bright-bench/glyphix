import com.glyphix.app.logic.studio.LightTimeline;
import com.glyphix.app.logic.studio.LightTimeline.Keyframe;
import com.glyphix.app.logic.studio.LightTimeline.Track;
import java.util.*;
public class LightTimelineTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    static void reject(Runnable fn) { try { fn.run(); throw new AssertionError("must reject"); } catch (IllegalArgumentException ex) { checks++; } }
    public static void main(String[] args) {
        List<Keyframe> keys=new ArrayList<>(Arrays.asList(new Keyframe(1000,1),new Keyframe(0,0),new Keyframe(2000,0)));
        Track track=new Track("zone_1",keys); keys.clear();
        LightTimeline timeline=new LightTimeline(3000,Collections.singletonList(track));
        check(timeline.previewAt(0)[0]==0); check(timeline.previewAt(500)[0]==.5f);
        check(timeline.previewAt(1000)[0]==1); check(timeline.previewAt(1500)[0]==.5f);
        check(timeline.previewAt(2000)[0]==0); check(timeline.previewAt(-1)[0]==0);
        check(timeline.previewAt(3000)[0]==0);
        Track hold = new Track("zone_2",Collections.singletonList(new Keyframe(100,.8f)));
        LightTimeline two=new LightTimeline(1000,Arrays.asList(trackWithZero(),hold));
        check(two.previewAt(0)[1]==0); check(two.previewAt(800)[1]==.8f); check(two.previewAt(1000)[1]==0);
        reject(() -> new Keyframe(-1,0)); reject(() -> new Keyframe(0,Float.NaN));
        reject(() -> new Keyframe(0,1.1f)); reject(() -> new Track("invalid zone!",Collections.emptyList()));
        reject(() -> new Track("zone",Arrays.asList(new Keyframe(5,0),new Keyframe(5,1))));
        reject(() -> new LightTimeline(10,Collections.singletonList(track)));
        reject(() -> new LightTimeline(1000,Arrays.asList(hold,hold)));
        reject(() -> new LightTimeline(0,Collections.emptyList()));
        System.out.println(checks + " studio timeline checks passed");
    }
    static Track trackWithZero(){ return new Track("zone_1",Collections.emptyList()); }
}
