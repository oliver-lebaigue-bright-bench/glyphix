import com.glyphix.app.logic.safety.CaptureFramePolicy;
import java.util.ArrayDeque;
public final class CaptureFramePolicyTest {
    private static int checked;
    private static void check(boolean b){if(!b)throw new AssertionError("frame policy");checked++;}
    public static void main(String[] args){
        check(CaptureFramePolicy.current(true,4,4,2,2));
        check(!CaptureFramePolicy.current(false,4,4,2,2));
        check(!CaptureFramePolicy.current(true,3,4,2,2));
        check(!CaptureFramePolicy.current(true,4,4,1,2));
        check(CaptureFramePolicy.latency(-100)==0);check(CaptureFramePolicy.latency(200)==200);check(CaptureFramePolicy.latency(100000)==500);
        ArrayDeque<Integer> q=new ArrayDeque<>();
        for(int i=0;i<10000;i++){CaptureFramePolicy.offerBounded(q,i);check(q.size()<=CaptureFramePolicy.MAX_PENDING);}
        check(q.peekLast()==9999);check(q.peekFirst()==10000-CaptureFramePolicy.MAX_PENDING);
        System.out.println(checked+" capture queue/epoch checks passed");
    }
}
