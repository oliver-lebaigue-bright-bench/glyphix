import com.glyphix.app.logic.worlds.*;

public class WorldsTest {
    private static int checks;
    private static void check(boolean value,String label) { if(!value)throw new AssertionError(label);checks++; }
    private static boolean near(float a,float b){return Math.abs(a-b)<.00001f;}
    public static void main(String[] args) {
        float[] l={1,1,1,1,1,1,1,1},r={0,0,0,0,0,0,0,0};
        WorldEnvelope front=WorldEnvelope.stereo(l,r);
        check(front.isStereo()&&near(front.balance(),-1),"true left balance");
        check(near(front.energy(),.5f),"mean energy");
        check(near(WorldEnvelope.stereo(r,l).balance(),1),"true right balance");
        check(near(WorldEnvelope.stereo(l,l).balance(),0),"symmetric stereo");
        check(!WorldEnvelope.mono(l).isStereo()&&near(WorldEnvelope.mono(l).balance(),0),"mono never invents stereo");
        check(near(WorldEnvelope.silence().balance(),0),"silent");
        l[0]=0;check(near(front.left(0),1),"defensive copy");
        check(!WorldEnvelope.stereo(new float[1],r).isStereo(),"reject malformed stereo dimensions");
        WorldEnvelope malformed=WorldEnvelope.mono(new float[]{Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY,-1,9,.5f,0,1});
        check(near(malformed.left(0),0)&&near(malformed.left(4),1)&&near(malformed.left(5),.5f),"sanitize invalid levels");
        check(near(WorldEnvelope.sample(0,1).balance(),1),"static test source left/right");
        WorldMotion motion=new WorldMotion();
        WorldEnvelope full=WorldEnvelope.mono(new float[]{1,1,1,1,1,1,1,1});
        WorldMotion.Frame f=motion.update(full,0,false);
        check(near(f.energy(),WorldMotion.MAX_STEP),"bounded first step");
        check(near(motion.update(full,499,false).energy(),f.energy()),"reject early samples");
        f=motion.update(full,500,false);
        check(near(f.energy(),.12f),"500ms update");
        for(int i=2;i<100;i++){ f=motion.update(full,i*500L,false);check(f.energy()<=WorldMotion.MAX_LEVEL+.00001f,"ceiling"); }
        f=motion.update(WorldEnvelope.silence(),50_000,false);
        check(near(f.energy(),.18f),"bounded decay");
        f=motion.update(front,50_500,false);
        check(near(f.pan(),-WorldMotion.MAX_PAN_STEP),"bounded pan");
        check(near(motion.update(full,50_600,true).energy(),0),"reduce motion freezes neutral");
        check(near(motion.update(full,-1,false).energy(),0),"invalid monotonic timestamp");
        f=motion.update(full,50_800,false);
        check(near(motion.update(full,50_799,false).energy(),0),"backward clock resets");
        for(WorldGeometry.Scene scene:WorldGeometry.Scene.values()) {
            WorldMotion.Frame frame=motion.update(front,60_000,false);
            var vertices=WorldGeometry.build(scene,frame);
            check(vertices.size()>0&&vertices.size()<=160,"bounded geometry list");
            for(var seg:vertices) {
                for(var p:new WorldGeometry.Point[]{seg.from,seg.to})check(Float.isFinite(p.x)&&Float.isFinite(p.y)&&p.x>=.059f&&p.x<=.941f&&p.y>=.059f&&p.y<=.941f,"viewport bounds");
                check(seg.layer>=0&&seg.layer<3,"palette index");
            }
            check(vertices.size()==WorldGeometry.build(scene,frame).size(),"deterministic geometry");
        }
        check(WorldGeometry.build(null,f).isEmpty(),"empty invalid scene");
        System.out.println("Worlds checks passed: "+checks);
    }
}
