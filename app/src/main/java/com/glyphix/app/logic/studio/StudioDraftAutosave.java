package com.glyphix.app.logic.studio;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Serial, cancellable-by-replacement autosave. One writer, one pending latest valid project.
 * UI callers only submit immutable snapshots. No filesystem IO happens on the UI thread.
 */
public final class StudioDraftAutosave implements AutoCloseable {
    public enum State { IDLE, PENDING, SAVING, SAVED, FAILED }
    private final StudioDraftStore store;
    private final long delayMs;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "GlyphixStudioDraft");
        thread.setDaemon(true);
        return thread;
    });
    private ScheduledFuture<?> pending;
    private StudioProject latest;
    private long revision, writtenRevision;
    private boolean closed;
    private volatile State state = State.IDLE;

    public StudioDraftAutosave(StudioDraftStore store) { this(store, 600); }
    public StudioDraftAutosave(StudioDraftStore store, long delayMs) {
        if (store == null || delayMs < 0 || delayMs > 60_000)
            throw new IllegalArgumentException("Invalid draft autosave configuration");
        this.store = store;
        this.delayMs = delayMs;
    }

    public State state() { return state; }

    /** Restore the latest in-memory snapshot, even if a pending disk write has not run yet. */
    public synchronized Future<StudioProject> restore() {
        if (closed) throw new IllegalStateException("Autosaver closed");
        return worker.submit(() -> {
            StudioProject inMemory;
            synchronized (this) { inMemory = latest; }
            return inMemory != null ? inMemory : store.load();
        });
    }

    public synchronized void submit(StudioProject snapshot) {
        if (snapshot == null) throw new IllegalArgumentException("Missing draft");
        if (closed) throw new IllegalStateException("Autosaver closed");
        latest = snapshot;
        revision++;
        state = State.PENDING;
        cancelPending();
        pending = worker.schedule(this::persistLatest, delayMs, TimeUnit.MILLISECONDS);
    }

    /** Promptly save the pending latest draft (for backgrounding, closing the editor, or retry). */
    public synchronized Future<?> flush() {
        if (closed) return CompletableFuture.completedFuture(null);
        cancelPending();
        return worker.submit(this::persistLatest);
    }

    private void cancelPending() {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }

    private void persistLatest() {
        StudioProject snapshot;
        long toWrite;
        synchronized (this) {
            if (latest == null || writtenRevision == revision) return;
            snapshot = latest;
            toWrite = revision;
            state = State.SAVING;
        }
        boolean saved = false;
        try {
            store.save(snapshot);
            saved = true;
        } catch (Exception ex) {
            // Keep the latest in memory. Report failure without logging project data or paths.
        } finally {
            synchronized (this) {
                if (saved) writtenRevision = toWrite;
                state = revision != toWrite ? State.PENDING : (saved ? State.SAVED : State.FAILED);
            }
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        flush(); // Queue final save; never block caller while shutting down.
        closed = true;
        worker.shutdown();
    }
}
