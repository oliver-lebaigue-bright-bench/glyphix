import com.glyphix.app.logic.device.DeviceReading;
public class DeviceReadingTest {
    private static int count;
    private static void check(boolean value) { if (!value) throw new AssertionError("case " + count); count++; }
    public static void main(String[] args) {
        check(DeviceReading.percent(-1,100)==-1);
        check(DeviceReading.percent(0,0)==-1);
        check(DeviceReading.percent(101,100)==-1);
        check(DeviceReading.percent(0,100)==0);
        check(DeviceReading.percent(500,1000)==50);
        check(DeviceReading.percent(Long.MAX_VALUE,Long.MAX_VALUE)==100);
        for (int i=0;i<=100;i++) check(DeviceReading.percent(i,100)==i);
        check(DeviceReading.celsius(Integer.MIN_VALUE)==null);
        check(DeviceReading.celsius(251)==25.1);
        check(DeviceReading.celsius(-40)==-4.0);
        check(DeviceReading.celsius(1001)==null);
        check(DeviceReading.used(100,50)==50);
        check(DeviceReading.used(100,101)==-1);
        check(DeviceReading.used(-1,-1)==-1);
        check(DeviceReading.used(Long.MAX_VALUE,0)==Long.MAX_VALUE);
        check(!DeviceReading.validRefreshRate(Float.NaN));
        check(!DeviceReading.validRefreshRate(Float.POSITIVE_INFINITY));
        check(!DeviceReading.validRefreshRate(0));
        check(DeviceReading.validRefreshRate(120));
        check(DeviceReading.batteryCondition(1).equals("Not reported"));
        check(DeviceReading.batteryCondition(2).equals("Normal"));
        check(DeviceReading.batteryCondition(99).equals("Not reported"));
        System.out.println(count + " real-device reading checks passed");
    }
}
