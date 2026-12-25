import com.glyphix.app.logic.localai.LocalAiPolicy;
public class LocalAiPolicyTest {
    static int checks;
    static void check(boolean b) { if (!b) throw new AssertionError(checks); checks++; }
    public static void main(String[] args) {
        check(LocalAiPolicy.validModel(LocalAiPolicy.MODEL_BYTES, LocalAiPolicy.MODEL_SHA256));
        check(!LocalAiPolicy.validModel(LocalAiPolicy.MODEL_BYTES - 1, LocalAiPolicy.MODEL_SHA256));
        check(!LocalAiPolicy.validModel(LocalAiPolicy.MODEL_BYTES, "bad"));
        check(!LocalAiPolicy.validModel(LocalAiPolicy.MODEL_BYTES, null));
        check(!LocalAiPolicy.enoughSpace(LocalAiPolicy.MODEL_BYTES + LocalAiPolicy.FREE_RESERVE - 1));
        check(LocalAiPolicy.enoughSpace(LocalAiPolicy.MODEL_BYTES + LocalAiPolicy.FREE_RESERVE));
        check(!LocalAiPolicy.enoughRam(0));
        check(LocalAiPolicy.enoughRam(2048L*1024*1024));
        check(!LocalAiPolicy.validInput(null));
        check(!LocalAiPolicy.validInput("   "));
        check(LocalAiPolicy.validInput("Hello"));
        check(LocalAiPolicy.validInput("x".repeat(LocalAiPolicy.MAX_INPUT)));
        check(!LocalAiPolicy.validInput("x".repeat(LocalAiPolicy.MAX_INPUT+1)));
        System.out.println(checks+" local AI policy checks passed");
    }
}
