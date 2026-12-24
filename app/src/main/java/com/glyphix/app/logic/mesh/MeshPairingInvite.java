package com.glyphix.app.logic.mesh;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

/** Private, short-lived invitation for a single explicitly paired local peer. Never log/export publicly. */
public final class MeshPairingInvite {
    public static final int SECRET_BYTES=32;
    private static final String PREFIX="GXP1";
    private final String host;
    private final int port;
    private final byte[] certificatePin, secret;

    public MeshPairingInvite(String host,int port,byte[] certificatePin,byte[] secret) {
        if(!isLocalIpv4(host)||port<1||port>65535||certificatePin==null||certificatePin.length!=32||secret==null||secret.length!=SECRET_BYTES)
            throw new IllegalArgumentException("Invalid local pairing invite");
        this.host=host;this.port=port;this.certificatePin=certificatePin.clone();this.secret=secret.clone();
    }
    public static MeshPairingInvite create(String host,int port,byte[] pin,SecureRandom random){
        if(random==null) throw new IllegalArgumentException("Missing secure randomness");
        byte[] secret=new byte[SECRET_BYTES];random.nextBytes(secret);return new MeshPairingInvite(host,port,pin,secret);
    }
    public String host(){return host;}
    public int port(){return port;}
    public byte[] certificatePin(){return certificatePin.clone();}
    public byte[] secret(){return secret.clone();}
    /** Only for a user-initiated private pairing exchange. */
    public String privateCode(){return PREFIX+"|"+host+"|"+port+"|"+hex(certificatePin)+"|"+Base64.getUrlEncoder().withoutPadding().encodeToString(secret);}
    public static MeshPairingInvite parse(String code){
        if(code==null||code.length()>180) throw new IllegalArgumentException("Invalid pairing code");
        String[] parts=code.split("\\|",-1);
        if(parts.length!=5||!PREFIX.equals(parts[0])||!parts[2].matches("[1-9][0-9]{0,4}")||!parts[3].matches("[0-9a-fA-F]{64}")||!parts[4].matches("[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException("Invalid pairing code");
        try{return new MeshPairingInvite(parts[1],Integer.parseInt(parts[2]),unhex(parts[3]),Base64.getUrlDecoder().decode(parts[4]));}
        catch(IllegalArgumentException ex){throw new IllegalArgumentException("Invalid pairing code");}
    }
    @Override public String toString(){return "MeshPairingInvite[private code omitted]";}
    public static boolean isLocalIpv4(String host){
        if(host==null||host.length()>15) return false;
        String[] parts=host.split("\\.",-1);if(parts.length!=4)return false;
        int[] values=new int[4];for(int i=0;i<4;i++){if(!parts[i].matches("0|[1-9][0-9]{0,2}"))return false;values[i]=Integer.parseInt(parts[i]);if(values[i]>255)return false;}
        if("127.0.0.1".equals(host))return true;
        // Initial release: explicit unicast RFC1918 addresses only. No DNS, multicast, public addresses or wildcard.
        if(values[3]==0||values[3]==255)return false;
        return values[0]==10||(values[0]==172&&values[1]>=16&&values[1]<=31)||(values[0]==192&&values[1]==168);
    }
    private static String hex(byte[] input){StringBuilder b=new StringBuilder(input.length*2);for(byte v:input)b.append(String.format(Locale.ROOT,"%02x",Byte.toUnsignedInt(v)));return b.toString();}
    private static byte[] unhex(String input){byte[] out=new byte[input.length()/2];for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(input.substring(i*2,i*2+2),16);return out;}
}
