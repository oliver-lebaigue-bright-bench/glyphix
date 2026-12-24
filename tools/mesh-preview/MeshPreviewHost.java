import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.*;

/** Explicitly launched development host. Sends only static visual test levels, no audio capture. */
public class MeshPreviewHost {
    public static void main(String[] args)throws Exception{
        if(args.length!=5)throw new IllegalArgumentException("Usage: MeshPreviewHost <local-ip> <port> <seconds> <peers> <temporary-keystore>");
        String host=args[0];int port=Integer.parseInt(args[1]),seconds=Integer.parseInt(args[2]),peers=Integer.parseInt(args[3]);
        if(!MeshPairingInvite.isLocalIpv4(host)||port<0||port>65535||seconds<1||seconds>60||peers<1||peers>MeshHub.MAX_PEERS)throw new IllegalArgumentException("Invalid local preview parameters");
        String encoded=System.getenv("GLYPHIX_MESH_KEYSTORE_PASSWORD");if(encoded==null||encoded.isEmpty())throw new IllegalStateException("Use the private ephemeral preview launcher");
        char[] password=encoded.toCharArray();KeyStore ks=KeyStore.getInstance("PKCS12");SSLContext context;
        try{try(InputStream input=Files.newInputStream(Paths.get(args[4]))){ks.load(input,password);}context=MeshTls.hostContext(ks,password);}
        finally{Arrays.fill(password,'\0');}
        byte[] pin=MeshTls.certificatePin((X509Certificate)ks.getCertificate("mesh-preview"));
        ScheduledExecutorService publisher=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"Glyphix-preview-clock");t.setDaemon(true);return t;});
        try(SSLServerSocket server=MeshTls.listen(context,host,port);MeshHub hub=new MeshHub(MeshMonotonicTime::micros)){
            long started=MeshMonotonicTime.millis();
            float[] bands={.12f,.25f,.40f,.55f,.70f,.50f,.32f,.18f};
            publisher.scheduleAtFixedRate(()->hub.broadcast(bands,50_000),0,100,TimeUnit.MILLISECONDS);
            for(int index=0;index<peers;index++){
                if(MeshMonotonicTime.millis()-started>=MeshPairingGate.LIFETIME_MS)break;
                MeshPairingInvite invite=MeshPairingInvite.create(host,server.getLocalPort(),pin,new SecureRandom());
                MeshPairingGate gate=new MeshPairingGate(invite.secret(),MeshMonotonicTime.millis());
                System.out.println("Private pairing code for device "+(index+1)+" of "+peers+" (single-use; share privately):");
                System.out.println(invite.privateCode());
                PairedTlsChannel paired=null;int attempts=0;
                while(paired==null&&!gate.isClosed()&&MeshMonotonicTime.millis()-started<MeshPairingGate.LIFETIME_MS&&attempts<20){
                    try{paired=PairedTlsChannel.accept(server,gate,MeshMonotonicTime::millis);}
                    catch(SocketTimeoutException waiting){}catch(IOException rejected){attempts++;}
                }
                gate.close();if(paired==null){System.out.println("Pairing window ended.");break;}
                MeshHostSession session=new MeshHostSession(new MeshWireSession(paired),MeshMonotonicTime::micros);
                try{session.awaitCalibration();hub.addPairedPeer(session);System.out.println("Paired and synchronised. Active previews: "+hub.peerCount());}
                catch(IOException|RuntimeException ex){session.abort();System.out.println("Calibration failed. No device registered.");}
            }
            server.close();
            if(hub.peerCount()>0){System.out.println("Broadcasting one shared presentation clock to all active previews.");Thread.sleep(seconds*1000L);}
            System.out.println("Preview stopped.");
        }finally{publisher.shutdownNow();}
    }
}
