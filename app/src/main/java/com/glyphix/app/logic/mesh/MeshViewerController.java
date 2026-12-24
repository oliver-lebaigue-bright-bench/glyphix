package com.glyphix.app.logic.mesh;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** UI-independent viewer controller. Connection, TLS, calibration and receive all run on a worker. */
public final class MeshViewerController implements AutoCloseable {
    public enum State { IDLE, CONNECTING, CALIBRATING, CONNECTED, DISCONNECTED, ERROR }
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Glyphix-Mesh-Viewer");t.setDaemon(true);return t;});
    private volatile State state=State.IDLE;
    private volatile MeshViewerSession active;
    private Future<?> task;
    private long generation;
    private boolean closed;

    public synchronized boolean start(String privateInvite){
        if(closed)return false;
        MeshPairingInvite invite;
        try{invite=MeshPairingInvite.parse(privateInvite);}catch(IllegalArgumentException ex){stopLocked(State.ERROR);return false;}
        stopLocked(State.CONNECTING);long ticket=generation;
        task=worker.submit(()->runViewer(ticket,invite));return true;
    }
    public State state(){return state;}
    public float[] preview(){MeshViewerSession session=active;return state==State.CONNECTED&&session!=null?session.preview():new float[SpectrumFrame.BAND_COUNT];}
    private synchronized boolean setState(long ticket,State next){if(closed||ticket!=generation)return false;state=next;return true;}
    private void runViewer(long ticket,MeshPairingInvite invite){
        MeshViewerSession session=null;
        try{
            session=new MeshViewerSession(new MeshWireSession(PairedTlsChannel.connect(invite)),MeshMonotonicTime::micros);
            synchronized(this){if(closed||ticket!=generation)return;active=session;state=State.CALIBRATING;}
            session.calibrate();if(!setState(ticket,State.CONNECTED))return;
            while(session.isReady()&&!Thread.currentThread().isInterrupted())session.receiveNext();
            setState(ticket,State.DISCONNECTED);
        }catch(Exception ex){if(!Thread.currentThread().isInterrupted())setState(ticket,state==State.CONNECTED?State.DISCONNECTED:State.ERROR);}
        finally{
            if(session!=null)try{session.close();}catch(IOException ignored){}
            synchronized(this){if(ticket==generation&&active==session)active=null;}
        }
    }
    public synchronized void stop(){stopLocked(State.DISCONNECTED);}
    private void stopLocked(State next){
        generation++;state=next;
        MeshViewerSession previous=active;active=null;
        if(task!=null){task.cancel(true);task=null;}
        if(previous!=null)try{previous.close();}catch(IOException ignored){}
    }
    @Override public synchronized void close(){if(closed)return;closed=true;stopLocked(State.DISCONNECTED);worker.shutdownNow();}
}
