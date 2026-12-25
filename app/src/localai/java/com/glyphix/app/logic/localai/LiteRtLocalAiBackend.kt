package com.glyphix.app.logic.localai

import androidx.annotation.Keep
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout

/** Text generation only: no tools, no networking, no ambient context, one bounded turn. */
@Keep
class LiteRtLocalAiBackend : LocalAiBackend {
    override suspend fun answer(model: File, cache: File, prompt: String): String {
        val engine = Engine(EngineConfig(modelPath = model.absolutePath, backend = Backend.CPU(), maxNumTokens = 1024, cacheDir = cache.absolutePath))
        try {
            engine.initialize()
            val response = StringBuilder()
            val config = ConversationConfig(
                systemInstruction = Contents.of("You are a small offline assistant. Be concise, honest and age-appropriate. You cannot act on the device, see its screen, or access the internet. Avoid instructions that could harm someone. For critical or current facts, say you cannot verify them."),
                tools = emptyList(), automaticToolCalling = false, maxOutputToken = 128,
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.5)
            )
            engine.createConversation(config).use { conversation ->
                try {
                    withTimeout(60_000) {
                        conversation.sendMessageAsync(prompt).collect { message ->
                            val part = message.toString()
                            val remaining = LocalAiPolicy.MAX_OUTPUT - response.length
                            if (remaining > 0) response.append(part.take(remaining))
                        }
                    }
                } finally { runCatching { conversation.cancelProcess() } }
            }
            return response.toString()
        } finally { if (engine.isInitialized()) engine.close() }
    }
}
