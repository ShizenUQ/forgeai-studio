package com.forgeai.studio.agent

import com.forgeai.studio.data.AiProviderType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

data class LlmToolCall(
    val id: String,
    val name: String,
    val arguments: JsonObject
)

data class LlmResponse(
    val textContent: String,
    val toolCalls: List<LlmToolCall>,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0
)

class HttpRateLimitException(
    val retryAfterSeconds: Int?,
    message: String
) : Exception(message)

interface LlmClient {
    val providerType: AiProviderType

    suspend fun generateTurn(
        apiKey: String,
        modelId: String,
        baseUrl: String,
        staticSystemPrompt: String,
        conversationPayload: String,
        tools: List<ToolSchemaDef>,
        optionalImageWebpBase64: String?
    ): LlmResponse
}

/**
 * JSON repair fallback for providers/models that occasionally emit fenced or slightly malformed tool JSON.
 */
object JsonToolRepair {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseOrRepairObject(raw: String): JsonObject {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return runCatching { json.parseToJsonElement(trimmed).jsonObject }
            .getOrElse {
                val start = trimmed.indexOf('{')
                val end = trimmed.lastIndexOf('}')
                if (start >= 0 && end > start) {
                    val slice = trimmed.substring(start, end + 1)
                    runCatching { json.parseToJsonElement(slice).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                } else {
                    JsonObject(emptyMap())
                }
            }
    }
}
