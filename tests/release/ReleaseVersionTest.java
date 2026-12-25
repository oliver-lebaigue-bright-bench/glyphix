import com.glyphix.app.logic.update.ReleaseVersion;
public class ReleaseVersionTest {
    static int checks;
    static void check(boolean expected, String offered, String installed) {
        if (ReleaseVersion.isNewer(offered, installed) != expected) throw new AssertionError(offered + " vs " + installed);
        checks++;
    }
    public static void main(String[] args) {
        check(true,"1.0.0","1.0.0-rc.1"); check(false,"1.0.0-rc.1","1.0.0");
        check(true,"2.0.0","1.9.9"); check(true,"v1.0.0-rc.10","1.0.0-rc.2");
        check(false,"1.0.0+build2","1.0.0+build1"); check(false,"1.0","1.0.0");
        check(true,"1.1","1.0"); check(false,"unknown","1.0.0");
        check(false,"1.01.0","1.0.0"); check(false,"1.0.0-01","1.0.0-0");
        check(true,"1.0.0-beta","1.0.0-alpha"); check(true,"1.0.0-rc.1.debug","1.0.0-rc.1");
        check(false,"1.0.0","garbage"); check(true,"1.0.0-alpha.beta","1.0.0-alpha.1");
        if (!ReleaseVersion.isStable("v1.0.0") || ReleaseVersion.isStable("1.0.0-rc.2") || ReleaseVersion.isStable("invalid")) throw new AssertionError("stable release filtering");
        checks += 3;
        System.out.println(checks + " release version checks passed");
    }
}
