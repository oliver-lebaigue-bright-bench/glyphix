package com.glyphix.app.logic.mesh;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.function.LongSupplier;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/** TLS is established and certificate-pinned BEFORE sending the single-use invitation secret. */
public final class PairedTlsChannel implements Closeable {
    private static final int MAGIC=0x47585031; // GXP1
    private final SSLSocket socket;
    final DataInputStream input;
    final DataOutputStream output;
    private PairedTlsChannel(SSLSocket socket)throws IOException{
        this.socket=socket;input=new DataInputStream(new BufferedInputStream(socket.getInputStream()));output=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }
    public static PairedTlsChannel connect(MeshPairingInvite invite)throws IOException,GeneralSecurityException{
        if(invite==null)throw new IllegalArgumentException("Missing pairing invitation");
        SSLSocket socket=(SSLSocket)MeshTls.pinnedClientContext(invite.certificatePin()).getSocketFactory().createSocket();
        byte[] secret=invite.secret();
        try{
            MeshTls.configure(socket);socket.connect(new InetSocketAddress(invite.host(),invite.port()),3000);socket.startHandshake();
            PairedTlsChannel channel=new PairedTlsChannel(socket);channel.output.writeInt(MAGIC);channel.output.write(secret);channel.output.flush();
            if(channel.input.readUnsignedByte()!=1)throw new IOException("Pairing rejected");return channel;
        }catch(IOException|RuntimeException ex){socket.close();throw ex;}finally{Arrays.fill(secret,(byte)0);}
    }
    public static PairedTlsChannel accept(SSLServerSocket server,MeshPairingGate gate,LongSupplier monotonicMillis)throws IOException{
        if(server==null||gate==null||monotonicMillis==null||gate.isClosed())throw new IllegalStateException("Pairing invitation unavailable");
        SSLSocket socket=(SSLSocket)server.accept();byte[] candidate=new byte[MeshPairingInvite.SECRET_BYTES];
        try{
            MeshTls.configure(socket);socket.startHandshake();PairedTlsChannel channel=new PairedTlsChannel(socket);
            if(channel.input.readInt()!=MAGIC)throw new IOException("Invalid pairing protocol");channel.input.readFully(candidate);
            boolean authorized=gate.authorize(candidate,monotonicMillis.getAsLong());channel.output.writeByte(authorized?1:0);channel.output.flush();
            if(!authorized)throw new IOException("Pairing rejected");return channel;
        }catch(IOException|RuntimeException ex){socket.close();throw ex;}finally{Arrays.fill(candidate,(byte)0);}
    }
    @Override public void close()throws IOException{socket.close();}
}
