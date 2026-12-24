import com.glyphix.app.logic.update.UpdatePolicy;
import java.util.Set;
public class UpdatePolicyTest {
    static int checks;
    static void check(boolean value){if(!value)throw new AssertionError("policy check "+checks);checks++;}
    public static void main(String[] args) {
        String good="https://github.com/oliver-lebaigue-bright-bench/glyphix/releases/download/v2.0.0/Glyphix-universal.apk";
        check(UpdatePolicy.allowedAsset(good));
        for(String bad:new String[]{"http://github.com/oliver-lebaigue-bright-bench/glyphix/releases/download/v2.0.0/Glyphix.apk","https://github.com.evil.example/oliver-lebaigue-bright-bench/glyphix/releases/download/v2.0.0/Glyphix.apk","https://github.com/other/glyphix/releases/download/v2/Glyphix.apk","https://github.com/oliver-lebaigue-bright-bench/glyphix/releases/download/v2/Glyphix-debug.apk",good+"?secret=1",good.replace("v2.0.0/","../"),good.replace("github.com","user@github.com"),good.replace("github.com","github.com:444")}) check(!UpdatePolicy.allowedAsset(bad));
        check(UpdatePolicy.allowedRedirect("https://release-assets.githubusercontent.com/example?token=test"));
        check(!UpdatePolicy.allowedRedirect("https://release-assets.githubusercontent.com.attacker.example/test"));
        check(!UpdatePolicy.allowedRedirect("http://release-assets.githubusercontent.com/test"));
        Set<String> a=Set.of("trusted"), b=Set.of("untrusted");
        check(UpdatePolicy.allowedPackage("com.glyphix.app","com.glyphix.app",10,11,"v2.0.0","2.0.0",false,a,a));
        check(!UpdatePolicy.allowedPackage("com.glyphix.app","com.glyphix.tv",10,11,"v2.0.0","2.0.0",false,a,a));
        check(!UpdatePolicy.allowedPackage("com.glyphix.app","com.glyphix.app",10,9,"v2.0.0","2.0.0",false,a,a));
        check(!UpdatePolicy.allowedPackage("com.glyphix.app","com.glyphix.app",10,11,"v2.0.0","2.0.0-rc.debug",true,a,a));
        check(!UpdatePolicy.allowedPackage("com.glyphix.app","com.glyphix.app",10,11,"v2.0.0","2.0.0",false,a,b));
        check(!UpdatePolicy.allowedPackage("com.glyphix.app","com.glyphix.app",10,11,"v2.0.0","2.0.0",false,Set.of(),Set.of()));
        System.out.println(checks+" secure update selection checks passed");
    }
}
