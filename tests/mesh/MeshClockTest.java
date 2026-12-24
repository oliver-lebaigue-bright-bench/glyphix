import com.glyphix.app.logic.mesh.MeshClock;
public class MeshClockTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    public static void main(String[] args) {
        MeshClock c = new MeshClock();
        check(!c.toLocalMicros(1000).isPresent());
        check(c.observe(1000,1600,1650,1250));
        check(c.observe(2000,2600,2650,2250));
        check(!c.offsetMicros().isPresent());
        check(c.observe(3000,3600,3650,3250));
        check(c.offsetMicros().getAsLong() == -500);
        check(c.toLocalMicros(5000).getAsLong() == 4500);
        check(c.observe(10000,30000,30010,20000)); // noisier path is not a trusted low-latency sample
        check(c.offsetMicros().getAsLong() == -500);
        check(!c.observe(1000,2000,1000,1200));
        check(!c.observe(1000,2000,3000,1200));
        check(!c.observe(1000,2000,2000,900000));
        check(!c.toLocalMicros(100).isPresent());
        c.reset(); check(!c.offsetMicros().isPresent());
        System.out.println(checks + " mesh-clock checks passed");
    }
}
