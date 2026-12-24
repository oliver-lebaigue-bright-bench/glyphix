package com.glyphix.app.logic.mesh;

import java.security.MessageDigest;
import java.util.Arrays;

/** One-use local invitation secret; monotonic expiry, capped failures, explicit revoke. */
public final class MeshPairingGate {
    public static final long LIFETIME_MS=300_000;
    private static final int MAX_FAILURES=5;
    private final byte[] secret;
    private final long createdMs;
    private boolean closed;
    private int failures;
    public MeshPairingGate(byte[] secret,long createdMs){
        if(secret==null||secret.length!=MeshPairingInvite.SECRET_BYTES||createdMs<0)throw new IllegalArgumentException("Invalid gate");
        this.secret=secret.clone();this.createdMs=createdMs;
    }
    public synchronized boolean authorize(byte[] candidate,long nowMs){
        if(closed)return false;
        if(nowMs<createdMs||nowMs-createdMs>=LIFETIME_MS){close();return false;}
        if(candidate!=null&&candidate.length==secret.length&&MessageDigest.isEqual(secret,candidate)){close();return true;}
        if(++failures>=MAX_FAILURES)close();
        return false;
    }
    public synchronized void close(){Arrays.fill(secret,(byte)0);closed=true;}
    public synchronized boolean isClosed(){return closed;}
}
