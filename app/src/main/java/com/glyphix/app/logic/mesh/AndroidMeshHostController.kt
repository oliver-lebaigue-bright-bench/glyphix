package com.glyphix.app.logic.mesh

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors

/** Owns the phone's foreground-only, explicit session. Never starts capture or writes hardware. */
internal class AndroidMeshHostController : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Glyphix-Mesh-Host").apply { isDaemon = true }
    }
    private var generation = 0L
    private var closed = false
    private var identity: AndroidMeshIdentity? = null
    @Volatile private var host: MeshLocalHost? = null
    @Volatile var message = "Not sharing"; private set
    @Volatile var starting = false; private set
    val isHosting get() = host != null
    val peers get() = host?.peerCount() ?: 0
    val invitation get() = host?.invitation().orEmpty()
    val pairingStatus get() = host?.status() ?: message

    @Synchronized fun start(address: String) {
        if (closed || starting || host != null) return
        if (!MeshPairingInvite.isLocalIpv4(address)) { message = "Choose a private LAN IPv4."; return }
        val ticket = ++generation
        starting = true; message = "Preparing temporary identity…"
        worker.execute {
            var created: AndroidMeshIdentity? = null
            var listener: MeshLocalHost? = null
            try {
                created = AndroidMeshIdentity()
                listener = MeshLocalHost(created.context, created.pin, address)
                listener.createInvitation()
                synchronized(this) {
                    if (!closed && generation == ticket) {
                        identity = created; host = listener
                        created = null; listener = null; message = "Ready"
                    }
                }
            } catch (_: Exception) {
                synchronized(this) { if (generation == ticket) message = "Unable to start. Check Wi-Fi, local address and permissions." }
            } finally {
                listener?.close(); created?.close()
                synchronized(this) { if (generation == ticket) starting = false }
            }
        }
    }
    fun invite() {
        runCatching { host?.createInvitation() }.onFailure { message = "Pairing slot unavailable" }
    }
    fun publish(visuals: FloatArray) { host?.publish(visuals) }
    @Synchronized fun stop() {
        generation++; starting = false
        val oldHost = host; val oldIdentity = identity
        host = null; identity = null; message = "Not sharing"
        oldHost?.close()
        if (oldIdentity != null) worker.execute { oldIdentity.close() }
    }
    @Synchronized override fun close() {
        if (closed) return
        stop(); closed = true; worker.shutdown()
    }
    companion object {
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }.filter { MeshPairingInvite.isLocalIpv4(it) }
                .distinct().sortedWith(compareBy<String> { it == "127.0.0.1" }.thenBy { it })
        }.getOrDefault(emptyList())
    }
}
