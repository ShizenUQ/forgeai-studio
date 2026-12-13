package com.forgeai.studio.agent

import com.forgeai.studio.data.AiProviderType
import com.forgeai.studio.data.DiscoveredModel
import com.forgeai.studio.data.ModelTierBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class ModelFetchResult(
    val models: List<DiscoveredModel>,
    val recommendedPrimaryId: String?,
    val recommendedFastId: String?,
    val recommendedRpm: Int,
    val note: String
)

class ProviderModelsFetcher {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchModels(
        provider: AiProviderType,
        apiKey: String,
        customBaseUrl: String
    ): Result<ModelFetchResult> = withContext(Dispatchers.IO) {
        runCatching {
            when (provider) {
                AiProviderType.GEMINI -> fetchGeminiModels(apiKey)
                AiProviderType.OPENROUTER -> fetchOpenRouterModels(apiKey)
                AiProviderType.OPENAI_COMPATIBLE -> fetchOpenAiModels(apiKey, customBaseUrl)
                AiProviderType.CLAUDE -> fetchClaudeModels(apiKey)
            }
        }
    }

    private fun fetchGeminiModels(apiKey: String): ModelFetchResult {
        val url = "https://generativelanguage.googleapis.com/v1beta/models?key=${apiKey.trim()}"
        val req = Request.Builder().url(url).get().build()
        val body = executeRequest(req)
        val root = json.parseToJsonElement(body).jsonObject
        val rawModels = root["models"]?.jsonArray ?: emptyList()

        val filtered = rawModels.mapNotNull { el ->
            val obj = el.jsonObject
            val fullName = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val id = fullName.removePrefix("models/")
            val lower = id.lowercase()
            val methods = obj["supportedGenerationMethods"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.content }
                .orEmpty()

            if ("generateContent" !in methods) return@mapNotNull null
            if (listOf("embedding", "imagen", "tts", "aqa", "veo", "lyria").any { it in lower }) {
                return@mapNotNull null
            }

            val display = obj["displayName"]?.jsonPrimitive?.content ?: id
            classifyGeminiModel(id, display)
        }

        val sorted = filtered.sortedWith(
            compareBy<DiscoveredModel> { badgeRank(it.badge) }
                .thenByDescending { geminiVersionScore(it.id) }
        )

        val primary = sorted.firstOrNull { it.badge == ModelTierBadge.FREE_PRIMARY } ?: sorted.firstOrNull()
        val fast = sorted.firstOrNull { it.badge == ModelTierBadge.FREE_FAST } ?: primary

        return ModelFetchResult(
            models = sorted,
            recommendedPrimaryId = primary?.id,
            recommendedFastId = fast?.id,
            recommendedRpm = primary?.recommendedRpm ?: 5,
            note = "Fetched ${sorted.size} Gemini models. Auto-selected Free-Tier Primary (${primary?.id ?: "none"}) with 5 RPM pacer."
        )
    }

    private fun classifyGeminiModel(id: String, displayName: String): DiscoveredModel {
        val lower = id.lowercase()
        val isLite = "flash-lite" in lower || "lite" in lower
        val isPaidOnly = listOf("pro", "carbon", "argon", "neon").any { it in lower } ||
            ("preview" in lower && "flash" !in lower)

        return when {
            isPaidOnly -> DiscoveredModel(
                id = id,
                displayName = displayName,
                provider = AiProviderType.GEMINI,
                badge = ModelTierBadge.PAID_REQUIRED,
                tierNote = "May fail on Free Tier keys without billing",
                inputPricePerMillion = 1.25,
                outputPricePerMillion = 5.00,
                recommendedRpm = 10
            )
            isLite -> DiscoveredModel(
                id = id,
                displayName = displayName,
                provider = AiProviderType.GEMINI,
                badge = ModelTierBadge.FREE_FAST,
                tierNote = "~15 RPM Free Tier friendly for fast XML/UI edits",
                inputPricePerMillion = 0.075,
                outputPricePerMillion = 0.30,
                recommendedRpm = 15
            )
            "flash" in lower -> DiscoveredModel(
                id = id,
                displayName = displayName,
                provider = AiProviderType.GEMINI,
                badge = ModelTierBadge.FREE_PRIMARY,
                tierNote = "~5 RPM Free Tier limit — Pacer auto-enabled for coding & bug fixes",
                inputPricePerMillion = 0.15,
                outputPricePerMillion = 0.60,
                recommendedRpm = 5
            )
            else -> DiscoveredModel(
                id = id,
                displayName = displayName,
                provider = AiProviderType.GEMINI,
                badge = ModelTierBadge.STANDARD,
                tierNote = "Available via generateContent",
                recommendedRpm = 5
            )
        }
    }

    private fun geminiVersionScore(id: String): Int {
        val lower = id.lowercase()
        return when {
            lower.contains("3.8-flash") -> 100
            lower.contains("3.5-flash") -> 95
            lower.contains("3.1-flash") -> 90
            lower.contains("3.0-flash") -> 85
            lower.contains("2.5-flash") -> 80
            lower.contains("2.0-flash") -> 70
            else -> 50
        }
    }

