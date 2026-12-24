package com.glyphix.app.logic.mesh

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/** Per-session Android identity. The key stays in AndroidKeyStore, and is deleted on close. */
internal class AndroidMeshIdentity : AutoCloseable {
    private val alias = "glyphix_mesh_" + UUID.randomUUID().toString()
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val context: SSLContext
    val pin: ByteArray

    init {
        try {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=Glyphix temporary mesh"))
                    .setCertificateSerialNumber(BigInteger(128, SecureRandom()).abs().add(BigInteger.ONE))
                    .setCertificateNotBefore(Date(System.currentTimeMillis() - 60_000))
                    .setCertificateNotAfter(Date(System.currentTimeMillis() + 86_400_000))
                    .build()
            )
            generator.generateKeyPair()
            val certificate = store.getCertificate(alias) as X509Certificate
            val key = store.getKey(alias, null) as PrivateKey
            val manager = object : X509ExtendedKeyManager() {
                private fun accepts(type: String?) = type == "EC" || type?.startsWith("EC_") == true
                override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = if (accepts(keyType)) alias else null
                override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = if (accepts(keyType)) alias else null
                override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = if (accepts(keyType)) arrayOf(alias) else null
                override fun getCertificateChain(requested: String?) = if (requested == alias) arrayOf(certificate) else null
                override fun getPrivateKey(requested: String?) = if (requested == alias) key else null
                override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) : Array<String>? = null
                override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) : String? = null
            }
            context = SSLContext.getInstance("TLS").apply { init(arrayOf(manager), null, SecureRandom()) }
            pin = MeshTls.certificatePin(certificate)
        } catch (error: Exception) {
            close()
            throw error
        }
    }
    override fun close() { runCatching { store.deleteEntry(alias) } }
}
