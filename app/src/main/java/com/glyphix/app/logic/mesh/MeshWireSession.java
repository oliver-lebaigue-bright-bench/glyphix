package com.glyphix.app.logic.mesh;

import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Typed record channel. A read or write failure terminates the authenticated session. */
public final class MeshWireSession implements Closeable {
    private final PairedTlsChannel channel;
    private final AtomicBoolean closed=new AtomicBoolean();
    private final Object writeLock=new Object(),readLock=new Object();
    public MeshWireSession(PairedTlsChannel channel){if(channel==null)throw new IllegalArgumentException("Missing paired channel");this.channel=channel;}
    public void send(MeshRecord record)throws IOException{
        if(record==null)throw new IllegalArgumentException("Missing record");
        synchronized(writeLock){if(closed.get())throw new IOException("Mesh session closed");try{record.write(channel.output);}catch(IOException ex){closeQuietly();throw ex;}}
    }
    public MeshRecord receive()throws IOException{
        synchronized(readLock){if(closed.get())throw new IOException("Mesh session closed");try{return MeshRecord.read(channel.input);}catch(IOException ex){closeQuietly();throw ex;}}
    }
    public boolean isClosed(){return closed.get();}
    private void closeQuietly(){try{close();}catch(IOException ignored){}}
    @Override public void close()throws IOException{if(closed.compareAndSet(false,true))channel.close();}
}
