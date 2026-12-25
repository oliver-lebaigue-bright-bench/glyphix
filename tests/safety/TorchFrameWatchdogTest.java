import com.glyphix.app.logic.safety.TorchFrameWatchdog;

public final class TorchFrameWatchdogTest {
    private static int checks;
    private static void check(boolean ok,String name){ if(!ok)throw new AssertionError(name); checks++; }
    public static void main(String[] args) {
        var g=new TorchFrameWatchdog();
        check(!g.isArmed(),"off by default");
        check(!g.acceptFrame(0,0),"no auto-arm");
        check(!g.armIfIdle(-1),"negative clock");
        check(g.armIfIdle(10),"explicit session");
        check(!g.shouldStop(1509),"startup grace");
        check(!g.armIfIdle(1510),"repeat arm cannot extend initial timeout");
        check(!g.isArmed()&&!g.acceptFrame(1510,1510),"late frame cannot re-arm");
        check(g.armIfIdle(2000),"new explicit grant");
        check(g.acceptFrame(2050,2050),"fresh frame");
        check(!g.shouldStop(2799),"before stale limit");
        check(g.shouldStop(2800),"exact stale deadline");
        check(!g.isArmed()&&!g.acceptFrame(2800,2800),"no automatic restart");
        check(g.armIfIdle(3000),"new grant");
        check(g.acceptFrame(3100,3300),"bounded callback delay");
        check(g.shouldStop(3850),"deadline based on due time not delayed callback");
        check(g.armIfIdle(4000),"new grant");
        check(!g.acceptFrame(4000,4750),"stale queued frame cannot prime output");
        check(!g.isArmed(),"stale frame disarms");
        check(g.armIfIdle(5000)&&!g.acceptFrame(5002,5001),"future frame disarms");
        check(g.armIfIdle(6000)&&g.acceptFrame(6010,6010),"fresh");
        check(!g.acceptFrame(6009,6011),"out-of-order presentation disarms");
        check(g.armIfIdle(7000)&&g.shouldStop(6999),"backward monotonic clock");
        check(g.armIfIdle(8000),"explicit reset test");
        g.reset();
        check(!g.isArmed()&&!g.acceptFrame(8001,8001),"explicit stop rejects late frames");
        check(g.armIfIdle(9000),"ongoing stream");
        for(long t=9010;t<12000;t+=10) {
            check(g.acceptFrame(t,t),"regular synthetic visual frame");
            check(!g.shouldStop(t),"watchdog remains armed with data");
        }
        check(g.shouldStop(11990+750),"final dropped stream expires");
        System.out.println(checks+" torch no-frame watchdog checks passed");
    }
}
