import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.concurrent.*;
import javax.net.ssl.*;
public class MeshMultiSessionTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    static void await(MeshViewerController c,MeshViewerController.State s)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);while(c.state()!=s&&System.nanoTime()<end)Thread.sleep(10);check(c.state()==s);}
    static MeshHostSession pair(SSLServerSocket server,byte[] pin,MeshViewerController viewer,ExecutorService worker)throws Exception{
        MeshPairingInvite invite=MeshPairingInvite.create("127.0.0.1",server.getLocalPort(),pin,new SecureRandom());
        MeshPairingGate gate=new MeshPairingGate(invite.secret(),MeshMonotonicTime.millis());
        Future<MeshHostSession> accepted=worker.submit(()->{MeshHostSession h=new MeshHostSession(new MeshWireSession(PairedTlsChannel.accept(server,gate,MeshMonotonicTime::millis)),MeshMonotonicTime::micros);h.awaitCalibration();return h;});
        check(viewer.start(invite.privateCode()));await(viewer,MeshViewerController.State.CONNECTED);return accepted.get(8,TimeUnit.SECONDS);
    }
    public static void main(String[] args)throws Exception{
        KeyStore ks=KeyStore.getInstance("PKCS12");try(InputStream in=Files.newInputStream(Paths.get(args[0]))){ks.load(in,"test-only-password".toCharArray());}
        SSLContext host=MeshTls.hostContext(ks,"test-only-password".toCharArray());byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-test"));
        ExecutorService worker=Executors.newSingleThreadExecutor();try(SSLServerSocket server=MeshTls.listen(host,"127.0.0.1",0);MeshViewerController v1=new MeshViewerController();MeshViewerController v2=new MeshViewerController();MeshHub hub=new MeshHub(MeshMonotonicTime::micros)){
            hub.addPairedPeer(pair(server,pin,v1,worker));hub.addPairedPeer(pair(server,pin,v2,worker));check(hub.peerCount()==2);
            float[] levels=new float[8];levels[0]=.6f;hub.broadcast(levels,100_000);
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);boolean both=false;while(System.nanoTime()<end){if(v1.preview()[0]>.59f&&v2.preview()[0]>.59f){both=true;break;}Thread.sleep(5);}check(both);
            hub.close();await(v1,MeshViewerController.State.DISCONNECTED);await(v2,MeshViewerController.State.DISCONNECTED);check(v1.preview()[0]==0&&v2.preview()[0]==0);
        }finally{worker.shutdownNow();}
        System.out.println(checks+" two-viewer encrypted fan-out checks passed");
    }
}
