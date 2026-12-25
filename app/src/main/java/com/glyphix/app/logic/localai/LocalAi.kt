package com.glyphix.app.logic.localai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import androidx.annotation.Keep
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Optional backend; no dependencies, model files or downloads in default builds. */
@Keep
interface LocalAiBackend {
    suspend fun answer(model: File, cache: File, prompt: String): String
}

object LocalAi {
    private val modelMutex = Mutex()
    private const val CLASS_NAME = "com.glyphix.app.logic.localai.LiteRtLocalAiBackend"
    fun supportedBuild(): Boolean = try { Class.forName(CLASS_NAME, false, LocalAi::class.java.classLoader); true } catch (_: ClassNotFoundException) { false } catch (_: LinkageError) { false }
    private fun directory(context: Context) = File(context.noBackupFilesDir, "glyphix-local-model")
    private fun model(context: Context) = File(directory(context), LocalAiPolicy.MODEL_NAME)
    fun imported(context: Context) = model(context).let { it.isFile && it.length() == LocalAiPolicy.MODEL_BYTES }
    fun compatibleArchitecture() = Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" }
    fun availableRam(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return@runCatching false
        val info = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        !info.lowMemory && LocalAiPolicy.enoughRam(info.availMem)
    }.getOrDefault(false)

    /** Exact allowlisted source file, selected and explicitly imported by the user. */
    suspend fun importModel(context: Context, uri: Uri): Unit = modelMutex.withLock { withContext(Dispatchers.IO) {
        require(supportedBuild() && compatibleArchitecture()) { "This build or device cannot use the experimental local model." }
        val dir = directory(context)
        check(dir.mkdirs() || dir.isDirectory) { "Could not open private model storage." }
        check(!imported(context)) { "A model is already installed. Remove it before importing again." }
        // Clear only partial copies made by a previously interrupted explicit import.
        dir.listFiles()?.filter { it.isFile && it.name.startsWith("import-") && it.name.endsWith(".part") }?.forEach { it.delete() }
        check(LocalAiPolicy.enoughSpace(StatFs(dir.path).availableBytes)) { "Not enough space to store the model and a reserve." }
        val temporary = File.createTempFile("import-", ".part", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: error("Could not read the selected file.")
            var bytes = 0L
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        bytes += count
                        check(bytes <= LocalAiPolicy.MODEL_BYTES) { "The selected model is not the supported file." }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(LocalAiPolicy.validModel(bytes, hash)) { "Model hash or size did not match the published artifact." }
            currentCoroutineContext().ensureActive()
            check(temporary.renameTo(model(context))) { "Could not finish saving the verified model." }
        } finally { temporary.delete() }
    } }

    suspend fun remove(context: Context): Boolean = modelMutex.withLock { withContext(Dispatchers.IO) {
        val file = model(context)
        val removed = !file.exists() || file.delete()
        if (removed) File(context.cacheDir, "glyphix-local-model-cache").deleteRecursively()
        removed
    } }

    suspend fun answer(context: Context, prompt: String): String = modelMutex.withLock { withContext(Dispatchers.Default) {
        check(supportedBuild() && compatibleArchitecture() && imported(context)) { "Local model is unavailable." }
        check(availableRam(context)) { "Not enough free memory right now. Close other apps and try again." }
        require(LocalAiPolicy.validInput(prompt)) { "Enter a short question." }
        val cache = File(context.cacheDir, "glyphix-local-model-cache").apply { mkdirs() }
        val instance = Class.forName(CLASS_NAME).getDeclaredConstructor().newInstance() as LocalAiBackend
        instance.answer(model(context), cache, prompt).take(LocalAiPolicy.MAX_OUTPUT).trim().ifBlank { "The model returned no text." }
    } }
}
