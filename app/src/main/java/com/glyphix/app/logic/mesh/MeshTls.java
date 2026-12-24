package com.glyphix.app.logic.mesh;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Standard TLS with explicit out-of-band leaf certificate pinning for a private paired peer. */
public final class MeshTls {
    private MeshTls() {}
    public static byte[] certificatePin(X509Certificate certificate) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
    }
    public static SSLContext hostContext(KeyStore identity,char[] password) throws GeneralSecurityException {
        KeyManagerFactory factory=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());factory.init(identity,password);
        SSLContext context=SSLContext.getInstance("TLS");context.init(factory.getKeyManagers(),null,new SecureRandom());return context;
    }
    static SSLContext pinnedClientContext(byte[] expectedPin) throws GeneralSecurityException {
        if(expectedPin==null||expectedPin.length!=32)throw new IllegalArgumentException("Invalid certificate pin");
        final byte[] pin=expectedPin.clone();
        X509TrustManager pinned=new X509TrustManager(){
            @Override public void checkClientTrusted(X509Certificate[] chain,String authType)throws CertificateException{throw new CertificateException("Client certificate not supported by this viewer");}
            @Override public void checkServerTrusted(X509Certificate[] chain,String authType)throws CertificateException{
                if(chain==null||chain.length==0||authType==null||authType.isEmpty())throw new CertificateException("Missing peer certificate");
                chain[0].checkValidity();
                try{if(!MessageDigest.isEqual(pin,certificatePin(chain[0])))throw new CertificateException("Peer certificate does not match pairing invitation");}
                catch(GeneralSecurityException ex){throw new CertificateException("Peer certificate verification failed",ex);}
            }
            @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        };
        SSLContext context=SSLContext.getInstance("TLS");context.init(null,new TrustManager[]{pinned},new SecureRandom());return context;
    }
    public static SSLServerSocket listen(SSLContext context,String bindHost,int port)throws IOException{
        if(context==null||!MeshPairingInvite.isLocalIpv4(bindHost)||port<0||port>65535)throw new IllegalArgumentException("Require explicit local unicast bind address");
        SSLServerSocket server=(SSLServerSocket)context.getServerSocketFactory().createServerSocket();
        try{server.setEnabledProtocols(protocols(server.getSupportedProtocols()));server.bind(new InetSocketAddress(InetAddress.getByName(bindHost),port),4);server.setSoTimeout(3000);return server;}
        catch(IOException|RuntimeException ex){server.close();throw ex;}
    }
    static void configure(SSLSocket socket)throws IOException{
        socket.setEnabledProtocols(protocols(socket.getSupportedProtocols()));socket.setSoTimeout(3000);socket.setTcpNoDelay(true);
    }
    private static String[] protocols(String[] supported){
        List<String> all=Arrays.asList(supported);List<String> allowed=new ArrayList<>(2);
        if(all.contains("TLSv1.3"))allowed.add("TLSv1.3");if(all.contains("TLSv1.2"))allowed.add("TLSv1.2");
        if(allowed.isEmpty())throw new IllegalStateException("No supported TLS version");return allowed.toArray(new String[0]);
    }
}
