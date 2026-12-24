package com.glyphix.app.logic.mesh;

import java.io.Closeable;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/** Explicit local visual-only host. One independent invitation per viewer; closes all connections on stop. */
public final class MeshLocalHost implements Closeable {
    private final SSLServerSocket server;
    private final byte[] pin;
    private final String address;
    private final MeshHub hub = new MeshHub(MeshMonotonicTime::micros);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Glyphix-Mesh-Pair"); t.setDaemon(true); return t;
    });
    private MeshPairingGate gate;
    private String code = "";
    private boolean closed;
    private PairedTlsChannel calibrating;
    private long lastPublish;
    private volatile String status = "Ready";
    public MeshLocalHost(SSLContext identity, byte[] certificatePin, String localAddress) throws IOException {
        if (certificatePin == null || certificatePin.length != 32) throw new IllegalArgumentException("Invalid certificate pin");
        address = localAddress; pin = certificatePin.clone();
        server = MeshTls.listen(identity, localAddress, 0);
    }
    public synchronized String createInvitation() {
        if (closed || gate != null || hub.peerCount() >= MeshHub.MAX_PEERS) throw new IllegalStateException("No pairing slot");
        MeshPairingInvite invite = MeshPairingInvite.create(address, server.getLocalPort(), pin, new SecureRandom());
        MeshPairingGate pending = new MeshPairingGate(invite.secret(), MeshMonotonicTime.millis());
        gate = pending; code = invite.privateCode(); status = "Waiting for viewer";
        worker.execute(() -> pair(pending));
        return code;
    }
    public synchronized String invitation() { return code; }
    public int peerCount() { return hub.peerCount(); }
    public String status() { return status; }
    private void pair(MeshPairingGate pending) {
        long start = MeshMonotonicTime.millis(); int attempts = 0;
        try {
            while (!pending.isClosed() && MeshMonotonicTime.millis() - start < MeshPairingGate.LIFETIME_MS && attempts < 20) {
                try {
                    PairedTlsChannel channel = PairedTlsChannel.accept(server, pending, MeshMonotonicTime::millis);
                    synchronized (this) { if (closed) { channel.close(); return; } calibrating = channel; code = ""; }
                    MeshHostSession session = new MeshHostSession(new MeshWireSession(channel), MeshMonotonicTime::micros);
                    try {
                        session.awaitCalibration();
                        synchronized (this) {
                            if (closed) { session.abort(); return; }
                            hub.addPairedPeer(session);
                            // Retire this one-use gate before exposing the new peer.
                            // The old finally block must not erase a fresh invitation.
                            pending.close();
                            if (gate == pending) { gate = null; code = ""; }
                            calibrating = null; status = "Paired";
                        }
                    } catch (IOException | RuntimeException e) {
                        session.abort(); status = "Calibration failed. Create a new code.";
                    }
                    return;
                } catch (SocketTimeoutException waiting) { /* allow another poll */ }
                catch (IOException rejected) { attempts++; if (pending.isClosed()) break; }
            }
            status = "Pairing ended. Create a new code.";
        } catch (RuntimeException stopped) { status = "Pairing ended."; }
        finally {
            pending.close();
            synchronized (this) { if (gate == pending) { gate = null; code = ""; calibrating = null; } }
        }
    }
    /** Reduce already-available visual magnitude readings to eight normalized groups. */
    public static float[] visualBands(float[] input) {
        float[] bands = new float[8]; if(input == null || input.length == 0) return bands;
        for (int i=0; i<input.length; i++) {
            float v=input[i]; if(!Float.isFinite(v) || v < 0) continue;
            int group=(int)((long)i*8/input.length);
            bands[group]=Math.max(bands[group],Math.min(1f,v));
        }
        return bands;
    }
    public synchronized void publish(float[] input) {
        if (closed || hub.peerCount() == 0) return;
        long now = MeshMonotonicTime.micros();
        if (now-lastPublish < 50_000) return; lastPublish=now;
        hub.broadcast(visualBands(input),100_000);
    }
    @Override public void close() {
        PairedTlsChannel channel;
        synchronized (this) {
            if (closed) return; closed = true; code = "";
            if(gate!=null) gate.close();
            channel = calibrating; calibrating = null; status = "Stopped";
        }
        try { server.close(); } catch(IOException ignored) {}
        if(channel!=null) try {channel.close();} catch(IOException ignored) {}
        hub.close(); worker.shutdownNow();
    }
}
