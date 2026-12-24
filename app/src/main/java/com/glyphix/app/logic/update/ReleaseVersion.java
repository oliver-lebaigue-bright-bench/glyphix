package com.glyphix.app.logic.update;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** SemVer precedence with support for historical one/two-component tags. */
public final class ReleaseVersion implements Comparable<ReleaseVersion> {
    private static final Pattern VERSION = Pattern.compile("^[vV]?([0-9]+)(?:\\.([0-9]+))?(?:\\.([0-9]+))?(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?$");
    private final BigInteger[] core;
    private final String[] pre;

    private ReleaseVersion(BigInteger[] core, String[] pre) { this.core = core; this.pre = pre; }

    public static ReleaseVersion parse(String value) {
        if (value == null || value.length() > 128) return null;
        Matcher m = VERSION.matcher(value.trim());
        if (!m.matches()) return null;
        BigInteger[] core = new BigInteger[3];
        for (int i = 0; i < 3; i++) {
            String part = m.group(i+1);
            if (part != null && part.length() > 1 && part.charAt(0) == '0') return null;
            core[i] = new BigInteger(part == null ? "0" : part);
        }
        String[] pre = m.group(4) == null ? new String[0] : m.group(4).split("\\.");
        for (String part : pre) if (numeric(part) && part.length() > 1 && part.charAt(0) == '0') return null;
        return new ReleaseVersion(core, pre);
    }

    private static boolean numeric(String s) { return s.matches("[0-9]+"); }

    public static boolean isStable(String value) { ReleaseVersion parsed = parse(value); return parsed != null && parsed.pre.length == 0; }

    public static boolean isNewer(String offered, String installed) {
        ReleaseVersion a = parse(offered), b = parse(installed);
        return a != null && b != null && a.compareTo(b) > 0;
    }

    @Override public int compareTo(ReleaseVersion other) {
        for (int i = 0; i < 3; i++) { int c = core[i].compareTo(other.core[i]); if (c != 0) return c; }
        if (pre.length == 0 || other.pre.length == 0) return Integer.compare(other.pre.length, pre.length);
        for (int i = 0; i < Math.min(pre.length, other.pre.length); i++) {
            String a = pre[i], b = other.pre[i];
            boolean an = numeric(a), bn = numeric(b);
            int c = an && bn ? new BigInteger(a).compareTo(new BigInteger(b)) : an != bn ? (an ? -1 : 1) : a.compareTo(b);
            if (c != 0) return c;
        }
        return Integer.compare(pre.length, other.pre.length);
    }
}
