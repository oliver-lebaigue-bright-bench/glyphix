import com.glyphix.app.logic.mesh.*;
public class MeshPlaybackBufferTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    static SpectrumFrame frame(long seq, float value) { float[] bands=new float[8]; bands[0]=value; return new SpectrumFrame(seq,seq,bands); }
    public static void main(String[] args) {
        MeshPlaybackBuffer b = new MeshPlaybackBuffer();
        check(b.poll(1000)[0] == 0);
        check(b.offer(frame(1,.25f),2000,1000));
        check(b.offer(frame(2,.5f),3000,1000));
        check(!b.offer(frame(1,1f),3000,1000));
        check(!b.offer(frame(3,1f),2500,1000));
        check(!b.offer(frame(3,1f),600000,1000));
        check(b.poll(1999)[0]==0); check(b.poll(2000)[0]==.25f); check(b.poll(3000)[0]==.5f);
        check(b.poll(253001)[0]==0); check(!b.offer(frame(3,1f),3000,300000));
        b.reset(); check(b.poll(1000)[0]==0); check(b.offer(frame(1,.75f),1000,1000));
        check(b.poll(1000)[0]==.75f);
        b.reset(); for (int i=0;i<64;i++) check(b.offer(frame(i,.1f),1000+i,1000));
        check(!b.offer(frame(64,1f),1064,1000)); check(b.poll(1063)[0]==.1f);
        check(b.offer(frame(64,.2f),1064,1064)); check(b.poll(1064)[0]==.2f);
        System.out.println(checks + " mesh-buffer checks passed");
    }
}
