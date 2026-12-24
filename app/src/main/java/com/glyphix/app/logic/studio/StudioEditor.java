package com.glyphix.app.logic.studio;

import com.glyphix.app.logic.studio.LightTimeline.Keyframe;
import com.glyphix.app.logic.studio.LightTimeline.Track;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/** Single-threaded editor, with immutable snapshots and bounded undo/redo history. */
public final class StudioEditor {
    public static final int HISTORY_LIMIT = 24;
    private final Deque<StudioProject> undo = new ArrayDeque<>();
    private final Deque<StudioProject> redo = new ArrayDeque<>();
    private StudioProject project;

    public StudioEditor() { this(example()); }
    public StudioEditor(StudioProject project) {
        if (project == null) throw new IllegalArgumentException("Missing project");
        this.project = project;
    }

    /** Untimed synthetic visual demo. No music, recordings, or hardware output. */
    public static StudioProject example() {
        return new StudioProject("New show", "", new LightTimeline(10_000, Arrays.asList(
            new Track("channel_1", Arrays.asList(new Keyframe(0, 0), new Keyframe(2500, .6f),
                new Keyframe(5000, .2f), new Keyframe(10_000, 0))),
            new Track("channel_2", Arrays.asList(new Keyframe(0, .15f), new Keyframe(5000, .7f),
                new Keyframe(10_000, 0))),
            new Track("channel_3", Arrays.asList(new Keyframe(0, 0), new Keyframe(6500, .5f),
                new Keyframe(10_000, 0)))
        )));
    }

    public StudioProject project() { return project; }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    private static void push(Deque<StudioProject> deque, StudioProject value) {
        if (deque.size() >= HISTORY_LIMIT) deque.removeLast();
        deque.addFirst(value);
    }

    public void replace(StudioProject next) {
        if (next == null) throw new IllegalArgumentException("Missing project");
        if (next == project) return;
        push(undo, project);
        project = next;
        redo.clear();
    }

    public void undo() {
        if (!canUndo()) return;
        push(redo, project);
        project = undo.removeFirst();
    }

    public void redo() {
        if (!canRedo()) return;
        push(undo, project);
        project = redo.removeFirst();
    }

    public void metadata(String title, String creator) { replace(project.withMetadata(title, creator)); }

    public void duration(long durationMs) {
        replace(project.withTimeline(new LightTimeline(durationMs, project.timeline().tracks())));
    }

    public void addTrack(String zone) {
        List<Track> tracks = copy();
        tracks.add(new Track(zone, Collections.emptyList()));
        commit(tracks);
    }

    public void renameTrack(String zone, String newZone) {
        List<Track> tracks = copy();
        int index = indexFor(tracks, zone);
        tracks.set(index, new Track(newZone, tracks.get(index).keyframes()));
        commit(tracks);
    }

    public void removeTrack(String zone) {
        List<Track> tracks = copy();
        tracks.remove(indexFor(tracks, zone));
        commit(tracks);
    }

    /** Creates key at time or explicitly updates an existing key at same time. */
    public void putKey(String zone, long atMs, float intensity) {
        editKey(zone, null, atMs, intensity, true);
    }

    /** Moves an existing key; never overwrite a key at an occupied destination. */
    public void moveKey(String zone, long oldTimeMs, long newTimeMs, float intensity) {
        editKey(zone, oldTimeMs, newTimeMs, intensity, false);
    }

    private void editKey(String zone, Long existingTime, long atMs, float intensity, boolean upsert) {
        Keyframe next = new Keyframe(atMs, intensity);
        List<Track> tracks = copy();
        int index = indexFor(tracks, zone);
        ArrayList<Keyframe> keys = new ArrayList<>(tracks.get(index).keyframes());
        if (existingTime != null && !keys.removeIf(k -> k.atMs == existingTime))
            throw new IllegalArgumentException("Keyframe does not exist");
        if (upsert) keys.removeIf(k -> k.atMs == atMs);
        else if (keys.stream().anyMatch(k -> k.atMs == atMs))
            throw new IllegalArgumentException("Another keyframe already uses this time");
        keys.add(next);
        tracks.set(index, new Track(zone, keys));
        commit(tracks);
    }

    public void removeKey(String zone, long atMs) {
        List<Track> tracks = copy();
        int index = indexFor(tracks, zone);
        ArrayList<Keyframe> keys = new ArrayList<>(tracks.get(index).keyframes());
        if (!keys.removeIf(k -> k.atMs == atMs)) throw new IllegalArgumentException("Keyframe does not exist");
        tracks.set(index, new Track(zone, keys));
        commit(tracks);
    }

    private List<Track> copy() { return new ArrayList<>(project.timeline().tracks()); }

    private static int indexFor(List<Track> tracks, String zone) {
        for (int i = 0; i < tracks.size(); i++) if (tracks.get(i).zone.equals(zone)) return i;
        throw new IllegalArgumentException("Channel does not exist");
    }

    private void commit(List<Track> tracks) {
        replace(project.withTimeline(new LightTimeline(project.timeline().durationMs(), tracks)));
    }
}
