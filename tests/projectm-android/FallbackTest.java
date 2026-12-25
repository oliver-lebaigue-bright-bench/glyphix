import com.glyphix.app.logic.worlds.ProjectMPreview;
public final class FallbackTest {
    public static void main(String[] args) {
        if(ProjectMPreview.isAvailable() || ProjectMPreview.open()!=null || ProjectMPreview.isAvailable())
            throw new AssertionError("Missing native library must fall back honestly");
        System.out.println("Missing native library fallback passed");
    }
}
