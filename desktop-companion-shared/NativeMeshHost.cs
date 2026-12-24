using System;
using System.Buffers.Binary;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Threading;
using System.Threading.Channels;
using System.Threading.Tasks;

namespace Glyphix.LiveMesh;

/// <summary>Explicit, local-only host; one private invitation per peer, a shared deadline and bounded peer writers.</summary>
public sealed class NativeMeshHost : IDisposable
{
    public const int MaxPeers=8;
    private readonly object gate=new();
    private readonly TcpListener listener;
    private readonly X509Certificate2 cert;
    private readonly ECDsa key;
    private readonly CancellationTokenSource lifetime=new();
    private readonly Dictionary<long,Peer> peers=new();
    private readonly string host;
    private bool pairing,disposed;
    private long nextPeer,sequence,lastPublish;
    public NativeMeshHost(string localAddress,int port=0)
    {
        if(!MeshWire.IsLocal(localAddress)||port<0||port>65535)throw new ArgumentException("Choose a private LAN IPv4 or loopback address");host=localAddress;
        key=ECDsa.Create(ECCurve.NamedCurves.nistP256);var request=new CertificateRequest("CN=Glyphix ephemeral mesh",key,HashAlgorithmName.SHA256);
        using var created=request.CreateSelfSigned(DateTimeOffset.UtcNow.AddMinutes(-1),DateTimeOffset.UtcNow.AddDays(1));
        // Schannel needs a user-key container; the default non-persistent PFX import removes it when disposed.
        // macOS uses the platform-managed temporary keychain; EphemeralKeySet is unsupported.
        // Never install this certificate in a trusted root store or keep its PFX on disk.
        string password=Convert.ToHexString(RandomNumberGenerator.GetBytes(24));byte[] pfx=created.Export(X509ContentType.Pkcs12,password);
        try{cert=new X509Certificate2(pfx,password,OperatingSystem.IsWindows()?X509KeyStorageFlags.UserKeySet:OperatingSystem.IsMacOS()?X509KeyStorageFlags.DefaultKeySet:X509KeyStorageFlags.EphemeralKeySet);}
        finally{CryptographicOperations.ZeroMemory(pfx);}
        listener=new TcpListener(IPAddress.Parse(host),port);try{listener.Start(4);}catch{cert.Dispose();key.Dispose();throw;}
    }
    public int PeerCount{get{lock(gate)return peers.Count;}}
    public bool PairingPending{get{lock(gate)return pairing;}}
    public bool IsDisposed{get{lock(gate)return disposed;}}
    public string CreateInvitation()
    {
        lock(gate){if(disposed||pairing||peers.Count>=MaxPeers)throw new InvalidOperationException("No available pairing slot");pairing=true;
            byte[] token=RandomNumberGenerator.GetBytes(32);string pin=Convert.ToHexString(SHA256.HashData(cert.RawData)).ToLowerInvariant();string encoded=Convert.ToBase64String(token).TrimEnd('=').Replace('+','-').Replace('/','_');
            _=Task.Run(()=>PairAsync(token));return $"GXP1|{host}|{((IPEndPoint)listener.LocalEndpoint).Port}|{pin}|{encoded}";}
    }
    private async Task PairAsync(byte[] secret)
    {
        using var window=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);window.CancelAfter(TimeSpan.FromMinutes(5));int failures=0,attempts=0;
        try{while(!window.IsCancellationRequested&&failures<5&&attempts<20)
        {
            TcpClient? client=null;SslStream? stream=null;bool transferred=false,claimed=false;
            try{client=await listener.AcceptTcpClientAsync(window.Token);attempts++;client.NoDelay=true;stream=new SslStream(client.GetStream(),false);
                using var handshake=CancellationTokenSource.CreateLinkedTokenSource(window.Token);handshake.CancelAfter(TimeSpan.FromSeconds(4));
                await stream.AuthenticateAsServerAsync(new SslServerAuthenticationOptions{ServerCertificate=cert,EnabledSslProtocols=SslProtocols.Tls12|SslProtocols.Tls13,ClientCertificateRequired=false},handshake.Token);
                byte[] magic=new byte[4];byte[] candidate=new byte[32];await stream.ReadExactlyAsync(magic,handshake.Token);await stream.ReadExactlyAsync(candidate,handshake.Token);
                bool accepted=BinaryPrimitives.ReadInt32BigEndian(magic)==MeshWire.PairMagic&&CryptographicOperations.FixedTimeEquals(secret,candidate);CryptographicOperations.ZeroMemory(candidate);
                claimed=accepted;await stream.WriteAsync(new byte[]{accepted?(byte)1:(byte)0},handshake.Token);await stream.FlushAsync(handshake.Token);if(!accepted){failures++;continue;}
                int pings=0;bool ready=false;while(pings<=6){var record=await MeshWire.ReadAsync(stream,handshake.Token);if(record.Type==5&&pings>=3){ready=true;break;}if(record.Type!=2||pings==6)throw new IOException("Invalid calibration");long received=MeshWire.Micros();await stream.WriteAsync(MeshWire.Pong(BinaryPrimitives.ReadInt64BigEndian(record.Payload),received,MeshWire.Micros()),handshake.Token);await stream.FlushAsync(handshake.Token);pings++;}
                if(!ready)throw new IOException("Calibration incomplete");
                Peer peer;lock(gate){if(disposed||peers.Count>=MaxPeers)return;long id=++nextPeer;peer=new Peer(id,client,stream);peers.Add(id,peer);transferred=true;}
                _=Task.Run(()=>WritePeerAsync(peer));return;
            }catch(OperationCanceledException){if(window.IsCancellationRequested)return;}catch(IOException){}catch(AuthenticationException){}catch(SocketException){}catch(ObjectDisposedException){return;}
            finally{if(!transferred){stream?.Dispose();client?.Dispose();}}
            if(claimed)return; // A valid secret is consumed even if subsequent calibration fails.
        }}finally{CryptographicOperations.ZeroMemory(secret);lock(gate)pairing=false;}
    }
    /// <summary>Only the existing visual spectrum is sent, never raw samples. Opt-in host only.</summary>
    public void PublishSpectrum(ReadOnlySpan<float> visualMagnitudes)
    {
        lock(gate){if(disposed||peers.Count==0)return;long now=MeshWire.Micros();if(now-lastPublish<50_000)return;lastPublish=now;if(sequence==long.MaxValue)return;
            var packet=MeshWire.Frame(sequence++,now+100_000,MeshWire.VisualBands(visualMagnitudes));foreach(var peer in peers.Values)peer.Queue.Writer.TryWrite(packet);}
    }
    private async Task WritePeerAsync(Peer peer)
    {
        try{await foreach(var packet in peer.Queue.Reader.ReadAllAsync(lifetime.Token)){
                using var timeout=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);timeout.CancelAfter(TimeSpan.FromSeconds(3));
                await peer.Stream.WriteAsync(packet,timeout.Token);await peer.Stream.FlushAsync(timeout.Token);
        }}catch(OperationCanceledException){}catch(IOException){}catch(SocketException){}catch(ObjectDisposedException){}
        finally{lock(gate)peers.Remove(peer.Id);peer.Dispose();}
    }
    public void Dispose(){Peer[] all;lock(gate){if(disposed)return;disposed=true;all=new List<Peer>(peers.Values).ToArray();peers.Clear();}lifetime.Cancel();listener.Stop();foreach(var peer in all)peer.Dispose();cert.Dispose();key.Dispose();}
    private sealed class Peer : IDisposable
    {
        public long Id{get;}public TcpClient Client{get;}public SslStream Stream{get;}
        public Channel<byte[]> Queue{get;}=Channel.CreateBounded<byte[]>(new BoundedChannelOptions(1){FullMode=BoundedChannelFullMode.DropOldest,SingleReader=true});
        public Peer(long id,TcpClient client,SslStream stream){Id=id;Client=client;Stream=stream;}
        private int closed; public void Dispose(){if(Interlocked.Exchange(ref closed,1)!=0)return;Queue.Writer.TryComplete();Client.Dispose();Stream.Dispose();}
    }
}
