using GlyphixDesktopCompanion;
using System.Net;
using System.Net.Sockets;
using System.Threading;

static void Check(bool value, string label)
{
    if (!value) throw new Exception(label);
    Console.WriteLine("PASS: " + label);
}
static int FreePort()
{
    using var s = new UdpClient(new IPEndPoint(IPAddress.Loopback, 0));
    return ((IPEndPoint)s.Client.LocalEndPoint!).Port;
}
static async Task WaitFor(Func<bool> condition)
{
    for (int i = 0; i < 80 && !condition(); i++) await Task.Delay(20);
}

foreach (var ip in new[] {"127.0.0.1","10.2.3.4","172.16.0.1","172.31.255.254","192.168.10.2"})
    Check(LocalPcmPolicy.TryParsePrivateAddress(ip,out _),"private IPv4 " + ip);
foreach (var ip in new[] {"8.8.8.8","169.254.1.1","172.32.0.1","10.1.1.0","10.1.1.255","224.1.1.1",
    "localhost","::1","127.0.0.2","192.168.1","192.168.001.001","https://192.168.1.1","192.168.1.1/path"})
    Check(!LocalPcmPolicy.TryParsePrivateAddress(ip,out _),"reject noncanonical/public " + ip);
Check(NetworkEngine.TryParseEndpoint("192.168.1.1:12347",out var host,out var port) && host=="192.168.1.1" && port==12347,"exact host and port");
foreach(var endpoint in new[]{"192.168.1.1:0","192.168.1.1:65536","192.168.1.1:bad","192.168.1.1:","example.invalid:12347"})
    Check(!NetworkEngine.TryParseEndpoint(endpoint,out _,out _),"reject invalid endpoint " + endpoint);
Check(LocalPcmPolicy.ValidPcmLength(2) && LocalPcmPolicy.ValidPcmLength(16384),"bounded even PCM");
Check(!LocalPcmPolicy.ValidPcmLength(0) && !LocalPcmPolicy.ValidPcmLength(3) && !LocalPcmPolicy.ValidPcmLength(16386),"reject empty/odd/oversized PCM");
Check(LocalPcmPolicy.IsPhoneRequest("GLYPHIX_PHONE_DISCOVERY_REQUEST") && !LocalPcmPolicy.IsPhoneRequest("GLYPHIX_DISCOVERY_REQUEST"),"exact phone discovery request");
Check(LocalPcmPolicy.IsPhoneResponse("GLYPHIX_DISCOVERY_RESPONSE") && !LocalPcmPolicy.IsPhoneResponse("prefix GLYPHIX_DISCOVERY_RESPONSE"),"exact phone discovery response");

using var engine = new NetworkEngine();
using var first = new UdpClient(new IPEndPoint(IPAddress.Loopback,0));
using var second = new UdpClient(new IPEndPoint(IPAddress.Loopback,0));
int received = 0;
engine.OnAudioDataReceived = (data, length, endpoint) =>
{
    if (data.Any(value => value != 0)) throw new Exception("Test must contain only synthetic zero bytes");
    Interlocked.Increment(ref received);
};
int targetPort = FreePort();
Check(engine.StartListener("127.0.0.1",targetPort),"explicit loopback listener");
var target = new IPEndPoint(IPAddress.Loopback,targetPort);
await first.SendAsync(new byte[3], 3, target);
try { await first.SendAsync(new byte[16386],16386,target); }
catch (SocketException ex) when (ex.SocketErrorCode == SocketError.MessageSize) { Console.WriteLine("OS rejected oversized fixture before receive"); }
await Task.Delay(100);
Check(Volatile.Read(ref received)==0,"malformed packets rejected before pinning");
await first.SendAsync(new byte[16],16,target);
await WaitFor(()=>Volatile.Read(ref received)==1);
Check(Volatile.Read(ref received)==1,"first synthetic zero sender accepted");
await second.SendAsync(new byte[16],16,target);
await Task.Delay(100);
Check(Volatile.Read(ref received)==1,"other source port rejected for session");
await first.SendAsync(new byte[4096],4096,target);
await WaitFor(()=>Volatile.Read(ref received)==2);
Check(Volatile.Read(ref received)==2,"pinned sender retained for 4096-byte loopback packet");
engine.StopListener();
Check(engine.StartListener("127.0.0.1",targetPort),"restart listener");
await second.SendAsync(new byte[32],32,target);
await WaitFor(()=>Volatile.Read(ref received)==3);
Check(Volatile.Read(ref received)==3,"pin reset on restart");
engine.StopListener();
await second.SendAsync(new byte[16],16,target);
await Task.Delay(100);
Check(Volatile.Read(ref received)==3,"stopped listener drops traffic");
Check(!engine.StartSender("8.8.8.8",12347) && !engine.StartSender("example.invalid",12347),"reject public or DNS send target before opening");
using var sink = new UdpClient(new IPEndPoint(IPAddress.Loopback,0));
int sinkPort = ((IPEndPoint)sink.Client.LocalEndPoint!).Port;
Check(!engine.StartSender("127.0.0.1",sinkPort),"production sender rejects loopback");
Check(engine.StartSender("127.0.0.1",sinkPort,allowLoopbackForTest:true),"explicit loopback test sender");
engine.SendAudioChunk(new byte[3]);
engine.SendAudioChunk(new byte[16386]);
engine.SendAudioChunk(new byte[1024]);
using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(4));
var packet = await sink.ReceiveAsync(timeout.Token);
Check(packet.Buffer.Length==1024 && packet.Buffer.All(v=>v==0),"only valid synthetic zero PCM transmitted");
engine.StopSender();
Console.WriteLine("Mac legacy LAN synthetic checks complete");
