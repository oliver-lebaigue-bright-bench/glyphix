package com.glyphix.app.logic;

import com.glyphix.app.model.DeviceProfile;
import java.util.Arrays;

public final class BarMappingTest {
    private static int checks;
    private static void equal(float[] expected,float[] actual) {
        if (!Arrays.equals(expected,actual)) throw new AssertionError(Arrays.toString(actual));
        checks++;
    }
    public static void main(String[] args) {
        for (int type : new int[]{DeviceProfile.DEVICE_NP4A,DeviceProfile.DEVICE_NP4B}) {
            int n=DeviceProfile.getLedCount(type);
            float[] expected=new float[n];
            for(int i=0;i<n;i++)expected[i]=(i+1)*.07f;
            float[] legacy=Arrays.copyOf(expected,n+1);
            legacy[n]=1f; // legacy red recording indicator must not map into any supported LED
            float[] out=new float[n];
            GlyphRenderer.mapZonesToHardwareChannels(legacy,legacy.length,n,type,out);
            equal(expected,out);
            GlyphRenderer.mapZonesToHardwareChannels(expected,expected.length,n,type,out);
            equal(expected,out);
            GlyphRenderer.mapZonesToHardwareChannels(new float[]{.25f},1,n,type,out);
            float[] single=new float[n];Arrays.fill(single,.25f);equal(single,out);
        }
        System.out.println(checks+" actual renderer Glyph Bar mapping checks passed");
    }
}
