using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using Glyphix.LedFx;

// A real ephemeral loopback HTTP server, never a LedFx process or device.
static void Check(bool value, string name) { if (!value) throw new Exception(name); }
static async Task Reject(Func<Task> action, string reason)
{
    try { await action(); } catch (Exception ex) when (ex is HttpRequestException or InvalidOperationException or JsonException or ArgumentException) { return; }
    throw new Exception("Expected rejection: " + reason);
}
static async Task Until(Func<bool> condition)
{
    for (int i = 0; i < 80; i++) { if (condition()) return; await Task.Delay(50); }
    throw new Exception("Timed out waiting for expected request");
}
await using var server = new FakeLedFx();
foreach (string id in new[] { "../all", "all?x=1", "abc/def", "http://remote.invalid", "all%2Fabc", "", new string('a',65) })
{
    bool rejected = false; try { using var c = new LedFxAmbientClient(server.Port,id); } catch (ArgumentException) { rejected=true; }
    Check(rejected, "reject unsafe virtual ID: "+id);
}
using (var c = new LedFxAmbientClient(server.Port,"strip-a"))
{
    await c.CheckVersionAsync(default); await c.CheckVirtualAsync(default);
    Check(server.Calls.Count == 2 && server.Calls.All(x=>x.Method=="GET"), "only targeted read-only preflight");
    server.Version = "3.0.0"; await Reject(()=>c.CheckVersionAsync(default), "unverified version"); server.Version="2.2.1";
    await c.CheckVersionAsync(default);
    server.UnsafeVirtual=true; await Reject(()=>c.CheckVirtualAsync(default), "unsafe virtual config"); server.UnsafeVirtual=false;
    server.Redirect=true; await Reject(()=>c.CheckVersionAsync(default), "redirect"); server.Redirect=false;
    Check(!server.Calls.Any(x=>x.Path=="/redirected"), "no follow redirect");
    server.Oversize=true; await Reject(()=>c.CheckVersionAsync(default), "oversized response"); server.Oversize=false;
    await c.SendOverlayAsync(double.NaN, default);
    Check(!server.Calls.Any(x=>x.Method=="POST"), "non-finite sample rejected");
    await c.SendOverlayAsync(10,default);
    using var body = JsonDocument.Parse(server.Calls.Last().Body);
    var j=body.RootElement;
    Check(j.GetProperty("brightness").GetDouble() <= .12, "brightness cap");
    Check(j.GetProperty("color").GetString()=="#446080", "fixed dim color");
    Check(j.GetProperty("ramp").GetInt32() >= 2500 && j.GetProperty("fade").GetInt32() >= 2500, "slow ramps");
    Check(j.GetProperty("hold").GetInt32()==1000, "bounded hold");
    await c.CancelOverlayAsync();
    Check(server.Calls.Last().Method=="PUT" && server.Calls.Last().Path=="/api/virtuals_tools/strip-a", "cancel only selected virtual");
}
server.Clear();
await using (var session = new LedFxAmbientSession(server.Port,"strip-a"))
{
    using var feedCancel=new CancellationTokenSource();
    var feed=Task.Run(async()=>{ while (!feedCancel.IsCancellationRequested) { session.PublishSpectrum(new float[]{.4f,.7f,float.NaN,.2f}); await Task.Delay(30); } });
    await Until(()=>server.Calls.Any(c=>c.Method=="POST"));
    await Task.Delay(350);
    Check(server.Calls.Count(c=>c.Method=="POST")==1, "no overlapping or rapid posts");
    session.RequestStop(); feedCancel.Cancel(); await feed;
    await Until(()=>session.IsFinished); Check(server.Calls.Count(c=>c.Method=="PUT")==1, "cancel on stop");
}
server.Clear();
await using (var session = new LedFxAmbientSession(server.Port,"strip-a"))
{
    await Task.Delay(350); session.RequestStop(); await Until(()=>session.IsFinished);
    Check(server.Calls.All(c=>c.Method=="GET"), "no frame means no actuation");
}
server.Clear(); server.UnsafeVirtual = true;
await using (var session = new LedFxAmbientSession(server.Port,"strip-a"))
{
    session.PublishSpectrum(new float[]{1,1}); await Until(()=>session.IsFinished);
    Check(server.Calls.All(c=>c.Method=="GET"), "unsafe target never actuated");
}
server.UnsafeVirtual=false;
Check(server.Calls.All(c=>c.Path=="/api/info" || c.Path=="/api/virtuals/strip-a" || c.Path=="/api/virtuals_tools/strip-a"), "no scan or all-device endpoint");
Console.WriteLine("LedFx REST loopback integration passed: preflight, local scope, bounded envelope, consent lifecycle, cancellation and fail-closed checks.");

sealed class FakeLedFx : IAsyncDisposable
{
    private readonly HttpListener listener = new();
    private readonly Task loop;
    public int Port {get;}
    public string Version="2.1.4";
    public bool UnsafeVirtual, Oversize, Redirect;
    public ConcurrentQueue<(string Method,string Path,string Body)> Calls {get;}=new();
    public FakeLedFx()
    {
        var probe = new TcpListener(IPAddress.Loopback,0); probe.Start(); Port=((IPEndPoint)probe.LocalEndpoint).Port; probe.Stop();
        listener.Prefixes.Add($"http://127.0.0.1:{Port}/"); listener.Start(); loop=Task.Run(Serve);
    }
    public void Clear() => Calls.Clear();
    private async Task Serve()
    {
        while(listener.IsListening)
        {
            HttpListenerContext ctx;
            try{ctx=await listener.GetContextAsync();}catch(HttpListenerException){break;}catch(ObjectDisposedException){break;}
            var request=ctx.Request; string path=request.Url!.AbsolutePath;
            using var input=new StreamReader(request.InputStream); string body=await input.ReadToEndAsync();
            Calls.Enqueue((request.HttpMethod,path,body));
            string reply;
            if(Redirect){ctx.Response.Redirect($"http://127.0.0.1:{Port}/redirected"); reply="";}
            else if(Oversize) reply="{\"x\":\""+new string('x',66000)+"\"}";
            else if(path=="/api/info") reply=JsonSerializer.Serialize(new {name="LedFx Controller",version=Version});
            else if(path=="/api/virtuals/strip-a") reply="{\"status\":\"success\",\"strip-a\":{\"id\":\"strip-a\",\"active\":true,\"streaming\":false,\"config\":{\"max_brightness\":"+(UnsafeVirtual?"1":"0.2")+"},\"effect\":{\"type\":\"singleColor\",\"config\":{\"color\":\"#000000\",\"brightness\":0.2,\"modulate\":false}}}}";
            else if(path=="/api/virtuals_tools/strip-a") reply="{\"status\":\"success\",\"tool\":\"oneshot\"}";
            else {ctx.Response.StatusCode=404;reply="{}";}
            byte[] data=Encoding.UTF8.GetBytes(reply);ctx.Response.ContentType="application/json";ctx.Response.ContentLength64=data.Length;
            try{await ctx.Response.OutputStream.WriteAsync(data);}catch(IOException){}catch(HttpListenerException){}finally{ctx.Response.Close();}
        }
    }
    public async ValueTask DisposeAsync(){listener.Close();await loop;}
}
