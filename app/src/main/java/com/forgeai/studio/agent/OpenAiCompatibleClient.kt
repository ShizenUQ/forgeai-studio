package com.forgeai.studio.agent

import com.forgeai.studio.data.AiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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

class OpenAiCompatibleClient(
    override val providerType: AiProviderType
) : LlmClient {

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
        val endpoint = "${baseUrl.trimEnd('/')}/chat/completions"

        val toolDefs = buildJsonArray {
            tools.forEach { t ->
                add(buildJsonObject {
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", t.name)
                        put("description", t.description)
                        put("parameters", buildJsonObject {
                            put("type", "object")
                            put("properties", json.parseToJsonElement(t.propertiesJson))
                            if (t.requiredParams.isNotEmpty()) {
                                put("required", JsonArray(t.requiredParams.map { JsonPrimitive(it) }))
                            }
                        })
                    })
                })
            }
        }

        val userMsg = if (optionalImageWebpBase64.isNullOrBlank()) {
            buildJsonObject {
                put("role", "user")
                put("content", conversationPayload)
            }
        } else {
            buildJsonObject {
                put("role", "user")
                put("content", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", conversationPayload)
                    })
                    add(buildJsonObject {
                        put("type", "image_url")
                        put("image_url", buildJsonObject {
                            put("url", "data:image/webp;base64,$optionalImageWebpBase64")
                        })
                    })
                })
            }
        }

        val payload = buildJsonObject {
            put("model", modelId)
            put("temperature", 0.2)
            put("tools", toolDefs)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    if (providerType == AiProviderType.OPENROUTER) {
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", staticSystemPrompt)
                                put("cache_control", buildJsonObject { put("type", "ephemeral") })
                            })
                        })
                    } else {
                        put("content", staticSystemPrompt)
                    }
                })
                add(userMsg)
            })
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .apply {
                if (providerType == AiProviderType.OPENROUTER) {
                    header("HTTP-Referer", "https://forgeai.studio")
                    header("X-Title", "ForgeAI Studio")
                }
            }
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 429) {
                throw HttpRateLimitException(resp.header("Retry-After")?.toIntOrNull(), "HTTP 429 Rate Limit")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("${providerType.displayName} HTTP ${resp.code}: ${raw.take(260)}")
            }

            val root = json.parseToJsonElement(raw).jsonObject
            val usage = root["usage"]?.jsonObject
            val pTok = usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val cTok = usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0
            val message = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject

            val text = message?.get("content")?.let { el ->
                if (el is JsonPrimitive) el.content else ""
            }.orEmpty()

            val calls = message?.get("tool_calls")?.jsonArray.orEmpty().mapNotNull { tcEl ->
                val obj = tcEl.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString()
                val fn = obj["function"]?.jsonObject ?: return@mapNotNull null
                val name = fn["name"]?.jsonPrimitive?.content.orEmpty()
                val rawArgs = fn["arguments"]?.jsonPrimitive?.content ?: "{}"
                if (name.isBlank()) null else LlmToolCall(id, name, JsonToolRepair.parseOrRepairObject(rawArgs))
            }

            LlmResponse(text.trim(), calls, pTok, cTok, 0)
        }
    }
}
