import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.concurrent.*;
import javax.net.ssl.*;
public class MeshControllerTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    static void await(MeshViewerController controller,MeshViewerController.State expected)throws InterruptedException{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);while(controller.state()!=expected&&System.nanoTime()<end)Thread.sleep(10);check(controller.state()==expected);
    }
    public static void main(String[] args)throws Exception{
        KeyStore ks=KeyStore.getInstance("PKCS12");try(InputStream in=Files.newInputStream(Paths.get(args[0]))){ks.load(in,"test-only-password".toCharArray());}
        SSLContext host=MeshTls.hostContext(ks,"test-only-password".toCharArray());byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-test"));
        ExecutorService worker=Executors.newSingleThreadExecutor();try(SSLServerSocket server=MeshTls.listen(host,"127.0.0.1",0);MeshViewerController viewer=new MeshViewerController()){
            check(viewer.state()==MeshViewerController.State.IDLE);check(!viewer.start("bad"));check(viewer.state()==MeshViewerController.State.ERROR);
            MeshPairingInvite invite=MeshPairingInvite.create("127.0.0.1",server.getLocalPort(),pin,new SecureRandom());MeshPairingGate gate=new MeshPairingGate(invite.secret(),MeshMonotonicTime.millis());
            Future<MeshHostSession> accepted=worker.submit(()->{MeshHostSession session=new MeshHostSession(new MeshWireSession(PairedTlsChannel.accept(server,gate,MeshMonotonicTime::millis)),MeshMonotonicTime::micros);session.awaitCalibration();return session;});
            check(viewer.start(invite.privateCode()));await(viewer,MeshViewerController.State.CONNECTED);
            try(MeshHostSession sender=accepted.get(8,TimeUnit.SECONDS)){
                float[] bands=new float[8];bands[0]=.8f;sender.publish(bands,50_000);
                long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);boolean shown=false;while(System.nanoTime()<end){if(viewer.preview()[0]>.7f){shown=true;break;}Thread.sleep(5);}check(shown);
                viewer.stop();check(viewer.state()==MeshViewerController.State.DISCONNECTED);check(viewer.preview()[0]==0);
            }catch(IOException expectedIfViewerClosed){check(viewer.state()==MeshViewerController.State.DISCONNECTED);}
        }finally{worker.shutdownNow();}
        System.out.println(checks+" asynchronous viewer controller checks passed");
    }
}
