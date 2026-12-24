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
        System.out.println(checks + " torch precaution checks passed");
    }
}
