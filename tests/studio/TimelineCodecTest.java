import com.glyphix.app.logic.studio.*;
import com.glyphix.app.logic.studio.LightTimeline.*;
import java.util.*;
public class TimelineCodecTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    static void reject(Runnable fn) { try { fn.run(); throw new AssertionError("must reject"); } catch (IllegalArgumentException ex) { checks++; } }
    public static void main(String[] args) {
        LightTimeline t=new LightTimeline(3000,Arrays.asList(new Track("zone_1",Arrays.asList(new Keyframe(0,0),new Keyframe(1000,.5f))),new Track("zone_2",Collections.singletonList(new Keyframe(500,1)))));
        byte[] bytes=TimelineCodec.encode(t); LightTimeline copy=TimelineCodec.decode(bytes);
        check(copy.durationMs()==3000); check(copy.tracks().size()==2);
        check(copy.tracks().get(0).zone.equals("zone_1")); check(copy.previewAt(500)[0]==.25f);
        check(copy.previewAt(500)[1]==1); check(Arrays.equals(bytes,TimelineCodec.encode(copy)));
        for (int len=0;len<bytes.length;len++) { byte[] truncated=Arrays.copyOf(bytes,len); reject(() -> TimelineCodec.decode(truncated)); }
        byte[] extra=Arrays.copyOf(bytes,bytes.length+1); reject(() -> TimelineCodec.decode(extra));
        byte[] bad=bytes.clone();bad[3]=0;reject(() -> TimelineCodec.decode(bad));
        byte[] huge=new byte[TimelineCodec.MAX_BYTES+1];reject(() -> TimelineCodec.decode(huge));
        System.out.println(checks + " Studio exchange-format checks passed");
    }
}
