import com.glyphix.app.logic.studio.*;
import java.util.*;

public class StudioEditorTest {
    static int checks;
    static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    static void rejects(Runnable edit) {
        try { edit.run(); throw new AssertionError("Invalid edit accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    public static void main(String[] args) {
        StudioEditor editor = new StudioEditor();
        StudioProject initial = editor.project();
        editor.metadata("Scene", "Author");
        check(editor.project().title().equals("Scene"), "metadata");
        check(initial.title().equals("New show"), "immutable snapshot");
        editor.addTrack("extra");
        editor.putKey("extra", 1000, .4f);
        editor.putKey("extra", 3000, .8f);
        check(Math.abs(editor.project().timeline().tracks().get(3).valueAt(2000) - .6f) < .001f, "interpolation");
        editor.putKey("extra", 1000, .2f);
        check(editor.project().timeline().tracks().get(3).keyframes().size() == 2, "upsert");
        editor.moveKey("extra", 1000, 1500, .25f);
        check(editor.project().timeline().tracks().get(3).keyframes().get(0).atMs == 1500, "move key");
        StudioProject before = editor.project();
        rejects(() -> editor.moveKey("extra", 1500, 3000, .5f));
        check(editor.project() == before, "invalid move is atomic");
        rejects(() -> editor.putKey("extra", 10_001, 1));
        rejects(() -> editor.putKey("extra", -1, 0));
        rejects(() -> editor.putKey("extra", 100, Float.NaN));
        rejects(() -> editor.putKey("extra", 100, 1.1f));
        rejects(() -> editor.removeKey("extra", 999));
        rejects(() -> editor.moveKey("extra", 999, 300, .5f));
        rejects(() -> editor.duration(2500));
        rejects(() -> editor.addTrack("extra"));
        rejects(() -> editor.renameTrack("extra", "channel_1"));
        rejects(() -> editor.renameTrack("extra", "bad zone"));
        rejects(() -> editor.removeTrack("missing"));
        check(editor.project() == before, "all invalid edits are atomic");

        editor.renameTrack("extra", "renamed");
        editor.removeKey("renamed", 1500);
        editor.removeTrack("renamed");
        check(editor.project().timeline().tracks().size() == 3, "delete track");
        editor.undo();
        check(editor.project().timeline().tracks().get(3).keyframes().size() == 1, "undo delete track");
        editor.undo();
        check(editor.project().timeline().tracks().get(3).keyframes().size() == 2, "undo delete key");
        editor.redo();
        check(editor.project().timeline().tracks().get(3).keyframes().size() == 1, "redo");
        editor.addTrack("another");
        check(!editor.canRedo(), "new edit clears redo");

        StudioEditor bounded = new StudioEditor();
        for (int i = 0; i < 80; i++) bounded.metadata("Show " + i, "");
        int undone = 0;
        while (bounded.canUndo()) { bounded.undo(); undone++; }
        check(undone == StudioEditor.HISTORY_LIMIT, "bounded undo stack");
        int redone = 0;
        while (bounded.canRedo()) { bounded.redo(); redone++; }
        check(redone == StudioEditor.HISTORY_LIMIT, "bounded redo stack");
        check(bounded.project().title().equals("Show 79"), "redo restores latest");

        StudioProject imported = new StudioProject("Imported", "Creator", new LightTimeline(10, Collections.emptyList()));
        StudioProject previous = editor.project();
        editor.replace(imported);
        check(editor.project() == imported, "import");
        editor.undo();
        check(editor.project() == previous, "undo import");
        for (int i = 0; editor.project().timeline().tracks().size() < LightTimeline.MAX_TRACKS; i++) editor.addTrack("x" + i);
        rejects(() -> editor.addTrack("overflow"));
        System.out.println(checks + " Studio editor checks passed");
    }
}
