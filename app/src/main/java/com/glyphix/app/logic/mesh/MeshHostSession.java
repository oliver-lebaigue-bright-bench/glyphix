package com.glyphix.app.logic.mesh;

import java.io.Closeable;
import java.io.IOException;
import java.util.function.LongSupplier;

/** Single-paired-viewer transport; caller performs IO on a worker, never the main UI thread. */
public final class MeshHostSession implements Closeable, MeshHub.Peer {
    private final MeshWireSession wire;
    private final LongSupplier micros;
    private volatile boolean ready;
    private long sequence;
    public MeshHostSession(MeshWireSession wire,LongSupplier micros){if(wire==null||micros==null)throw new IllegalArgumentException("Missing session inputs");this.wire=wire;this.micros=micros;}
    public void awaitCalibration()throws IOException{
        if(ready)throw new IllegalStateException("Already calibrated");
        try{
            int pings=0;
            while(pings<=6){
                MeshRecord record=wire.receive();
                if(record.type()==MeshRecord.Type.READY&&pings>=3){ready=true;return;}
                if(record.type()!=MeshRecord.Type.PING||pings==6)throw new IOException("Invalid calibration exchange");
                long receive=micros.getAsLong(),send=micros.getAsLong();wire.send(MeshRecord.pong(record.localSend(),receive,send));pings++;
            }
            throw new IOException("Calibration did not complete");
        }catch(IOException|RuntimeException ex){try{close();}catch(IOException ignored){}throw ex;}
    }
    public void publish(float[] bands,long leadMicros)throws IOException{
        if(leadMicros<20_000||leadMicros>250_000)throw new IllegalArgumentException("Presentation lead out of bounds");
        publishAt(bands,Math.addExact(micros.getAsLong(),leadMicros));
    }
    @Override public synchronized boolean publishAt(float[] bands,long presentationMicros)throws IOException{
        if(!ready||wire.isClosed())throw new IOException("Mesh viewer not ready");
        long now=micros.getAsLong();if(presentationMicros<now)return false;
        if(presentationMicros-now>250_000)throw new IllegalArgumentException("Presentation lead out of bounds");
        if(sequence==Long.MAX_VALUE)throw new IOException("Mesh sequence exhausted");
        wire.send(MeshRecord.frame(new SpectrumFrame(sequence++,presentationMicros,bands)));return true;
    }
    /** Immediate socket shutdown without waiting for a slow writer. */
    @Override public void abort()throws IOException{ready=false;wire.close();}
    @Override public synchronized void close()throws IOException{
        ready=false;try{if(!wire.isClosed())wire.send(MeshRecord.stop());}finally{wire.close();}
    }
}