    private fun badgeRank(badge: ModelTierBadge): Int = when (badge) {
        ModelTierBadge.FREE_PRIMARY -> 0
        ModelTierBadge.FREE_FAST -> 1
        ModelTierBadge.STANDARD -> 2
        ModelTierBadge.PAID_REQUIRED -> 3
    }

    private fun fetchOpenRouterModels(apiKey: String): ModelFetchResult {
        val reqBuilder = Request.Builder().url("https://openrouter.ai/api/v1/models").get()
        if (apiKey.isNotBlank()) reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        val body = executeRequest(reqBuilder.build())
        val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray ?: emptyList()

        val models = data.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: id
            val pricing = obj["pricing"]?.jsonObject
            val inPrice = (pricing?.get("prompt")?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1_000_000.0
            val outPrice = (pricing?.get("completion")?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1_000_000.0
            val isFree = id.endsWith(":free") || (inPrice == 0.0 && outPrice == 0.0)
            DiscoveredModel(
                id = id,
                displayName = name,
                provider = AiProviderType.OPENROUTER,
                badge = if (isFree) ModelTierBadge.FREE_PRIMARY else ModelTierBadge.STANDARD,
                tierNote = if (isFree) "Free OpenRouter route" else "$${"%.2f".format(inPrice)}/M in",
                inputPricePerMillion = inPrice,
                outputPricePerMillion = outPrice,
                recommendedRpm = if (isFree) 10 else 30
            )
        }.sortedBy { if (it.badge == ModelTierBadge.FREE_PRIMARY) 0 else 1 }

        val primary = models.firstOrNull { it.id.contains("qwen", true) || it.id.contains("deepseek", true) || it.badge == ModelTierBadge.FREE_PRIMARY }
            ?: models.firstOrNull()
        return ModelFetchResult(
            models = models.take(120),
            recommendedPrimaryId = primary?.id,
            recommendedFastId = primary?.id,
            recommendedRpm = 12,
            note = "Loaded ${models.size} OpenRouter models."
        )
    }

    private fun fetchOpenAiModels(apiKey: String, customBaseUrl: String): ModelFetchResult {
        val base = customBaseUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$base/models")
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .get()
            .build()
        val body = executeRequest(req)
        val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray ?: emptyList()
        val models = data.mapNotNull { el ->
            val id = el.jsonObject["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            DiscoveredModel(
                id = id,
                displayName = id,
                provider = AiProviderType.OPENAI_COMPATIBLE,
                badge = ModelTierBadge.STANDARD,
                tierNote = "OpenAI-Compatible endpoint",
                recommendedRpm = 20
            )
        }
        val primary = models.firstOrNull { it.id.contains("gpt-4", true) } ?: models.firstOrNull()
        val fast = models.firstOrNull { it.id.contains("mini", true) } ?: primary
        return ModelFetchResult(
            models = models,
            recommendedPrimaryId = primary?.id,
            recommendedFastId = fast?.id,
            recommendedRpm = 20,
            note = "Loaded ${models.size} models from $base."
        )
    }

    private fun fetchClaudeModels(apiKey: String): ModelFetchResult {
        val fallback = listOf(
            DiscoveredModel(
                id = "claude-sonnet-4-20250514",
                displayName = "Claude Sonnet 4",
                provider = AiProviderType.CLAUDE,
                badge = ModelTierBadge.PAID_REQUIRED,
                tierNote = "Primary coding & tool-use model",
                inputPricePerMillion = 3.0,
                outputPricePerMillion = 15.0,
                recommendedRpm = 20
            ),
            DiscoveredModel(
                id = "claude-3-5-haiku-latest",
                displayName = "Claude 3.5 Haiku",
                provider = AiProviderType.CLAUDE,
                badge = ModelTierBadge.STANDARD,
                tierNote = "Fast UI/XML worker model",
                inputPricePerMillion = 0.8,
                outputPricePerMillion = 4.0,
                recommendedRpm = 30
            )
        )
        return runCatching {
            val req = Request.Builder()
                .url("https://api.anthropic.com/v1/models")
                .header("x-api-key", apiKey.trim())
                .header("anthropic-version", "2023-06-01")
                .get()
                .build()
            val body = executeRequest(req)
            val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray ?: emptyList()
            val fetched = data.mapNotNull { el ->
                val obj = el.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val display = obj["display_name"]?.jsonPrimitive?.content ?: id
                DiscoveredModel(
                    id = id,
                    displayName = display,
                    provider = AiProviderType.CLAUDE,
                    badge = if ("haiku" in id.lowercase()) ModelTierBadge.STANDARD else ModelTierBadge.PAID_REQUIRED,
                    tierNote = "Anthropic API",
                    recommendedRpm = 20
                )
            }
            val list = fetched.ifEmpty { fallback }
            val primary = list.firstOrNull { "sonnet" in it.id.lowercase() } ?: list.first()
            val fast = list.firstOrNull { "haiku" in it.id.lowercase() } ?: primary
            ModelFetchResult(list, primary.id, fast.id, 20, "Fetched ${list.size} Anthropic Claude models.")
        }.getOrElse {
            ModelFetchResult(fallback, fallback.first().id, fallback.last().id, 20, "Using curated Claude fallback list.")
        }
    }

    private fun executeRequest(request: Request): String {
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${body.take(240)}")
            }
            return body
        }
    }
}
