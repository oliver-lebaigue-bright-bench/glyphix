import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import javax.net.ssl.*;

/** Explicitly launched development host. Sends only static visual test levels, no audio capture. */
public class MeshPreviewHost {
    public static void main(String[] args)throws Exception{
        if(args.length!=4)throw new IllegalArgumentException("Usage: MeshPreviewHost <local-ip> <port> <seconds> <temporary-keystore>");
        String host=args[0];int port=Integer.parseInt(args[1]),seconds=Integer.parseInt(args[2]);
        if(!MeshPairingInvite.isLocalIpv4(host)||port<0||port>65535||seconds<1||seconds>60)throw new IllegalArgumentException("Invalid local preview parameters");
        String encoded=System.getenv("GLYPHIX_MESH_KEYSTORE_PASSWORD");if(encoded==null||encoded.isEmpty())throw new IllegalStateException("Use the private ephemeral preview launcher");
        char[] password=encoded.toCharArray();KeyStore ks=KeyStore.getInstance("PKCS12");SSLContext context;
        try{try(InputStream input=Files.newInputStream(Paths.get(args[3]))){ks.load(input,password);}context=MeshTls.hostContext(ks,password);}
        finally{Arrays.fill(password,'\0');}
        byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-preview"));
        try(SSLServerSocket server=MeshTls.listen(context,host,port)){
            MeshPairingInvite invite=MeshPairingInvite.create(host,server.getLocalPort(),pin,new SecureRandom());
            long started=MeshMonotonicTime.millis();MeshPairingGate gate=new MeshPairingGate(invite.secret(),started);
            System.out.println("Private pairing code (one use; share only with your intended nearby device):");
            System.out.println(invite.privateCode());
            PairedTlsChannel paired=null;int attempts=0;
            while(paired==null&&!gate.isClosed()&&MeshMonotonicTime.millis()-started<MeshPairingGate.LIFETIME_MS&&attempts<20){
                try{paired=PairedTlsChannel.accept(server,gate,MeshMonotonicTime::millis);}
                catch(SocketTimeoutException waiting){}catch(IOException rejected){attempts++;}
            }
            gate.close();if(paired==null){System.out.println("Pairing expired or cancelled.");return;}
            server.close();
            try(MeshHostSession session=new MeshHostSession(new MeshWireSession(paired),MeshMonotonicTime::micros)){
                session.awaitCalibration();System.out.println("Paired and synchronised. Streaming static visual preview only.");
                long end=MeshMonotonicTime.millis()+seconds*1000L;
                float[] bands={.12f,.25f,.40f,.55f,.70f,.50f,.32f,.18f};
                while(MeshMonotonicTime.millis()<end){session.publish(bands,50_000);Thread.sleep(100);}
            }catch(IOException disconnected){System.out.println("Viewer disconnected.");}
            System.out.println("Preview stopped.");
        }
    }
}
