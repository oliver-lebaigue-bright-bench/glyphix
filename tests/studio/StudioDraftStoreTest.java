import com.glyphix.app.logic.studio.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public class StudioDraftStoreTest {
    static int checks;
    static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    interface Throwing { void run() throws Exception; }
    static void rejects(Throwing action) throws Exception {
        try { action.run(); throw new AssertionError("Invalid draft accepted"); }
        catch (IllegalArgumentException | IOException expected) { checks++; }
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("glyphix-studio-draft-");
        try {
            Path directory = root.resolve("private");
            StudioDraftStore store = new StudioDraftStore(directory.toFile());
            check(store.load() == null, "missing draft");
            StudioProject first = StudioEditor.example().withMetadata("First draft", "Creator");
            StudioProject second = first.withMetadata("Latest draft", "Creator");
            store.save(first);
            check(Arrays.equals(StudioProjectCodec.encode(first), StudioProjectCodec.encode(store.load())), "atomic save roundtrip");
            rejects(() -> store.save(null));
            check(store.load().title().equals("First draft"), "invalid save leaves old draft");
            store.save(second);
            check(store.load().title().equals("Latest draft"), "atomic replacement");

            Path file = directory.resolve("studio-draft.glyphixshow");
            byte[] invalid = new byte[StudioProjectCodec.MAX_BYTES + 1];
            Files.write(file, invalid);
            rejects(store::load);
            check(Files.size(file) == invalid.length, "oversize file preserved on failed restore");
            Files.write(file, new byte[]{1,2,3});
            rejects(store::load);
            check(Arrays.equals(Files.readAllBytes(file), new byte[]{1,2,3}), "corrupt file is not overwritten");
            store.save(first);
            check(store.load().title().equals("First draft"), "valid edit can replace corrupt draft");

            Path debounced = root.resolve("debounced");
            StudioDraftStore target = new StudioDraftStore(debounced.toFile());
            try (StudioDraftAutosave auto = new StudioDraftAutosave(target, 60_000)) {
                auto.submit(first);
                auto.submit(second);
                check(auto.state() == StudioDraftAutosave.State.PENDING, "debounce pending");
                check(target.load() == null, "no early disk write");
                check(auto.restore().get(5, TimeUnit.SECONDS).title().equals("Latest draft"), "reopen sees pending latest");
                auto.flush().get(5, TimeUnit.SECONDS);
                check(auto.state() == StudioDraftAutosave.State.SAVED, "flush saved");
                check(target.load().title().equals("Latest draft"), "only latest snapshot persisted");
            }
            try (StudioDraftAutosave restart = new StudioDraftAutosave(target, 60_000)) {
                check(restart.restore().get(5, TimeUnit.SECONDS).title().equals("Latest draft"), "restore after restart with fresh controller");
            }

            // Closing the editor queues a final write without waiting on filesystem IO.
            StudioDraftStore closing = new StudioDraftStore(root.resolve("closing").toFile());
            StudioDraftAutosave closeSave = new StudioDraftAutosave(closing, 60_000);
            closeSave.submit(second);
            closeSave.close();
            StudioProject restored = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (restored == null && System.nanoTime() < deadline) {
                Thread.sleep(20);
                restored = closing.load();
            }
            check(restored != null && restored.title().equals("Latest draft"), "close flushes latest");

            Path failed = root.resolve("failure");
            Files.createDirectories(failed.resolve("studio-draft.glyphixshow"));
            StudioDraftStore unavailable = new StudioDraftStore(failed.toFile());
            try (StudioDraftAutosave auto = new StudioDraftAutosave(unavailable, 60_000)) {
                auto.submit(second);
                auto.flush().get(5, TimeUnit.SECONDS);
                check(auto.state() == StudioDraftAutosave.State.FAILED, "write failure reported");
                check(auto.restore().get(5, TimeUnit.SECONDS).title().equals("Latest draft"), "failed write retains in-memory draft");
                try (Stream<Path> children = Files.list(failed)) {
                    check(children.noneMatch(path -> path.getFileName().toString().endsWith(".pending")), "failed replacement cleaned temporary");
                }
                check(Files.isDirectory(failed.resolve("studio-draft.glyphixshow")), "failed replacement did not destroy destination");
                Files.delete(failed.resolve("studio-draft.glyphixshow"));
                auto.flush().get(5, TimeUnit.SECONDS);
                check(auto.state() == StudioDraftAutosave.State.SAVED, "manual retry works");
                check(unavailable.load().title().equals("Latest draft"), "retried draft restored");
            }
            System.out.println(checks + " Studio local draft checks passed");
        } finally {
            // Only our freshly allocated test directory, never a project/user directory.
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))
                    Files.deleteIfExists(path);
            }
        }
    }
}
