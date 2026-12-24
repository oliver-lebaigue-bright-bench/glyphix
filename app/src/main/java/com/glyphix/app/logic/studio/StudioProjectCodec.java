package com.glyphix.app.logic.studio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * GXS2 attributed visual project wrapping a bounded GXT1 timeline. Legacy GXT1
 * files import with no creator claim. Metadata is never interpreted as markup or a path.
 */
public final class StudioProjectCodec {
    private static final int MAGIC = 0x47585332;
    private static final int LEGACY_MAGIC = 0x47585431;
    public static final int MAX_BYTES = TimelineCodec.MAX_BYTES + 2 * StudioProject.MAX_TEXT_BYTES + 12;

    private StudioProjectCodec() {}

    public static byte[] encode(StudioProject project) {
        if (project == null) throw new IllegalArgumentException("Missing project");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            writeText(out, project.title());
            writeText(out, project.creator());
            byte[] timeline = TimelineCodec.encode(project.timeline());
            out.writeInt(timeline.length);
            out.write(timeline);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not encode project", ex);
        }
        if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("Project exceeds size limit");
        return bytes.toByteArray();
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        out.writeShort(utf8.length);
        out.write(utf8);
    }

    private static String readText(DataInputStream in) throws IOException {
        int length = in.readUnsignedShort();
        if (length > StudioProject.MAX_TEXT_BYTES || length > in.available())
            throw new IllegalArgumentException("Invalid metadata length");
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            throw new IllegalArgumentException("Invalid metadata encoding", ex);
        }
    }

    /** Reads at most MAX_BYTES + 1, including non-seekable Android content streams. Caller closes stream. */
    public static StudioProject read(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("Missing input");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (;;) {
            int remaining = MAX_BYTES + 1 - out.size();
            int amount = input.read(buffer, 0, Math.min(buffer.length, remaining));
            if (amount < 0) break;
            if (amount == 0) {
                int next = input.read();
                if (next < 0) break;
                out.write(next);
            } else {
                out.write(buffer, 0, amount);
            }
            if (out.size() > MAX_BYTES) throw new IllegalArgumentException("Project exceeds size limit");
        }
        return decode(out.toByteArray());
    }

    public static StudioProject decode(byte[] input) {
        if (input == null || input.length < 4 || input.length > MAX_BYTES)
            throw new IllegalArgumentException("Invalid project size");
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(input))) {
            int magic = in.readInt();
            if (magic == LEGACY_MAGIC) return new StudioProject("Imported show", "", TimelineCodec.decode(input));
            if (magic != MAGIC) throw new IllegalArgumentException("Unknown project version");
            String title = readText(in);
            String creator = readText(in);
            int length = in.readInt();
            if (length < 14 || length > TimelineCodec.MAX_BYTES || length != in.available())
                throw new IllegalArgumentException("Invalid timeline size in project");
            byte[] timeline = new byte[length];
            in.readFully(timeline);
            return new StudioProject(title, creator, TimelineCodec.decode(timeline));
        } catch (IOException ex) {
            throw new IllegalArgumentException("Incomplete project", ex);
        }
    }
}
