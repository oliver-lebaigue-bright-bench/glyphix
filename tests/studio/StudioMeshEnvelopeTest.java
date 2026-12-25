import com.glyphix.app.logic.studio.LightTimeline;
import com.glyphix.app.logic.studio.StudioMeshEnvelope;
import java.util.List;
public final class StudioMeshEnvelopeTest {
    private static int checked;
    private static void check(boolean b){if(!b)throw new AssertionError("studio mesh envelope");checked++;}
    public static void main(String[] args){
        var track = new LightTimeline.Track("left",List.of(new LightTimeline.Keyframe(0,1f),new LightTimeline.Keyframe(4000,0f)));
        var timeline = new LightTimeline(5000,List.of(track));
        var show=new StudioMeshEnvelope(timeline);
        float[] last=new float[8];
        for(long time=0;time<5000;time+=500){
            var now=show.sample(time);
            for(int i=0;i<8;i++) { check(now[i]>=0&&now[i]<=StudioMeshEnvelope.MAX_LEVEL);check(Math.abs(now[i]-last[i])<=StudioMeshEnvelope.MAX_DELTA+1e-6f); }
            check(now.length==8); check(show.sample(time+1)[0]==now[0]);
            last=now;
        }
        check(show.finished(5000));check(show.sample(5000)[0]==0);check(show.sample(-1)[0]==0);
        var longShow=new StudioMeshEnvelope(new LightTimeline(7200000,List.of(track)));
        check(longShow.durationMs()==StudioMeshEnvelope.MAX_SHOW_MS);
        var initial=show.sample(0);initial[0]=1; check(show.sample(0)[0]<=StudioMeshEnvelope.MAX_LEVEL);
        show.reset();check(show.sample(0)[0]<=StudioMeshEnvelope.MAX_DELTA);
        System.out.println(checked+" Studio Mesh show checks passed");
    }
}
