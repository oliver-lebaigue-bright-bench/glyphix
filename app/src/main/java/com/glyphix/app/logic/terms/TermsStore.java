package com.glyphix.app.logic.terms;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/** Device-local acceptance in noBackupFilesDir; never copied to an account or backed up. */
public final class TermsStore {
    private static final String FILENAME = "glyphix-terms-acceptance";
    private TermsStore() {}

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), FILENAME));
    }

    public static synchronized boolean hasAccepted(Context context) {
        // Bounded exact-size read: missing, truncated, future or old records all fail closed.
        try (FileInputStream input = file(context).openRead()) {
            byte[] data = new byte[TermsAcceptancePolicy.RECORD_BYTES];
            int offset = 0;
            while (offset < data.length) {
                int count = input.read(data, offset, data.length - offset);
                if (count < 1) return false;
                offset += count;
            }
            return input.read() == -1 && TermsAcceptancePolicy.isCurrent(data);
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }

    public static synchronized boolean accept(Context context, boolean termsChecked, boolean warningChecked) {
        if (!TermsAcceptancePolicy.canAccept(termsChecked, warningChecked)) return false;
        AtomicFile record = file(context);
        FileOutputStream output = null;
        try {
            output = record.startWrite();
            output.write(TermsAcceptancePolicy.acceptanceRecord(termsChecked, warningChecked));
            output.getFD().sync();
            record.finishWrite(output);
            output = null;
            return hasAccepted(context);
        } catch (IOException | RuntimeException error) {
            if (output != null) record.failWrite(output);
            return false;
        }
    }
}
