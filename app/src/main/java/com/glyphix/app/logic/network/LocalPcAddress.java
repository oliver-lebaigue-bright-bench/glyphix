package com.glyphix.app.logic.network;

/** Legacy PCM transport is unencrypted: accept only literal private IPv4 destinations.
 *  No DNS resolution, URL parsing, public endpoints or implicit target switching. */
public final class LocalPcAddress {
    private LocalPcAddress() {}
    public static byte[] parse(String input) {
        if (input == null || input.length() > 32) return null;
        String[] segments = input.trim().split("\\.", -1);
        if (segments.length != 4) return null;
        int[] v = new int[4];
        for (int i=0;i<4;i++) {
            if (!segments[i].matches("0|[1-9][0-9]{0,2}")) return null;
            v[i] = Integer.parseInt(segments[i]);
            if (v[i]>255) return null;
        }
        boolean privateNetwork = v[0]==10 || (v[0]==172 && v[1]>=16 && v[1]<=31) || (v[0]==192 && v[1]==168);
        if (!privateNetwork || v[3]==0 || v[3]==255) return null;
        return new byte[]{(byte)v[0],(byte)v[1],(byte)v[2],(byte)v[3]};
    }
    public static boolean valid(String input) { return parse(input)!=null; }
}
