using System.Net;
using System.Net.Sockets;
using System.Threading.Channels;
using GlyphixDesktopCompanion;

static void Check(bool success, string label)
{
    if (!success) throw new Exception(label);
    Console.WriteLine("PASS: " + label);
}
static UdpClient Local() => new(new IPEndPoint(IPAddress.Loopback, 0));
static async Task Send(UdpClient client, int bytes, int port)
    => await client.SendAsync(new byte[bytes], bytes, new IPEndPoint(IPAddress.Loopback, port));

foreach (var value in new[] {"8.8.8.8", "localhost", "http://192.168.3.2", "127.0.0.1",
                             "10.1.2.3:bad", "192.168.1.2:65536", "172.20.1.2:0", "10.1.2.3:+123",
                             "10.01.2.3", "192.168.1.255", "10.0.0.0", "172.32.0.1"})
    Check(!NetworkEngine.TryParseEndpoint(value, out _, out _), "reject invalid/public endpoint");
Check(NetworkEngine.TryParseEndpoint("192.168.1.2:4321", out var host, out var port) && host == "192.168.1.2" && port == 4321, "private endpoint and port");
Check(NetworkEngine.TryParseEndpoint("10.2.3.4", out _, out var defaultPort) && defaultPort == NetworkEngine.UdpPort, "default PCM port");
Check(LocalPcmPolicy.IsPcmLength(2) && LocalPcmPolicy.IsPcmLength(16_384)
      && !LocalPcmPolicy.IsPcmLength(3) && !LocalPcmPolicy.IsPcmLength(16_386), "PCM length bounds");
// Real production NetworkEngine over isolated local loopback. Only zeros are
// sent; never construct a capture device, stream a recording, or activate lights.
using var engine = new NetworkEngine();
using var first = Local();
using var second = Local();
var received = Channel.CreateUnbounded<(int Length, int Port)>();
using var analyzer = new AudioEngine();
var analysis = new TaskCompletionSource<AudioAnalysisFrame>(TaskCreationOptions.RunContinuationsAsynchronously);
analyzer.OnAudioAnalyzed = frame => analysis.TrySetResult(frame);
engine.OnAudioDataReceived = (data, length, peer) =>
{
    if (data.Any(value => value != 0)) throw new Exception("Test data must remain silent");
    analyzer.ProcessIncomingPcm16(data, length);
    received.Writer.TryWrite((length, peer.Port));
};
Check(engine.StartListener("127.0.0.1"), "bind explicit loopback test listener");
await Send(first, 1, NetworkEngine.UdpPort);
await Send(first, 16_386, NetworkEngine.UdpPort);
await Task.Delay(100);
Check(!received.Reader.TryRead(out _), "odd/oversized packets dropped before peer pin");
await Send(second, 16_384, NetworkEngine.UdpPort);
using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(4));
var packet = await received.Reader.ReadAsync(timeout.Token);
Check(packet.Length == 16_384 && packet.Port == ((IPEndPoint)second.Client.LocalEndPoint!).Port, "maximum valid phone-sized datagram accepted");
var frame = await analysis.Task.WaitAsync(timeout.Token);
Check(frame.Spectrum.Length == 64 && frame.Spectrum.All(v => v == 0) && frame.RawLevel == 0 && frame.Energy == 0,
    "incoming silence reaches actual FFT analyzer");
await Send(first, 1024, NetworkEngine.UdpPort);
await Task.Delay(100);
Check(!received.Reader.TryRead(out _), "second sender cannot replace pinned peer");
await Send(second, 1024, NetworkEngine.UdpPort);
packet = await received.Reader.ReadAsync(timeout.Token);
Check(packet.Length == 1024, "pinned sender remains active");
engine.StopListener();
Check(engine.StartListener("127.0.0.1"), "restart listener");
await Send(first, 1024, NetworkEngine.UdpPort);
packet = await received.Reader.ReadAsync(timeout.Token);
Check(packet.Port == ((IPEndPoint)first.Client.LocalEndPoint!).Port, "restart resets peer pin");
engine.StopListener();
using var receiver = Local();
int receiverPort = ((IPEndPoint)receiver.Client.LocalEndPoint!).Port;
Check(!engine.StartSender("8.8.8.8"), "public send target rejected without network");
Check(!engine.StartSender("localhost"), "DNS send target rejected without network");
Check(!engine.StartSender("127.0.0.1"), "test loopback disallowed in normal mode");
Check(engine.StartSender("127.0.0.1", receiverPort, true), "explicit test sender enabled");
engine.SendAudioChunk(new byte[1024]);
var sent = await receiver.ReceiveAsync(timeout.Token);
Check(sent.Buffer.Length == 1024 && sent.Buffer.All(v => v == 0), "outbound real UDP sender delivered only zero PCM");
engine.StopSender();
Console.WriteLine("Windows desktop local transport and DSP checks passed; no WASAPI, UI, OpenRGB, music or hardware activated.");
