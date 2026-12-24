import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.concurrent.*;
import javax.net.ssl.*;
public class MeshLocalHostTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    static void await(java.util.function.BooleanSupplier condition)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(10);
        check(condition.getAsBoolean(),"condition completed");
    }
    public static void main(String[] args)throws Exception{
        KeyStore ks=KeyStore.getInstance("PKCS12");try(InputStream in=Files.newInputStream(Paths.get(args[0]))){ks.load(in,"test-only-password".toCharArray());}
        SSLContext identity=MeshTls.hostContext(ks,"test-only-password".toCharArray());
        byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-test"));
        float[] bounds=MeshLocalHost.visualBands(new float[]{Float.NaN,-1,2,.8f,.3f,.5f,.6f,.7f});
        check(bounds[0]==0&&bounds[1]==0&&bounds[2]==1,"bounded visual mapping");
        try(MeshLocalHost host=new MeshLocalHost(identity,pin,"127.0.0.1");MeshViewerController first=new MeshViewerController();MeshViewerController second=new MeshViewerController()){
            String invite=host.createInvitation(); check(!invite.isEmpty(),"fresh invite");
            check(first.start(invite),"start first");await(()->first.state()==MeshViewerController.State.CONNECTED);await(()->host.peerCount()==1&&host.invitation().isEmpty());
            String next=host.createInvitation();check(!next.equals(invite),"fresh code for second");
            check(second.start(next),"start second");await(()->second.state()==MeshViewerController.State.CONNECTED);await(()->host.peerCount()==2);
            host.publish(new float[]{.5f,.2f,.3f,.4f,.5f,.6f,.7f,.8f});
            await(()->first.preview()[0]>.49f&&second.preview()[0]>.49f);
            host.close();await(()->first.state()==MeshViewerController.State.DISCONNECTED&&second.state()==MeshViewerController.State.DISCONNECTED);
            check(first.preview()[0]==0&&second.preview()[0]==0,"clear stopped preview");
        }
        System.out.println(checks+" local host controller checks passed");
    }
}
