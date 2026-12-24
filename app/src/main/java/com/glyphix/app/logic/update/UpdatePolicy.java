package com.glyphix.app.logic.update;
import java.net.URI;
import java.util.Set;

/** Fail closed for downloads, foreign packages, debug builds, downgrades and mismatched signers. */
public final class UpdatePolicy {
    private static final String PREFIX = "/oliver-lebaigue-bright-bench/glyphix/releases/download/";
    private static final Set<String> CDN = new java.util.HashSet<>(java.util.Arrays.asList("release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com"));
    public static final long MAX_BYTES = 512L*1024*1024;
    private UpdatePolicy(){}
    private static boolean https(URI uri) {
        return uri!=null && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost()!=null &&
            uri.getUserInfo()==null && (uri.getPort()==-1||uri.getPort()==443) && uri.getFragment()==null;
    }
    public static boolean allowedAsset(String url) {
        try {
            URI u=URI.create(url);
            if(!https(u)||!"github.com".equalsIgnoreCase(u.getHost())||u.getRawQuery()!=null) return false;
            String path=u.getPath();
            if(path==null||!path.startsWith(PREFIX)||!path.equals(u.normalize().getPath()))return false;
            String suffix=path.substring(PREFIX.length());
            int slash=suffix.indexOf('/');
            return slash>0&&slash==suffix.lastIndexOf('/')&&ReleaseAssets.isStandalonePhoneApk(suffix.substring(slash+1));
        }catch(RuntimeException malformed){return false;}
    }
    public static boolean allowedRedirect(String url) {
        try { URI u=URI.create(url); return https(u)&&(allowedAsset(url)||CDN.contains(u.getHost().toLowerCase(java.util.Locale.ROOT))); }
        catch(RuntimeException malformed){return false;}
    }
    public static boolean allowedPackage(String installedPackage,String downloadedPackage,long installedCode,long candidateCode,
                                        String requestedVersion,String candidateVersion,boolean debug,Set<String> installedSigners,Set<String> candidateSigners) {
        return installedPackage!=null&&installedPackage.equals(downloadedPackage)&&candidateCode>installedCode&&!debug
            &&sameVersion(requestedVersion,candidateVersion)&&installedSigners!=null&&!installedSigners.isEmpty()&&installedSigners.equals(candidateSigners);
    }
    private static boolean sameVersion(String tag,String actual){
        if(tag==null||actual==null)return false;
        String cleaned=tag.startsWith("v")?tag.substring(1):tag;
        return cleaned.equals(actual);
    }
}
