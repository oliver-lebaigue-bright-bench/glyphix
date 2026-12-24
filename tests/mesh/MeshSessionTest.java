import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.*;
public class MeshSessionTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    public static void main(String[] args)throws Exception{
        KeyStore ks=KeyStore.getInstance("PKCS12");try(InputStream in=Files.newInputStream(Paths.get(args[0]))){ks.load(in,"test-only-password".toCharArray());}
        SSLContext host=MeshTls.hostContext(ks,"test-only-password".toCharArray());byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-test"));
        AtomicLong time=new AtomicLong(100000);ExecutorService worker=Executors.newSingleThreadExecutor();try(SSLServerSocket server=MeshTls.listen(host,"127.0.0.1",0)){
            MeshPairingInvite invite=MeshPairingInvite.create("127.0.0.1",server.getLocalPort(),pin,new SecureRandom());MeshPairingGate gate=new MeshPairingGate(invite.secret(),0);
            Future<MeshHostSession> accepted=worker.submit(()->{MeshHostSession session=new MeshHostSession(new MeshWireSession(PairedTlsChannel.accept(server,gate,()->1)),()->time.getAndAdd(1000)+10000);session.awaitCalibration();return session;});
            try(MeshViewerSession viewer=new MeshViewerSession(new MeshWireSession(PairedTlsChannel.connect(invite)),()->time.getAndAdd(1000))){
                check(!viewer.isReady());check(viewer.preview()[0]==0);viewer.calibrate();check(viewer.isReady());
                try(MeshHostSession sender=accepted.get(5,TimeUnit.SECONDS)){
                    float[] bands=new float[8];bands[0]=.5f;
                    sender.publish(bands,50_000);check(viewer.receiveNext());check(viewer.preview()[0]==0);
                    time.addAndGet(60_000);check(Math.abs(viewer.preview()[0]-.5f)<.0001f);
                    time.addAndGet(300_000);check(viewer.preview()[0]==0);
                    sender.publish(bands,50_000);check(viewer.receiveNext());time.addAndGet(60_000);check(viewer.preview()[0]>.49f);
                }
                check(!viewer.receiveNext());check(!viewer.isReady());check(viewer.preview()[0]==0);
            }
        }finally{worker.shutdownNow();}
        System.out.println(checks+" encrypted calibrated mesh-session checks passed");
    }
}
