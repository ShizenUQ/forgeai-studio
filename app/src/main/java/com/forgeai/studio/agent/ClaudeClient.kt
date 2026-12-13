package com.forgeai.studio.agent

import com.forgeai.studio.data.AiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

class ClaudeClient : LlmClient {

    override val providerType: AiProviderType = AiProviderType.CLAUDE

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun generateTurn(
        apiKey: String,
        modelId: String,
        baseUrl: String,
        staticSystemPrompt: String,
        conversationPayload: String,
        tools: List<ToolSchemaDef>,
        optionalImageWebpBase64: String?
    ): LlmResponse = withContext(Dispatchers.IO) {
        val toolDecls = buildJsonArray {
            tools.forEachIndexed { idx, t ->
                add(buildJsonObject {
                    put("name", t.name)
                    put("description", t.description)
                    put("input_schema", buildJsonObject {
                        put("type", "object")
                        put("properties", json.parseToJsonElement(t.propertiesJson))
                        if (t.requiredParams.isNotEmpty()) {
                            put("required", JsonArray(t.requiredParams.map { JsonPrimitive(it) }))
                        }
                    })
                    if (idx == tools.lastIndex) {
                        put("cache_control", buildJsonObject { put("type", "ephemeral") })
                    }
                })
            }
        }

        val userContent = buildJsonArray {
            add(buildJsonObject {
                put("type", "text")
                put("text", conversationPayload)
            })
            if (!optionalImageWebpBase64.isNullOrBlank()) {
                add(buildJsonObject {
                    put("type", "image")
                    put("source", buildJsonObject {
                        put("type", "base64")
                        put("media_type", "image/webp")
                        put("data", optionalImageWebpBase64)
                    })
                })
            }
        }

        val payload = buildJsonObject {
            put("model", modelId)
            put("max_tokens", 4096)
            put("system", buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", staticSystemPrompt)
                    put("cache_control", buildJsonObject { put("type", "ephemeral") })
                })
            })
            put("tools", toolDecls)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userContent)
                })
            })
        }

        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey.trim())
            .header("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 429) {
                val retry = resp.header("Retry-After")?.toIntOrNull()
                throw HttpRateLimitException(retry, "Claude 429 Rate Limit")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Claude HTTP ${resp.code}: ${raw.take(260)}")
            }
            val root = json.parseToJsonElement(raw).jsonObject
            val usage = root["usage"]?.jsonObject
            val inTokens = usage?.get("input_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val outTokens = usage?.get("output_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val cached = usage?.get("cache_read_input_tokens")?.jsonPrimitive?.intOrNull ?: 0

            val contentArr = root["content"]?.jsonArray.orEmpty()
            val textBuf = StringBuilder()
            val calls = mutableListOf<LlmToolCall>()
            contentArr.forEach { el ->
                val obj = el.jsonObject
                when (obj["type"]?.jsonPrimitive?.content) {
                    "text" -> obj["text"]?.jsonPrimitive?.content?.let { textBuf.append(it) }
                    "tool_use" -> {
                        val id = obj["id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString()
                        val name = obj["name"]?.jsonPrimitive?.content.orEmpty()
                        val input = obj["input"]?.jsonObject ?: JsonObject(emptyMap())
                        if (name.isNotBlank()) calls.add(LlmToolCall(id, name, input))
                    }
                }
            }
            LlmResponse(textBuf.toString().trim(), calls, inTokens, outTokens, cached)
        }
    }
}
