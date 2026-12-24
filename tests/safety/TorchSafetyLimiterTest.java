import com.glyphix.app.logic.safety.TorchSafetyLimiter;
public class TorchSafetyLimiterTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    public static void main(String[] args) {
        TorchSafetyLimiter gate=new TorchSafetyLimiter();
        check(!gate.allowNonzeroChange(-1)); check(gate.allowNonzeroChange(0));
        check(!gate.allowNonzeroChange(1)); check(!gate.allowNonzeroChange(499));
        check(gate.allowNonzeroChange(500)); check(!gate.allowNonzeroChange(400));
        check(!gate.allowNonzeroChange(501)); check(gate.allowNonzeroChange(1000));
        check(TorchSafetyLimiter.capStrength(255,10)==3); check(TorchSafetyLimiter.capStrength(2,10)==2);
        check(TorchSafetyLimiter.capStrength(100,1)==1); check(TorchSafetyLimiter.capStrength(0,10)==0);
        check(TorchSafetyLimiter.capStrength(10,0)==0);
        TorchSafetyLimiter stream = new TorchSafetyLimiter();
        long last = -500;
        for (long ms = 0; ms < 5000; ms += 7) {
            if (stream.allowNonzeroChange(ms)) { check(ms-last >= 500); last=ms; }
        }
        for (int actual=1;actual<=64;actual++) for (int requested=0;requested<=128;requested++) {
            int capped=TorchSafetyLimiter.capStrength(requested, actual);
            check(capped>=0 && capped<=Math.min(requested,actual) && capped<=Math.max(1,(int)Math.floor(actual*.30)));
        }
        System.out.println(checks + " torch precaution checks passed");
    }
}
