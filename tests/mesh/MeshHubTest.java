import com.glyphix.app.logic.mesh.*;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
public class MeshHubTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
    static class Peer implements MeshHub.Peer {
        final BlockingQueue<Long> times=new LinkedBlockingQueue<>();final BlockingQueue<Float> values=new LinkedBlockingQueue<>();
        final CountDownLatch blocked;final AtomicBoolean closed=new AtomicBoolean();
        Peer(CountDownLatch blocked){this.blocked=blocked;}
        public boolean publishAt(float[] bands,long presentation)throws IOException{times.add(presentation);values.add(bands[0]);if(blocked!=null)try{blocked.await();}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("closed");}return true;}
        public void abort(){closed.set(true);if(blocked!=null)blocked.countDown();}
    }
    public static void main(String[] args)throws Exception{
        try(MeshHub hub=new MeshHub(()->100_000)){
            Peer slow=new Peer(new CountDownLatch(1)),fast=new Peer(null);long a=hub.addPairedPeer(slow),b=hub.addPairedPeer(fast);check(hub.peerCount()==2);
            float[] values=new float[8];values[0]=.25f;hub.broadcast(values,50_000);values[0]=1;
            check(slow.times.poll(2,TimeUnit.SECONDS)==150000L);check(fast.times.poll(2,TimeUnit.SECONDS)==150000L);
            check(slow.values.poll(2,TimeUnit.SECONDS)==.25f);check(fast.values.poll(2,TimeUnit.SECONDS)==.25f);
            values[0]=.75f;hub.broadcast(values,50_000);check(fast.values.poll(2,TimeUnit.SECONDS)==.75f);
            // Slow peer's buffer keeps only the newest envelope while its writer is blocked.
            values[0]=.5f;hub.broadcast(values,50_000);check(fast.values.poll(2,TimeUnit.SECONDS)==.5f);
            slow.blocked.countDown();check(slow.values.poll(2,TimeUnit.SECONDS)==.5f);
            hub.remove(a);check(slow.closed.get());check(hub.peerCount()==1);hub.remove(b);check(fast.closed.get());check(hub.peerCount()==0);
        }
        System.out.println(checks+" multi-peer hub checks passed");
    }
}
