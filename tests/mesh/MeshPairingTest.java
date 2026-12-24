import com.glyphix.app.logic.mesh.*;
import java.security.SecureRandom;
import java.util.Arrays;
public class MeshPairingTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    static void reject(Runnable fn){try{fn.run();throw new AssertionError("must reject");}catch(IllegalArgumentException ex){checks++;}}
    public static void main(String[] args){
        byte[] pin=new byte[32];Arrays.fill(pin,(byte)2);
        MeshPairingInvite invite=MeshPairingInvite.create("192.168.1.20",12349,pin,new SecureRandom());
        MeshPairingInvite copy=MeshPairingInvite.parse(invite.privateCode());
        check(copy.host().equals("192.168.1.20"));check(copy.port()==12349);check(Arrays.equals(copy.certificatePin(),pin));check(Arrays.equals(copy.secret(),invite.secret()));
        pin[0]=0;check(invite.certificatePin()[0]==2);check(!invite.toString().contains(invite.privateCode()));
        for(String bad:new String[]{"example.com","8.8.8.8","0.0.0.0","192.168.1.255","192.168.1.001","224.0.0.1","172.32.0.1"})check(!MeshPairingInvite.isLocalIpv4(bad));
        check(MeshPairingInvite.isLocalIpv4("127.0.0.1"));check(MeshPairingInvite.isLocalIpv4("10.0.0.4"));check(MeshPairingInvite.isLocalIpv4("172.16.0.2"));
        reject(()->MeshPairingInvite.parse("GXP1|bad|12349|x|x"));reject(()->MeshPairingInvite.parse(invite.privateCode().replace("192.168.1.20","1.1.1.1")));
        MeshPairingGate g=new MeshPairingGate(copy.secret(),1000);check(!g.authorize(new byte[32],1001));check(g.authorize(copy.secret(),1002));check(g.isClosed());check(!g.authorize(copy.secret(),1003));
        g=new MeshPairingGate(copy.secret(),1000);check(!g.authorize(copy.secret(),301000));check(g.isClosed());
        g=new MeshPairingGate(copy.secret(),1000);for(int i=0;i<5;i++)check(!g.authorize(new byte[32],1000+i));check(!g.authorize(copy.secret(),2000));
        g=new MeshPairingGate(copy.secret(),1000);g.close();check(!g.authorize(copy.secret(),1000));
        System.out.println(checks+" pairing checks passed");
    }
}
