import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import javax.net.ssl.*;

/** Loopback-only test host, using the exact production Java transport. */
public final class SdkMeshHost {
    public static void main(String[] args) throws Exception {
        if(args.length!=2) throw new IllegalArgumentException("Expected test keystore and mode");
        char[] password="sdk-fixture-only".toCharArray();
        KeyStore identity=KeyStore.getInstance("PKCS12");
        try(InputStream in=Files.newInputStream(Path.of(args[0]))) { identity.load(in,password); }
        SSLContext ssl=MeshTls.hostContext(identity,password);
        byte[] pin=MeshTls.certificatePin((X509Certificate)identity.getCertificate("sdk-test"));
        try(SSLServerSocket server=MeshTls.listen(ssl,"127.0.0.1",0)){
            MeshPairingInvite invite=MeshPairingInvite.create("127.0.0.1",server.getLocalPort(),pin,new SecureRandom());
            MeshPairingGate gate=new MeshPairingGate(invite.secret(),MeshMonotonicTime.millis());
            // Only private subprocess stdout; Python test captures, never logs.
            System.out.println(invite.privateCode()); System.out.flush();
            if(args[1].equals("stream")){
                // A wrong pin client must never send an application token.
                // A second attempt uses the right pin but wrong token.
                for(int i=0;i<2;i++){
                    try(PairedTlsChannel unexpected=PairedTlsChannel.accept(server,gate,MeshMonotonicTime::millis)){
                        throw new AssertionError("Unexpected peer accepted");
                    }catch(IOException rejected){}
                    if(gate.isClosed())throw new AssertionError("Rejected peer consumed invite");
                }
            }
            try(PairedTlsChannel channel=PairedTlsChannel.accept(server,gate,MeshMonotonicTime::millis);
                MeshWireSession wire=new MeshWireSession(channel);
                MeshHostSession host=new MeshHostSession(wire,MeshMonotonicTime::micros)){
                if(!gate.isClosed())throw new AssertionError("One-time token was not consumed");
                host.awaitCalibration();
                float[] bands={.12f,.25f,.40f,.55f,.70f,.50f,.32f,.18f};
                long target=MeshMonotonicTime.micros()+150_000;
                // Known fresh frame, duplicate, and future frame outside the window.
                if(!host.publishAt(bands,target))throw new AssertionError("Frame not published");
                if(args[1].equals("stream")){
                    wire.send(MeshRecord.frame(new SpectrumFrame(0,target,bands)));
                    wire.send(MeshRecord.frame(new SpectrumFrame(1,target+1_000_000,bands)));
                    Thread.sleep(1000);
                }else if(args[1].equals("malformed")){
                    // A valid but unexpected record is an invalid stream exchange.
                    // Production reader must reset on this, not keep displaying.
                    wire.send(MeshRecord.ping(MeshMonotonicTime.micros()));
                    Thread.sleep(100);
                }else{
                    Thread.sleep(1000);
                }
            }catch(IOException ex){
                if(!args[1].equals("revoke")&&!args[1].equals("malformed"))throw ex;
            }
        }
    }
}
