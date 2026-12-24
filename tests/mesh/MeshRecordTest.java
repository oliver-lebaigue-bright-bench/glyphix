import com.glyphix.app.logic.mesh.*;
import java.io.*;
import java.util.Arrays;
public class MeshRecordTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    static byte[] encode(MeshRecord r)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();r.write(new DataOutputStream(b));return b.toByteArray();}
    static MeshRecord decode(byte[] b)throws IOException{return MeshRecord.read(new DataInputStream(new ByteArrayInputStream(b)));}
    static void reject(byte[] b)throws IOException{try{decode(b);throw new AssertionError("must reject");}catch(IOException ex){checks++;}}
    public static void main(String[] args)throws Exception{
        byte[] frame=encode(MeshRecord.frame(new SpectrumFrame(12,34000,new float[8])));check(frame.length==43);check(decode(frame).frame().sequence()==12);
        check(decode(encode(MeshRecord.ping(100))).localSend()==100);
        MeshRecord pong=decode(encode(MeshRecord.pong(100,300,320)));check(pong.peerReceive()==300&&pong.peerSend()==320);
        check(decode(encode(MeshRecord.stop())).type()==MeshRecord.Type.STOP);
        for(int i=0;i<frame.length;i++)reject(Arrays.copyOf(frame,i));
        byte[] oversize=frame.clone();oversize[1]=(byte)0xff;oversize[2]=(byte)0xff;reject(oversize);
        byte[] unknown=frame.clone();unknown[0]=99;reject(unknown);
        byte[] invalidPing=encode(MeshRecord.ping(0));invalidPing[3]=(byte)0x80;reject(invalidPing);
        reject(new byte[]{4,0,1,1});System.out.println(checks+" bounded mesh-record checks passed");
    }
}
