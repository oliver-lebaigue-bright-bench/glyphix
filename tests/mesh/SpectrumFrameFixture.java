import com.glyphix.app.logic.mesh.SpectrumFrame;
public class SpectrumFrameFixture {
    public static void main(String[] args) {
        byte[] wire = new SpectrumFrame(12,34000,new float[]{0,.1f,.2f,.3f,.4f,.5f,.75f,1}).encode();
        for (byte b : wire) System.out.printf("%02x", Byte.toUnsignedInt(b));
        System.out.println();
    }
}
