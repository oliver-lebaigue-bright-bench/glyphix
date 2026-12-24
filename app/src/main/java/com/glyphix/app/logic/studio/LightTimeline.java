package com.glyphix.app.logic.studio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Immutable visual preview timeline. Values are requests, never direct hardware commands. */
public final class LightTimeline {
    public static final long MAX_DURATION_MS = 7_200_000;
    public static final int MAX_TRACKS = 64;
    public static final int MAX_KEYFRAMES = 10_000;
    public static final class Keyframe {
        public final long atMs;
        public final float intensity;
        public Keyframe(long atMs, float intensity) {
            if (atMs < 0 || atMs > MAX_DURATION_MS || !Float.isFinite(intensity) || intensity < 0 || intensity > 1)
                throw new IllegalArgumentException("Invalid keyframe");
            this.atMs = atMs; this.intensity = intensity;
        }
    }
    public static final class Track {
        public final String zone;
        private final List<Keyframe> keys;
        public Track(String zone, List<Keyframe> keyframes) {
            if (zone == null || !zone.matches("[A-Za-z0-9_-]{1,48}") || keyframes == null || keyframes.size() > MAX_KEYFRAMES)
                throw new IllegalArgumentException("Invalid track");
            this.zone = zone;
            ArrayList<Keyframe> copy = new ArrayList<>(keyframes);
            if (copy.contains(null)) throw new IllegalArgumentException("Missing keyframe");
            copy.sort(Comparator.comparingLong(k -> k.atMs));
            for (int i=1;i<copy.size();i++) if (copy.get(i-1).atMs == copy.get(i).atMs)
                throw new IllegalArgumentException("Duplicate keyframe time");
            keys = Collections.unmodifiableList(copy);
        }
        public List<Keyframe> keyframes() { return keys; }
        public float valueAt(long timeMs) {
            if (keys.isEmpty() || timeMs < keys.get(0).atMs) return 0;
            int lo=0, hi=keys.size()-1;
            while (lo<hi) { int mid=(lo+hi+1)/2; if (keys.get(mid).atMs<=timeMs) lo=mid; else hi=mid-1; }
            Keyframe left=keys.get(lo);
            if (lo==keys.size()-1 || left.atMs==timeMs) return left.intensity;
            Keyframe right=keys.get(lo+1);
            double fraction=(double)(timeMs-left.atMs)/(right.atMs-left.atMs);
            return (float)(left.intensity+(right.intensity-left.intensity)*fraction);
        }
    }
    private final long durationMs;
    private final List<Track> tracks;
    public LightTimeline(long durationMs, List<Track> tracks) {
        if (durationMs <= 0 || durationMs > MAX_DURATION_MS || tracks == null || tracks.size() > MAX_TRACKS)
            throw new IllegalArgumentException("Invalid timeline");
        Set<String> names = new HashSet<>(); int count=0;
        for (Track track:tracks) {
            if (track==null || !names.add(track.zone)) throw new IllegalArgumentException("Duplicate/missing zone");
            count+=track.keys.size(); if (count>MAX_KEYFRAMES) throw new IllegalArgumentException("Too many keyframes");
            if (!track.keys.isEmpty() && track.keys.get(track.keys.size()-1).atMs > durationMs)
                throw new IllegalArgumentException("Keyframe after timeline end");
        }
        this.durationMs=durationMs; this.tracks=Collections.unmodifiableList(new ArrayList<>(tracks));
    }
    public long durationMs() { return durationMs; }
    public List<Track> tracks() { return tracks; }
    public float[] previewAt(long timeMs) {
        float[] result=new float[tracks.size()];
        if (timeMs<0 || timeMs>=durationMs) return result;
        for(int i=0;i<result.length;i++) result[i]=tracks.get(i).valueAt(timeMs);
        return result;
    }
}
