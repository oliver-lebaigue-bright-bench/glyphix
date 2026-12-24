package com.glyphix.app.logic.studio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Versioned, bounded, visual-only .glyphixshow exchange format. Does not include audio. */
public final class TimelineCodec {
    private static final int MAGIC = 0x47585431; // GXT1
    public static final int MAX_BYTES = 160_000;
    private TimelineCodec() {}

    public static byte[] encode(LightTimeline timeline) {
        if (timeline == null) throw new IllegalArgumentException("Missing timeline");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC); out.writeLong(timeline.durationMs()); out.writeShort(timeline.tracks().size());
            for (LightTimeline.Track track : timeline.tracks()) {
                byte[] name = track.zone.getBytes(StandardCharsets.US_ASCII);
                out.writeByte(name.length); out.write(name); out.writeInt(track.keyframes().size());
                for (LightTimeline.Keyframe key : track.keyframes()) {
                    out.writeLong(key.atMs); out.writeFloat(key.intensity);
                }
            }
        } catch (IOException ex) { throw new IllegalStateException("Could not encode timeline",ex); }
        if (bytes.size()>MAX_BYTES) throw new IllegalArgumentException("Timeline exceeds size limit");
        return bytes.toByteArray();
    }

    public static LightTimeline decode(byte[] input) {
        if (input == null || input.length<14 || input.length>MAX_BYTES) throw new IllegalArgumentException("Invalid timeline size");
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(input))) {
            if (in.readInt()!=MAGIC) throw new IllegalArgumentException("Unknown timeline version");
            long duration=in.readLong(); int trackCount=in.readUnsignedShort();
            if (duration<=0 || duration>LightTimeline.MAX_DURATION_MS || trackCount>LightTimeline.MAX_TRACKS)
                throw new IllegalArgumentException("Invalid timeline header");
            List<LightTimeline.Track> tracks=new ArrayList<>(trackCount); int total=0;
            for (int i=0;i<trackCount;i++) {
                int size=in.readUnsignedByte(); if (size<1 || size>48) throw new IllegalArgumentException("Invalid zone name");
                byte[] name=new byte[size]; in.readFully(name);
                String zone=new String(name, StandardCharsets.US_ASCII);
                int count=in.readInt();
                if (count<0 || count>LightTimeline.MAX_KEYFRAMES-total || count>in.available()/12)
                    throw new IllegalArgumentException("Invalid keyframe count");
                total+=count; List<LightTimeline.Keyframe> keys=new ArrayList<>(count);
                for (int k=0;k<count;k++) keys.add(new LightTimeline.Keyframe(in.readLong(),in.readFloat()));
                tracks.add(new LightTimeline.Track(zone,keys));
            }
            if (in.read()!=-1) throw new IllegalArgumentException("Unexpected trailing timeline data");
            return new LightTimeline(duration,tracks);
        } catch (IOException ex) { throw new IllegalArgumentException("Incomplete timeline",ex); }
    }
}
