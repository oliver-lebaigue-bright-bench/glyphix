package com.glyphix.app.logic.studio;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Atomic, bounded local snapshot. Caller provides an app-private, no-backup directory. */
public final class StudioDraftStore {
    private final File draft;

    public StudioDraftStore(File privateDirectory) {
        if (privateDirectory == null) throw new IllegalArgumentException("Missing private directory");
        draft = new File(privateDirectory, "studio-draft.glyphixshow");
    }

    /** A missing draft is not an error. A corrupt/oversize draft is rejected without modifying it. */
    public StudioProject load() throws IOException {
        if (!draft.exists()) return null;
        try (FileInputStream input = new FileInputStream(draft)) {
            return StudioProjectCodec.read(input);
        }
    }

    /** The old valid snapshot remains intact if encoding, writing, or atomic replacement fails. */
    public void save(StudioProject project) throws IOException {
        byte[] bytes = StudioProjectCodec.encode(project);
        File directory = draft.getParentFile();
        Files.createDirectories(directory.toPath());
        File temporary = File.createTempFile("studio-draft-", ".pending", directory);
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary)) {
                stream.write(bytes);
                stream.getFD().sync();
            }
            // Same-directory move on Android's private filesystem. Do not truncate the old file
            // if the filesystem cannot offer atomic replacement.
            Files.move(temporary.toPath(), draft.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            // If publication failed, remove only our own incomplete temporary.
            Files.deleteIfExists(temporary.toPath());
        }
    }
}
