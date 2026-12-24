import com.glyphix.app.logic.terms.TermsAcceptancePolicy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class TermsAcceptancePolicyTest {
    private static int checks;
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }

    private static void rejects(boolean terms, boolean warning) {
        try {
            TermsAcceptancePolicy.acceptanceRecord(terms, warning);
            throw new AssertionError("Implicit acceptance");
        } catch (IllegalArgumentException expected) { checks++; }
    }

    public static void main(String[] args) {
        check(!TermsAcceptancePolicy.canAccept(false, false), "default unchecked");
        check(!TermsAcceptancePolicy.canAccept(false, true), "warning-only denied");
        check(!TermsAcceptancePolicy.canAccept(true, false), "terms-only denied");
        check(TermsAcceptancePolicy.canAccept(true, true), "explicit double acceptance");
        rejects(false, false); rejects(false, true); rejects(true, false);
        byte[] current = TermsAcceptancePolicy.acceptanceRecord(true, true);
        check(current.length == TermsAcceptancePolicy.RECORD_BYTES, "exact bytes");
        check(TermsAcceptancePolicy.isCurrent(current), "exact version accepted");
        check(!TermsAcceptancePolicy.isCurrent(null), "missing acceptance denied");
        check(!TermsAcceptancePolicy.isCurrent(new byte[0]), "empty record denied");
        check(!TermsAcceptancePolicy.isCurrent("glyphix-terms:older-version\n".getBytes(StandardCharsets.US_ASCII)), "old version denied");
        check(!TermsAcceptancePolicy.isCurrent("glyphix-terms:2030-future-version\n".getBytes(StandardCharsets.US_ASCII)), "future version denied");
        for (int length = 0; length < current.length; length++) {
            check(!TermsAcceptancePolicy.isCurrent(Arrays.copyOf(current, length)), "truncated record");
        }
        byte[] extended = Arrays.copyOf(current, current.length + 1);
        check(!TermsAcceptancePolicy.isCurrent(extended), "trailing bytes denied");
        current[0] ^= 0x7f;
        check(!TermsAcceptancePolicy.isCurrent(current), "corruption denied");
        check(TermsAcceptancePolicy.isCurrent(TermsAcceptancePolicy.acceptanceRecord(true, true)), "defensive record copy");
        System.out.println(checks + " terms state checks passed");
    }
}
