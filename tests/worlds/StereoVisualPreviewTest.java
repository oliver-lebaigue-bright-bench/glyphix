import com.glyphix.app.logic.worlds.StereoVisualPreview;
import com.glyphix.app.logic.worlds.WorldEnvelope;

public final class StereoVisualPreviewTest {
    private static int checked;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checked++; }
    public static void main(String[] args) {
        final short[] zero = new short[2048], left = new short[2048], right = new short[2048];
        // Non-musical impulse fixtures deliberately do not correspond to recorded material.
        left[1024] = Short.MAX_VALUE; right[1024] = 1000;
        StereoVisualPreview.setRequested(false);
        StereoVisualPreview.offer(left, zero, 48000, 0);
        check(StereoVisualPreview.current(0)==null,"default deny");
        StereoVisualPreview.setRequested(true);
        StereoVisualPreview.offer(left, zero, 48000, 0);
        WorldEnvelope l=StereoVisualPreview.current(0);
        check(l!=null && l.isStereo() && l.balance() < -.99f,"left-only real stereo");
        for (int i=0;i<8;i++) check(l.left(i)>=0 && l.left(i)<=1 && l.right(i)==0,"bounded and independent bands");
        StereoVisualPreview.offer(zero,left,48000,499);
        check(StereoVisualPreview.current(499).balance() < -.99f,"bounded update rate");
        StereoVisualPreview.offer(zero,left,48000,500);
        check(StereoVisualPreview.current(500).balance() > .99f,"right-only real stereo");
        StereoVisualPreview.offer(left,right,48000,1000);
        check(StereoVisualPreview.current(1000).balance() < -.8f,"real unequal channel intensity");
        StereoVisualPreview.offer(zero,zero,48000,1500);
        check(StereoVisualPreview.current(1500).energy()==0,"silent stereo");
        check(StereoVisualPreview.current(2601)==null,"stale frame resets display");
        StereoVisualPreview.offer(left,zero,48000,2700);
        StereoVisualPreview.offer(null,null,48000,2701);
        check(StereoVisualPreview.current(2701)==null,"mono fallback clears stereo");
        StereoVisualPreview.offer(left,zero,48000,2800);
        StereoVisualPreview.setRequested(false);
        check(StereoVisualPreview.current(2800)==null,"stop clears preview");
        StereoVisualPreview.setRequested(true);
        StereoVisualPreview.offer(left,new short[128],48000,3000);
        check(StereoVisualPreview.current(3000)==null,"unmatched lanes rejected");
        StereoVisualPreview.offer(left,zero,1,3001);
        check(StereoVisualPreview.current(3001)==null,"sample rate bounded");
        StereoVisualPreview.offer(left,zero,48000,3002);
        StereoVisualPreview.reset();
        check(StereoVisualPreview.current(3002)==null,"capture session reset");
        StereoVisualPreview.setRequested(false);
        System.out.println(checked+" stereo preview checks passed");
    }
}
