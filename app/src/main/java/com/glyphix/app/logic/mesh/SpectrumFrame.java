package com.glyphix.app.logic.mesh;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** A bounded visualisation-only envelope. No samples, recordings or account data.
 * This codec is NOT an authenticated transport. Use only inside a paired, authenticated session.
 */
public final class SpectrumFrame {
    public static final int BAND_COUNT = 8;
    public static final int ENCODED_BYTES = 40;
    private static final int MAGIC = 0x47584d31; // GXM1
    private static final int VERSION = 1;
    private final long sequence;
    private final long presentationMicros;
    private final float[] bands;

    public SpectrumFrame(long sequence, long presentationMicros, float[] bands) {
        if (sequence < 0 || presentationMicros < 0 || bands == null || bands.length != BAND_COUNT)
            throw new IllegalArgumentException("Invalid frame dimensions");
        this.sequence = sequence;
        this.presentationMicros = presentationMicros;
        this.bands = bands.clone();
        for (float band : this.bands)
            if (!Float.isFinite(band) || band < 0 || band > 1) throw new IllegalArgumentException("Band outside [0,1]");
    }

    public long sequence() { return sequence; }
    public long presentationMicros() { return presentationMicros; }
    public float[] bands() { return bands.clone(); }

    public byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(ENCODED_BYTES).order(ByteOrder.BIG_ENDIAN);
        b.putInt(MAGIC).put((byte)VERSION).put((byte)BAND_COUNT).putShort((short)0);
        b.putLong(sequence).putLong(presentationMicros);
        for (float band : bands) b.putShort((short)Math.round(band * 65535));
        return b.array();
    }

    public static SpectrumFrame decode(byte[] input) {
        if (input == null || input.length != ENCODED_BYTES) throw new IllegalArgumentException("Wrong frame size");
        ByteBuffer b = ByteBuffer.wrap(input).order(ByteOrder.BIG_ENDIAN);
        if (b.getInt() != MAGIC || b.get() != VERSION || b.get() != BAND_COUNT || b.getShort() != 0)
            throw new IllegalArgumentException("Unsupported frame header");
        long sequence = b.getLong(), presentation = b.getLong();
        float[] bands = new float[BAND_COUNT];
        for (int i = 0; i < bands.length; i++) bands[i] = Short.toUnsignedInt(b.getShort()) / 65535f;
        return new SpectrumFrame(sequence, presentation, bands);
    }
}
