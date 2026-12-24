package com.glyphix.app.logic.mesh;

import java.io.Closeable;
import java.io.IOException;
import java.util.OptionalLong;
import java.util.function.LongSupplier;

/** Calibrated receiving and preview only. All IO must run outside the UI thread. */
public final class MeshViewerSession implements Closeable {
    private final MeshWireSession wire;
    private final LongSupplier micros;
    private final MeshClock clock=new MeshClock();
    private final MeshPlaybackBuffer queue=new MeshPlaybackBuffer();
    private volatile boolean ready;
    public MeshViewerSession(MeshWireSession wire,LongSupplier micros){if(wire==null||micros==null)throw new IllegalArgumentException("Missing session inputs");this.wire=wire;this.micros=micros;}
    public void calibrate()throws IOException{
        if(ready)throw new IllegalStateException("Already calibrated");
        try{
            for(int i=0;i<6;i++){
                long sent=micros.getAsLong();wire.send(MeshRecord.ping(sent));
                MeshRecord response=wire.receive();long received=micros.getAsLong();
                if(response.type()!=MeshRecord.Type.PONG||response.localSend()!=sent)throw new IOException("Mismatched clock response");
                clock.observe(sent,response.peerReceive(),response.peerSend(),received);
                if(clock.offsetMicros().isPresent()){wire.send(MeshRecord.ready());ready=true;return;}
            }
            throw new IOException("Insufficient valid clock samples");
        }catch(IOException|RuntimeException ex){try{close();}catch(IOException ignored){}throw ex;}
    }
    /** Process one network record. False means STOP or a rejected stale envelope. */
    public boolean receiveNext()throws IOException{
        if(!ready||wire.isClosed())throw new IOException("Viewer not calibrated");
        try{
            MeshRecord record=wire.receive();
            if(record.type()==MeshRecord.Type.STOP){close();return false;}
            if(record.type()!=MeshRecord.Type.FRAME)throw new IOException("Unexpected stream record");
            SpectrumFrame frame=record.frame();OptionalLong presentation=clock.toLocalMicros(frame.presentationMicros());
            return presentation.isPresent()&&queue.offer(frame,presentation.getAsLong(),micros.getAsLong());
        }catch(IOException|RuntimeException ex){try{close();}catch(IOException ignored){}throw ex;}
    }
    public float[] preview(){return ready&&!wire.isClosed()?queue.poll(micros.getAsLong()):new float[SpectrumFrame.BAND_COUNT];}
    public boolean isReady(){return ready&&!wire.isClosed();}
    @Override public void close()throws IOException{ready=false;queue.reset();clock.reset();wire.close();}
}
