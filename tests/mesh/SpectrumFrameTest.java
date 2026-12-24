import com.glyphix.app.logic.mesh.SpectrumFrame;
import java.util.Arrays;
public class SpectrumFrameTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("check " + checks); checks++; }
    static void reject(Runnable fn) { try { fn.run(); throw new AssertionError("must reject"); } catch (IllegalArgumentException ex) { checks++; } }
    public static void main(String[] args) {
        float[] data = {0,0.1f,0.2f,0.3f,0.4f,0.5f,0.75f,1};
        SpectrumFrame frame = new SpectrumFrame(12,34000,data);
        data[0] = 1; check(frame.bands()[0] == 0);
        byte[] wire = frame.encode(); check(wire.length == 40);
        SpectrumFrame decoded = SpectrumFrame.decode(wire);
        check(decoded.sequence() == 12); check(decoded.presentationMicros() == 34000);
        for (int i=0;i<8;i++) check(Math.abs(decoded.bands()[i]-frame.bands()[i]) <= 1f/65535);
        check(Arrays.equals(wire,decoded.encode())); decoded.bands()[0]=1; check(decoded.bands()[0] == 0);
        reject(() -> SpectrumFrame.decode(null)); reject(() -> SpectrumFrame.decode(new byte[39]));
        reject(() -> SpectrumFrame.decode(new byte[41]));
        byte[] version=wire.clone(); version[4]=2; reject(() -> SpectrumFrame.decode(version));
        byte[] reserved=wire.clone(); reserved[7]=1; reject(() -> SpectrumFrame.decode(reserved));
        byte[] invalidSeq=wire.clone(); invalidSeq[8]=(byte)0x80; reject(() -> SpectrumFrame.decode(invalidSeq));
        reject(() -> new SpectrumFrame(-1,0,new float[8]));
        reject(() -> new SpectrumFrame(0,-1,new float[8]));
        reject(() -> new SpectrumFrame(0,0,new float[7]));
        float[] invalid = new float[8]; invalid[3]=Float.NaN; reject(() -> new SpectrumFrame(0,0,invalid));
        invalid[3]=Float.POSITIVE_INFINITY; reject(() -> new SpectrumFrame(0,0,invalid));
        invalid[3]=-1; reject(() -> new SpectrumFrame(0,0,invalid));
        invalid[3]=1.01f; reject(() -> new SpectrumFrame(0,0,invalid));
        System.out.println(checks + " mesh-frame checks passed");
    }
}
