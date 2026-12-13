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

class GeminiClient : LlmClient {

    override val providerType: AiProviderType = AiProviderType.GEMINI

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
        val cleanModel = modelId.removePrefix("models/")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=${apiKey.trim()}"

        val userParts = buildJsonArray {
            add(buildJsonObject { put("text", conversationPayload) })
            if (!optionalImageWebpBase64.isNullOrBlank()) {
                add(buildJsonObject {
                    put("inlineData", buildJsonObject {
                        put("mimeType", "image/webp")
                        put("data", optionalImageWebpBase64)
                    })
                })
            }
        }

        val functionDecls = buildJsonArray {
            tools.forEach { t ->
                add(buildJsonObject {
                    put("name", t.name)
                    put("description", t.description)
                    put("parameters", buildJsonObject {
                        put("type", "OBJECT")
                        put("properties", json.parseToJsonElement(t.propertiesJson))
                        if (t.requiredParams.isNotEmpty()) {
                            put("required", JsonArray(t.requiredParams.map { JsonPrimitive(it) }))
                        }
                    })
                })
            }
        }

        val payload = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", staticSystemPrompt) })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", userParts)
                })
            })
            put("tools", buildJsonArray {
                add(buildJsonObject { put("functionDeclarations", functionDecls) })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0.2)
            })
        }

        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 429) {
                val retryHeader = resp.header("Retry-After")?.toIntOrNull()
                throw HttpRateLimitException(retryHeader, "Gemini 429 Rate Limit: ${raw.take(180)}")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini HTTP ${resp.code}: ${raw.take(260)}")
            }

            val root = json.parseToJsonElement(raw).jsonObject
            val usage = root["usageMetadata"]?.jsonObject
            val promptTokens = usage?.get("promptTokenCount")?.jsonPrimitive?.intOrNull ?: 0
            val compTokens = usage?.get("candidatesTokenCount")?.jsonPrimitive?.intOrNull ?: 0
            val cachedTokens = usage?.get("cachedContentTokenCount")?.jsonPrimitive?.intOrNull ?: 0

            val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray.orEmpty()

            val textBuf = StringBuilder()
            val calls = mutableListOf<LlmToolCall>()
            parts.forEach { partEl ->
                val obj = partEl.jsonObject
                obj["text"]?.jsonPrimitive?.content?.let { textBuf.append(it) }
                obj["functionCall"]?.jsonObject?.let { fc ->
                    val name = fc["name"]?.jsonPrimitive?.content.orEmpty()
                    val args = fc["args"]?.jsonObject ?: JsonObject(emptyMap())
                    if (name.isNotBlank()) {
                        calls.add(LlmToolCall(UUID.randomUUID().toString(), name, args))
                    }
                }
            }

            LlmResponse(
                textContent = textBuf.toString().trim(),
                toolCalls = calls,
                promptTokens = promptTokens,
                completionTokens = compTokens,
                cachedTokens = cachedTokens
            )
        }
    }
}
