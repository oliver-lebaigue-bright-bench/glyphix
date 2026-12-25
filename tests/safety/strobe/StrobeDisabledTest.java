import com.glyphix.app.logic.AudioProcessor;
import com.glyphix.app.logic.GlyphRenderer;
import com.glyphix.app.model.DeviceProfile;
import java.util.Arrays;

/** Exercise the actual renderer using static visual-envelope fixture data only. */
public final class StrobeDisabledTest {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static AudioProcessor.VisualizerConfig fixture() {
        var a = new AudioProcessor.ZoneSpec(20, 120, Float.NaN, Float.NaN);
        var b = new AudioProcessor.ZoneSpec(120, 600, Float.NaN, Float.NaN);
        var low = new AudioProcessor.FrequencyRange(20, 120);
        var high = new AudioProcessor.FrequencyRange(120, 600);
        return new AudioProcessor.VisualizerConfig("visual-fixture", "Visual test", .8f,
                new AudioProcessor.ZoneSpec[]{a,b}, new AudioProcessor.FrequencyRange[]{low,high},
                new int[][]{{0},{1}});
    }

    public static void main(String[] args) {
        var baseline = new GlyphRenderer(1f, false, DeviceProfile.DEVICE_UNKNOWN);
        var legacyRequest = new GlyphRenderer(1f, false, DeviceProfile.DEVICE_UNKNOWN);
        var config = fixture();
        float[] visualLevels = {.4f,.55f}; // No PCM, FFT, playback or hardware.
        for (long t=0; t<=1500; t+=10) {
            baseline.setStrobeEnabled(false);
            legacyRequest.setStrobeEnabled(true);
            int[] normal = baseline.processFrame(visualLevels, config, t);
            int[] refused = legacyRequest.processFrame(visualLevels, config, t);
            check(Arrays.equals(normal,refused), "Legacy true request altered output at "+t);
            float[] a=baseline.getCurrentLightState(),b=legacyRequest.getCurrentLightState();
            check(Arrays.equals(a,b), "Legacy request altered state at "+t);
            check(a.length==2 && a[0]>0 && a[1]>0, "Normal two-zone effect did not remain active");
        }
        baseline.resetState(config);legacyRequest.resetState(config);
        baseline.setStrobeEnabled(false);legacyRequest.setStrobeEnabled(true);
        var silent=new float[]{0f,0f};
        check(Arrays.equals(baseline.processFrame(silent,config,1600),legacyRequest.processFrame(silent,config,1600)),
                "Silence differs under legacy true");
        check(Arrays.equals(legacyRequest.getCurrentLightState(),new float[]{0,0}),"Silent reset should remain off");
        System.out.println(checks+" actual renderer strobe-disabled checks passed");
    }
}
