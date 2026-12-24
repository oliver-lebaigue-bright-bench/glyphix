using System;
using System.Buffers.Binary;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Threading;
using System.Threading.Tasks;

namespace Glyphix.LiveMesh;
public static class MeshWire
{
    public const int PairMagic=0x47585031, FrameMagic=0x47584d31, FrameBytes=40;
    private static readonly long Epoch=Stopwatch.GetTimestamp();
    public static long Micros()=> (long)Stopwatch.GetElapsedTime(Epoch).TotalMicroseconds;
    public static bool IsLocal(string text)
    {
        if(!IPAddress.TryParse(text,out var ip)||ip.AddressFamily!=System.Net.Sockets.AddressFamily.InterNetwork||ip.ToString()!=text)return false;
        if(text=="127.0.0.1")return true; var b=ip.GetAddressBytes();
        return b[3]!=0&&b[3]!=255&&(b[0]==10||(b[0]==172&&b[1]>=16&&b[1]<=31)||(b[0]==192&&b[1]==168));
    }
    public static byte[] Frame(long sequence,long presentation,float[] bands)
    {
        if(sequence<0||presentation<0||bands.Length!=8)throw new ArgumentException("Invalid visual envelope");
        var b=new byte[43];b[0]=1;BinaryPrimitives.WriteUInt16BigEndian(b.AsSpan(1),40);
        BinaryPrimitives.WriteInt32BigEndian(b.AsSpan(3),FrameMagic);b[7]=1;b[8]=8;
        BinaryPrimitives.WriteInt64BigEndian(b.AsSpan(11),sequence);BinaryPrimitives.WriteInt64BigEndian(b.AsSpan(19),presentation);
        for(int i=0;i<8;i++){if(!float.IsFinite(bands[i])||bands[i]<0||bands[i]>1)throw new ArgumentException("Invalid band");BinaryPrimitives.WriteUInt16BigEndian(b.AsSpan(27+2*i),(ushort)MathF.Round(bands[i]*65535,MidpointRounding.AwayFromZero));}
        return b;
    }
    public static float[] VisualBands(ReadOnlySpan<float> magnitudes)
    {
        if(magnitudes.Length==0)return new float[8];var levels=new float[8];
        for(int i=0;i<magnitudes.Length;i++){float value=magnitudes[i];if(float.IsFinite(value)&&value>0){int index=(int)Math.Min(7,(long)i*8/magnitudes.Length);levels[index]=Math.Max(levels[index],Math.Clamp(value,0f,1f));}}
        return levels;
    }
    public static async Task<(byte Type,byte[] Payload)> ReadAsync(Stream stream,CancellationToken cancel)
    {
        byte[] header=new byte[3];await stream.ReadExactlyAsync(header,cancel);int length=BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(1));
        int expected=header[0] switch{1=>40,2=>8,3=>24,4=>0,5=>0,_=>-1};
        if(length!=expected)throw new IOException("Invalid mesh record");byte[] payload=new byte[length];await stream.ReadExactlyAsync(payload,cancel);return(header[0],payload);
    }
    public static byte[] Pong(long sent,long received,long replied)
    {
        if(sent<0||received<0||replied<received)throw new IOException("Invalid clock sample");var b=new byte[27];b[0]=3;BinaryPrimitives.WriteUInt16BigEndian(b.AsSpan(1),24);
        BinaryPrimitives.WriteInt64BigEndian(b.AsSpan(3),sent);BinaryPrimitives.WriteInt64BigEndian(b.AsSpan(11),received);BinaryPrimitives.WriteInt64BigEndian(b.AsSpan(19),replied);return b;
    }
}
