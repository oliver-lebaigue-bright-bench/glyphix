package com.glyphix.app.logic.mesh;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** Fixed-size records used only after authenticated pairing, no arbitrary user data. */
public final class MeshRecord {
    public enum Type { FRAME, PING, PONG, STOP, READY }
    private final Type type;
    private final SpectrumFrame frame;
    private final long localSend,peerReceive,peerSend;
    private MeshRecord(Type type,SpectrumFrame frame,long localSend,long peerReceive,long peerSend){this.type=type;this.frame=frame;this.localSend=localSend;this.peerReceive=peerReceive;this.peerSend=peerSend;}
    public static MeshRecord frame(SpectrumFrame frame){if(frame==null)throw new IllegalArgumentException("Missing frame");return new MeshRecord(Type.FRAME,frame,0,0,0);}
    public static MeshRecord ping(long localSend){if(localSend<0)throw new IllegalArgumentException("Invalid timestamp");return new MeshRecord(Type.PING,null,localSend,0,0);}
    public static MeshRecord pong(long localSend,long peerReceive,long peerSend){if(localSend<0||peerReceive<0||peerSend<peerReceive)throw new IllegalArgumentException("Invalid timing");return new MeshRecord(Type.PONG,null,localSend,peerReceive,peerSend);}
    public static MeshRecord ready(){return new MeshRecord(Type.READY,null,0,0,0);}
    public static MeshRecord stop(){return new MeshRecord(Type.STOP,null,0,0,0);}
    public Type type(){return type;}
    public SpectrumFrame frame(){return frame;}
    public long localSend(){return localSend;}
    public long peerReceive(){return peerReceive;}
    public long peerSend(){return peerSend;}
    public void write(DataOutputStream out)throws IOException{
        switch(type){
            case FRAME:out.writeByte(1);out.writeShort(SpectrumFrame.ENCODED_BYTES);out.write(frame.encode());break;
            case PING:out.writeByte(2);out.writeShort(8);out.writeLong(localSend);break;
            case PONG:out.writeByte(3);out.writeShort(24);out.writeLong(localSend);out.writeLong(peerReceive);out.writeLong(peerSend);break;
            case STOP:out.writeByte(4);out.writeShort(0);break;
            case READY:out.writeByte(5);out.writeShort(0);break;
            default:throw new IOException("Unknown record type");
        }
        out.flush();
    }
    public static MeshRecord read(DataInputStream in)throws IOException{
        int type=in.readUnsignedByte(),length=in.readUnsignedShort();
        try{
            switch(type){
                case 1:if(length!=SpectrumFrame.ENCODED_BYTES)break;byte[] data=new byte[SpectrumFrame.ENCODED_BYTES];in.readFully(data);return frame(SpectrumFrame.decode(data));
                case 2:if(length!=8)break;return ping(in.readLong());
                case 3:if(length!=24)break;return pong(in.readLong(),in.readLong(),in.readLong());
                case 4:if(length!=0)break;return stop();
                case 5:if(length!=0)break;return ready();
                default:break;
            }
        }catch(IllegalArgumentException ex){throw new IOException("Malformed mesh record",ex);}
        throw new IOException("Unsupported mesh record type or length");
    }
}
