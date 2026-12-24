package com.glyphix.app.logic.terms;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Version-bound local acknowledgement; a material text change must increment VERSION. */
public final class TermsAcceptancePolicy {
    // Terms review approved by the release owner, as reported by Colm on 24 December.
    public static final String VERSION = "2026-12-24-v1";
    private static final byte[] CURRENT = ("glyphix-terms:" + VERSION + "\n").getBytes(StandardCharsets.US_ASCII);
    public static final int RECORD_BYTES = CURRENT.length;

    private TermsAcceptancePolicy() {}

    public static boolean canAccept(boolean termsChecked, boolean warningChecked) {
        return termsChecked && warningChecked;
    }

    public static boolean isCurrent(byte[] stored) {
        return stored != null && Arrays.equals(CURRENT, stored);
    }

    public static byte[] acceptanceRecord(boolean termsChecked, boolean warningChecked) {
        if (!canAccept(termsChecked, warningChecked)) {
            throw new IllegalArgumentException("Explicit terms and safety acknowledgement required");
        }
        return CURRENT.clone();
    }
}
