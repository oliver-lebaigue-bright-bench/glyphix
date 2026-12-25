import com.glyphix.app.logic.network.LocalPcAddress;
public final class LocalPcAddressTest {
    public static void main(String[] args) {
        int count=0;
        for (String ip:new String[]{"192.168.1.12","10.0.0.7","172.16.0.1","172.31.255.254"," 192.168.1.4 "}) {
            if (!LocalPcAddress.valid(ip)) throw new AssertionError(ip);
            count++;
        }
        for (String ip:new String[]{null,"","8.8.8.8","172.32.0.1","172.15.0.1","127.0.0.1","localhost","192.168.1.0","192.168.1.255","192.168.1","192.168.1.1:1234","https://192.168.1.1","192.168.001.1","192.168.1.256","fe80::1","224.0.0.1","192.168.1.1.evil.example"}) {
            if (LocalPcAddress.valid(ip)) throw new AssertionError(ip);
            count++;
        }
        System.out.println(count+" local-only PCM destination checks passed");
    }
}
