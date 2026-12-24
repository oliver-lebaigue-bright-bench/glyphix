using System.Buffers.Binary;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using Glyphix.LiveMesh;

static void Check(bool value,string label){if(!value)throw new Exception(label);Console.WriteLine("PASS: "+label);}
static async Task<(TcpClient,SslStream)> Pair(string invite)
{
    var parts=invite.Split('|');var pin=Convert.FromHexString(parts[3]);var token=Convert.FromBase64String(parts[4].Replace('-','+').Replace('_','/')+"=");
    var tcp=new TcpClient();await tcp.ConnectAsync(parts[1],int.Parse(parts[2]));
    var tls=new SslStream(tcp.GetStream(),false,(_,cert,_,_)=>cert!=null&&CryptographicOperations.FixedTimeEquals(pin,SHA256.HashData(cert.GetRawCertData())));
    await tls.AuthenticateAsClientAsync(new SslClientAuthenticationOptions{TargetHost="Glyphix ephemeral mesh",EnabledSslProtocols=SslProtocols.Tls12|SslProtocols.Tls13});
    byte[] auth=new byte[36];BinaryPrimitives.WriteInt32BigEndian(auth,MeshWire.PairMagic);token.CopyTo(auth,4);await tls.WriteAsync(auth);await tls.FlushAsync();byte[] status=new byte[1];await tls.ReadExactlyAsync(status);Check(status[0]==1,"private invitation accepted");
    for(int i=0;i<3;i++){byte[] ping=new byte[11];ping[0]=2;BinaryPrimitives.WriteUInt16BigEndian(ping.AsSpan(1),8);BinaryPrimitives.WriteInt64BigEndian(ping.AsSpan(3),MeshWire.Micros());await tls.WriteAsync(ping);await tls.FlushAsync();var pong=await MeshWire.ReadAsync(tls,CancellationToken.None);Check(pong.Type==3&&pong.Payload.Length==24,"clock response");}
    await tls.WriteAsync(new byte[]{5,0,0});await tls.FlushAsync();return(tcp,tls);
}
Check(MeshWire.IsLocal("127.0.0.1")&&!MeshWire.IsLocal("8.8.8.8")&&!MeshWire.IsLocal("0.0.0.0"),"local-only addresses");
var fixture=MeshWire.Frame(12,34000,new float[]{0,.1f,.2f,.3f,.4f,.5f,.75f,1});
Check(fixture.Length==43,"fixed-size frame");
if(args.Length==1)Check(Convert.ToHexString(fixture.AsSpan(3)).Equals(args[0],StringComparison.OrdinalIgnoreCase),"canonical Java wire fixture");
using var host=new NativeMeshHost("127.0.0.1");
var first=await Pair(host.CreateInvitation());using var firstTcp=first.Item1;using var firstTls=first.Item2;
for(int i=0;i<100&&host.PairingPending;i++)await Task.Delay(20);
var second=await Pair(host.CreateInvitation());using var secondTcp=second.Item1;using var secondTls=second.Item2;
for(int i=0;i<100&&host.PeerCount!=2;i++)await Task.Delay(20);
Check(host.PeerCount==2,"two peers authenticated");await Task.Delay(60);host.PublishSpectrum(new float[]{.2f,.4f,.6f,.8f,.3f,.5f,.7f,.9f});
using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(4));var a=await MeshWire.ReadAsync(firstTls,timeout.Token);var b=await MeshWire.ReadAsync(secondTls,timeout.Token);
Check(a.Type==1&&b.Type==1&&a.Payload.SequenceEqual(b.Payload),"identical timed broadcast to two TLS viewers");
Check(BinaryPrimitives.ReadInt32BigEndian(a.Payload)==MeshWire.FrameMagic,"GXM1 protocol");
Console.WriteLine("Native host checks passed.");
