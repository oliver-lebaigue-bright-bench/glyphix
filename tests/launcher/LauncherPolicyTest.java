import com.glyphix.app.ui.launcher.LauncherPolicy;
public class LauncherPolicyTest {
    static int checks;
    static void check(boolean value) { if (!value) throw new AssertionError("check " + checks); checks++; }
    public static void main(String[] args) {
        check(LauncherPolicy.matches("Camera", "cam")); check(LauncherPolicy.matches("Camera", " CAM "));
        check(LauncherPolicy.matches("Music", "")); check(!LauncherPolicy.matches("Music", "camera"));
        check(!LauncherPolicy.matches(null, "")); check(LauncherPolicy.matches("Photos", null));
        check(LauncherPolicy.eligibleForGate("com.example.photos", "Photos", false));
        check(!LauncherPolicy.eligibleForGate("com.example.photos", "Photos", true));
        check(!LauncherPolicy.eligibleForGate("com.glyphix.app", "Glyphix", false));
        check(!LauncherPolicy.eligibleForGate("com.qustodio.app", "Kids", false));
        check(!LauncherPolicy.eligibleForGate("com.example.guard", "Family Link", false));
        check(!LauncherPolicy.eligibleForGate("com.example.guard", "Parental Controls", false));
        check(!LauncherPolicy.eligibleForGate("com.example.auth", "Authenticator", false));
        check(!LauncherPolicy.eligibleForGate("com.example.safe", "Emergency", false));
        check(!LauncherPolicy.eligibleForGate("com.example.settings", "Device Settings", false));
        check(!LauncherPolicy.eligibleForGate(null, "", false));
        for (int mask=0;mask<16;mask++) check(LauncherPolicy.authorize((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0)==(mask==15));
        System.out.println(checks + " launcher policy checks passed");
    }
}
