package com.glyphix.app.logic.assistant

/** Optional on-device text inference only. Implementations must not use a network, capture
 * input, run in the background, or execute generated text. No provider is installed by default.
 * ready() must be a cheap capability check; generate() must cooperate with cancellation.
 */
interface LocalAssistantProvider {
    val displayName: String
    fun ready(): Boolean
    suspend fun generate(prompt: String): String
}

object LocalAssistantInference {
    @Volatile private var provider: LocalAssistantProvider? = null

    /** Internal installation point for an explicitly enabled, validated local model adapter. */
    internal fun install(candidate: LocalAssistantProvider?) { provider = candidate }

    fun available(): LocalAssistantProvider? = provider?.takeIf {
        runCatching { it.ready() }.getOrDefault(false)
    }
}
