import com.glyphix.app.logic.update.ReleaseAssets;
public class ReleaseAssetsTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    public static void main(String[] args) {
        String[] abis={"arm64-v8a","armeabi-v7a"};
        for(String name:new String[]{"glyphix.aab","glyphix-tv.apk","glyphix-androidtv.apk","split_config.arm64_v8a.apk","app-debug.apk","app-unsigned.apk","base.apk","app-androidTest.apk"}) check(!ReleaseAssets.isStandalonePhoneApk(name));
        check(ReleaseAssets.isStandalonePhoneApk("glyphix-mobile-v1.0.0.apk"));
        for (String name : new String[]{"glyphix-tv-v1.0.0.apk", "glyphix-dc-windows-v1.0.0.exe", "glyphix-dc-macos-v1.0.0.dmg", "glyphix-dc-linux-v1.0.0.deb"}) check(!ReleaseAssets.isStandalonePhoneApk(name));
        check(ReleaseAssets.rank("phone-universal.apk",abis)==0);
        check(ReleaseAssets.rank("phone-arm64-v8a.apk",abis)==1);
        check(ReleaseAssets.rank("phone-armeabi-v7a.apk",abis)==2);
        check(ReleaseAssets.rank("app-release.apk",abis)==100);
        check(ReleaseAssets.rank("phone-x86_64.apk",abis)==Integer.MAX_VALUE);
        System.out.println(checks + " Android asset selection checks passed");
    }
}
