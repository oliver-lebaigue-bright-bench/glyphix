package com.glyphix.app.logic.mesh;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** Fan-out to explicitly paired peers, all with the same presentation time. A slow peer cannot block the producer. */
public final class MeshHub implements Closeable {
    public static final int MAX_PEERS=8;
    public interface Peer {
        boolean publishAt(float[] bands,long presentationMicros)throws IOException;
        void abort()throws IOException;
    }
    private static final class Envelope {final float[] bands;final long presentation;Envelope(float[] bands,long presentation){this.bands=bands;this.presentation=presentation;}}
    private final Map<Long,Slot> slots=new LinkedHashMap<>();
    private final LongSupplier micros;
    private long nextId=1;
    private boolean closed;
    public MeshHub(LongSupplier micros){if(micros==null)throw new IllegalArgumentException("Missing monotonic clock");this.micros=micros;}
    public synchronized long addPairedPeer(Peer peer){
        if(peer==null||closed||slots.size()>=MAX_PEERS||nextId==Long.MAX_VALUE)throw new IllegalStateException("No available mesh peer slot");
        for(Slot slot:slots.values())if(slot.peer==peer)throw new IllegalArgumentException("Peer already registered");
        long id=nextId++;Slot slot=new Slot(id,peer);slots.put(id,slot);slot.thread.start();return id;
    }
    public synchronized int peerCount(){return slots.size();}
    /** Called with an app-generated visual envelope, not raw audio. */
    public synchronized void broadcast(float[] bands,long leadMicros){
        if(closed)return;if(leadMicros<20_000||leadMicros>250_000)throw new IllegalArgumentException("Invalid lead");
        float[] checked=new SpectrumFrame(0,0,bands).bands();
        Envelope next=new Envelope(checked,Math.addExact(micros.getAsLong(),leadMicros));
        for(Slot slot:slots.values())slot.offer(next);
    }
    public void remove(long id){Slot slot; synchronized(this){slot=slots.remove(id);}if(slot!=null)slot.stop();}
    @Override public void close(){ArrayList<Slot> all;synchronized(this){if(closed)return;closed=true;all=new ArrayList<>(slots.values());slots.clear();}for(Slot slot:all)slot.stop();}
    private final class Slot {
        final long id;final Peer peer;final Thread thread;final AtomicBoolean running=new AtomicBoolean(true);
        final ArrayBlockingQueue<Envelope> queue=new ArrayBlockingQueue<>(1);
        Slot(long id,Peer peer){this.id=id;this.peer=peer;thread=new Thread(this::run,"Glyphix-Mesh-Peer-"+id);thread.setDaemon(true);}
        void offer(Envelope envelope){if(!running.get())return;queue.poll();queue.offer(envelope);}
        void run(){
            try{while(running.get()){Envelope envelope=queue.take();if(running.get())peer.publishAt(envelope.bands.clone(),envelope.presentation);}}
            catch(InterruptedException ex){Thread.currentThread().interrupt();}catch(IOException|RuntimeException ex){/* remove failed peer; no replay */}
            finally{MeshHub.this.remove(id);}
        }
        void stop(){if(!running.compareAndSet(true,false))return;queue.clear();thread.interrupt();try{peer.abort();}catch(IOException ignored){}}
    }
}
