package com.forgeai.studio.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SecureKeyStore(context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val prefs: SharedPreferences = createEncryptedPrefsWithFallback(context)

    private fun createEncryptedPrefsWithFallback(context: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "forge_secure_keys",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            context.getSharedPreferences("forge_secure_keys_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveApiKey(provider: AiProviderType, key: String) {
        prefs.edit().putString("key_${provider.name}", key.trim()).apply()
    }

    fun getApiKey(provider: AiProviderType): String {
        return prefs.getString("key_${provider.name}", "")?.trim().orEmpty()
    }

    fun saveConfig(config: ProviderConfig) {
        prefs.edit().putString("provider_config", json.encodeToString(config)).apply()
    }

    fun getConfig(): ProviderConfig {
        val raw = prefs.getString("provider_config", null) ?: return ProviderConfig()
        return runCatching { json.decodeFromString<ProviderConfig>(raw) }.getOrDefault(ProviderConfig())
    }

    fun saveDiscoveredModels(provider: AiProviderType, models: List<DiscoveredModel>) {
        prefs.edit().putString("models_${provider.name}", json.encodeToString(models)).apply()
    }

    fun getDiscoveredModels(provider: AiProviderType): List<DiscoveredModel> {
        val raw = prefs.getString("models_${provider.name}", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DiscoveredModel>>(raw) }.getOrDefault(emptyList())
    }

    fun getUsageStats(): TokenUsageStats {
        val raw = prefs.getString("token_usage_stats", null) ?: return TokenUsageStats()
        return runCatching { json.decodeFromString<TokenUsageStats>(raw) }.getOrDefault(TokenUsageStats())
    }

    fun recordUsage(
        promptTokens: Int,
        completionTokens: Int,
        cachedTokens: Int,
        estimatedCostUsd: Double
    ): TokenUsageStats {
        val current = getUsageStats()
        val updated = current.copy(
            totalRequests = current.totalRequests + 1,
            promptTokens = current.promptTokens + promptTokens,
            completionTokens = current.completionTokens + completionTokens,
            cachedTokens = current.cachedTokens + cachedTokens,
            estimatedCostUsd = current.estimatedCostUsd + estimatedCostUsd
        )
        prefs.edit().putString("token_usage_stats", json.encodeToString(updated)).apply()
        return updated
    }

    fun resetUsageStats() {
        prefs.edit().putString("token_usage_stats", json.encodeToString(TokenUsageStats())).apply()
    }
}
