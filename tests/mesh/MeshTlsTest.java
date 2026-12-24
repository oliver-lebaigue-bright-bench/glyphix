import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.concurrent.*;
import javax.net.ssl.*;
public class MeshTlsTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    static void reject(Callable<?> c)throws Exception{try{c.call();throw new AssertionError("must reject");}catch(IOException ex){checks++;}}
    public static void main(String[] args)throws Exception{
        KeyStore ks=KeyStore.getInstance("PKCS12");try(InputStream in=Files.newInputStream(Paths.get(args[0]))){ks.load(in,"test-only-password".toCharArray());}
        SSLContext host=MeshTls.hostContext(ks,"test-only-password".toCharArray());byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-test"));
        ExecutorService worker=Executors.newSingleThreadExecutor();try{
            try(SSLServerSocket server=MeshTls.listen(host,"127.0.0.1",0)){
                MeshPairingInvite invite=MeshPairingInvite.create("127.0.0.1",server.getLocalPort(),pin,new SecureRandom());MeshPairingGate gate=new MeshPairingGate(invite.secret(),0);
                byte[] wrong=pin.clone();wrong[0]^=1;
                Future<Boolean> denied=worker.submit(()->{try(PairedTlsChannel peer=PairedTlsChannel.accept(server,gate,()->1)){return false;}catch(IOException ex){return true;}});
                reject(()->PairedTlsChannel.connect(new MeshPairingInvite(invite.host(),invite.port(),wrong,invite.secret())));check(denied.get(5,TimeUnit.SECONDS));check(!gate.isClosed());
                byte[] wrongSecret=invite.secret();wrongSecret[0]^=1;
                denied=worker.submit(()->{try(PairedTlsChannel peer=PairedTlsChannel.accept(server,gate,()->2)){return false;}catch(IOException ex){return true;}});
                reject(()->PairedTlsChannel.connect(new MeshPairingInvite(invite.host(),invite.port(),pin,wrongSecret)));check(denied.get(5,TimeUnit.SECONDS));check(!gate.isClosed());
                Future<PairedTlsChannel> accepted=worker.submit(()->PairedTlsChannel.accept(server,gate,()->3));
                try(PairedTlsChannel client=PairedTlsChannel.connect(invite);PairedTlsChannel peer=accepted.get(5,TimeUnit.SECONDS)){check(gate.isClosed());}
                try{PairedTlsChannel.accept(server,gate,()->4);throw new AssertionError("reused invite");}catch(IllegalStateException ex){checks++;}
            }
        }finally{worker.shutdownNow();}
        System.out.println(checks+" pinned TLS pairing checks passed");
    }
}
