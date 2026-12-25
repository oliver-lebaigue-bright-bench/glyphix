using GlyphixDesktopCompanion;
using System.Net;
using System.Net.Sockets;
using System.Collections.Concurrent;

static void Check(bool valid,string label) { if(!valid) throw new Exception(label);Console.WriteLine("PASS: "+label); }
static UdpClient Local() => new(new IPEndPoint(IPAddress.Loopback,0));
static int Port(UdpClient socket) => ((IPEndPoint)socket.Client.LocalEndPoint!).Port;
static async Task WaitCount(ConcurrentQueue<IPEndPoint> queue,int count) {
    for(int i=0;i<100 && queue.Count<count;i++)await Task.Delay(20);
    Check(queue.Count==count,"received expected count "+count);
}
foreach(string address in new[]{"127.0.0.1","10.1.2.3","172.16.0.1","172.31.0.1","192.168.1.2"})
    Check(NetworkEngine.IsPrivatePeer(address),"private address "+address);
foreach(string address in new[]{"0.0.0.0","8.8.8.8","172.15.0.1","172.32.0.1","224.0.0.1","192.168.1.0","192.168.1.255","localhost","127.1","::1","192.168.001.001","https://192.168.1.1"})
    Check(!NetworkEngine.IsPrivatePeer(address),"reject noncanonical/public address");
Check(NetworkEngine.TryParseEndpoint("192.168.1.9:65535",out var host,out var port)&&host=="192.168.1.9"&&port==65535,"valid endpoint");
foreach(string endpoint in new[]{"localhost:12347","8.8.8.8:12347","127.0.0.1:0","127.0.0.1:65536","127.0.0.1:","127.0.0.1:12347:90","127.0.0.1/path"})
    Check(!NetworkEngine.TryParseEndpoint(endpoint,out _,out _),"reject invalid endpoint");
Check(NetworkEngine.IsValidPcmLength(2)&&NetworkEngine.IsValidPcmLength(16384),"bounded even length");
Check(!NetworkEngine.IsValidPcmLength(0)&&!NetworkEngine.IsValidPcmLength(3)&&!NetworkEngine.IsValidPcmLength(16386),"reject malformed length");
using var engine=new NetworkEngine();
using var owner=Local();using var intruder=Local();
var received=new ConcurrentQueue<IPEndPoint>();
engine.OnAudioDataReceived=(data,length,peer)=>received.Enqueue(peer);
int listenerPort;
using(var reserve=Local())listenerPort=Port(reserve);
var target=new IPEndPoint(IPAddress.Loopback,listenerPort);
Check(!engine.StartListener("0.0.0.0",listenerPort),"reject wildcard listener");
Check(engine.StartListener("127.0.0.1",listenerPort),"explicit loopback listener");
await intruder.SendAsync(new byte[3],3,target);
await intruder.SendAsync(new byte[16386],16386,target);
await Task.Delay(125);Check(received.IsEmpty,"malformed data never pins peer");
await owner.SendAsync(new byte[8],8,target);
await WaitCount(received,1);
Check(received.TryPeek(out var first)&&first.Port==Port(owner),"first valid endpoint pinned");
await intruder.SendAsync(new byte[8],8,target);
await owner.SendAsync(new byte[8],8,target);
await WaitCount(received,2);
Check(received.All(x=>x.Port==Port(owner)),"second endpoint rejected");
engine.StopListener();
await owner.SendAsync(new byte[8],8,target);await Task.Delay(100);
Check(received.Count==2,"no callback after stop");
Check(engine.StartListener("127.0.0.1",listenerPort),"new explicit listener session");
await intruder.SendAsync(new byte[8],8,target);await WaitCount(received,3);
Check(received.Last().Port==Port(intruder),"session-local pin resets");
engine.StopListener();
using var receiver=Local();
Check(!engine.StartSender("example.com",Port(receiver)),"no DNS sender");
Check(!engine.StartSender("8.8.8.8",65535),"no public sender");
Check(!engine.StartSender("127.0.0.1",0),"invalid port");
Check(engine.StartSender("127.0.0.1",Port(receiver)),"explicit loopback sender");
engine.SendAudioChunk(new byte[3]);engine.SendAudioChunk(new byte[16386]);
engine.SendAudioChunk(new byte[8]);
using(var timeout=new CancellationTokenSource(2000)){
 var packet=await receiver.ReceiveAsync(timeout.Token);
 Check(packet.Buffer.Length==8&&packet.Buffer.All(b=>b==0),"only valid zero-only test payload sent");
}
engine.StopSender();
engine.SendAudioChunk(new byte[8]);
using(var timeout=new CancellationTokenSource(150)){
 try{await receiver.ReceiveAsync(timeout.Token);throw new Exception("sender emitted after stop");}
 catch(OperationCanceledException){Check(true,"sender stopped");}
}
Check(AudioEngine.IsOutputMonitor("@DEFAULT_MONITOR@")&&AudioEngine.IsOutputMonitor("alsa_output.test.monitor"),"output monitor only");
Check(!AudioEngine.IsOutputMonitor("@DEFAULT_SOURCE@")&&!AudioEngine.IsOutputMonitor("alsa_input.test")&&!AudioEngine.IsOutputMonitor(""),"reject microphone/default input");
Console.WriteLine("Linux legacy private UDP and monitor-selection checks passed; no audio captured.");
