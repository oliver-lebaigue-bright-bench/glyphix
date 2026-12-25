import com.glyphix.app.util.OverlayAppearance;
public final class OverlayAppearanceTest {
    private static int checked;
    private static void check(boolean b) { if(!b)throw new AssertionError("overlay opacity");checked++; }
    public static void main(String[] args) {
        check(OverlayAppearance.DEFAULT_OPACITY==65);
        check(OverlayAppearance.percent(-1)==20);check(OverlayAppearance.percent(140)==100);
        for(int alpha=0;alpha<=255;alpha++) {
            int last=0;
            for(int p=0;p<=110;p++) {
                int next=OverlayAppearance.alpha(alpha,p);
                check(next>=last && next<=alpha);last=next;
            }
            check(OverlayAppearance.alpha(alpha,100)==alpha);
        }
        System.out.println(checked+" bounded overlay opacity checks passed");
    }
}
