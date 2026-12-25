import com.glyphix.app.util.AdaptiveLayout;
public final class AdaptiveLayoutTest {
    private static int checked;
    private static void equal(int expected,int actual){if(expected!=actual)throw new AssertionError(expected+" != "+actual);checked++;}
    public static void main(String[] args){
        equal(1,AdaptiveLayout.contentWidthDp(0));equal(320,AdaptiveLayout.contentWidthDp(320));equal(393,AdaptiveLayout.contentWidthDp(393));
        equal(599,AdaptiveLayout.contentWidthDp(599));equal(600,AdaptiveLayout.contentWidthDp(600));equal(800,AdaptiveLayout.contentWidthDp(800));equal(840,AdaptiveLayout.contentWidthDp(1280));equal(840,AdaptiveLayout.contentWidthDp(1920));
        equal(6,AdaptiveLayout.edgeDp(393,6));equal(16,AdaptiveLayout.edgeDp(599,16));equal(24,AdaptiveLayout.edgeDp(600,6));equal(24,AdaptiveLayout.edgeDp(1024,16));equal(0,AdaptiveLayout.edgeDp(320,-5));
        System.out.println(checked+" adaptive layout checks passed");
    }
}
