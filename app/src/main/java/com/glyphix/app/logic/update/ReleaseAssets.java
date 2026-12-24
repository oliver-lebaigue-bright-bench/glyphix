package com.glyphix.app.logic.update;

import java.util.Locale;
import java.util.regex.Pattern;

/** Safe filename classification, not a substitute for inspecting the downloaded package. */
public final class ReleaseAssets {
    private static final Pattern NOT_PHONE = Pattern.compile("(^|[-_.])(tv|androidtv|android[-_]?test|test|split|config|debug|unsigned|base)([-_.]|$)",Pattern.CASE_INSENSITIVE);
    private ReleaseAssets() {}
    public static boolean isStandalonePhoneApk(String name) {
        if(name==null || !name.toLowerCase(Locale.ROOT).endsWith(".apk")) return false;
        return !NOT_PHONE.matcher(name.substring(0,name.length()-4)).find();
    }
    public static int rank(String name, String[] supportedAbis) {
        if (!isStandalonePhoneApk(name)) return Integer.MAX_VALUE;
        String lower=name.toLowerCase(Locale.ROOT);
        if (lower.contains("universal") || lower.contains("all-abi") || lower.contains("all_abi")) return 0;
        String declared = lower.matches(".*(arm64[-_]?v8a|aarch64).*") ? "arm64-v8a" : lower.matches(".*(armeabi[-_]?v7a|armv7).*") ? "armeabi-v7a" : lower.matches(".*x86[-_]?64.*") ? "x86_64" : lower.contains("x86") ? "x86" : "";
        if (declared.isEmpty()) return 100; // unspecified; Android package must be verified before installation
        if (supportedAbis!=null) for(int i=0;i<supportedAbis.length;i++) if(declared.equals(supportedAbis[i])) return i+1;
        return Integer.MAX_VALUE;
    }
}
