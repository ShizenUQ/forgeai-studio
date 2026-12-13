package com.forgeai.studio.data

import kotlinx.serialization.Serializable

@Serializable
enum class AiProviderType(
    val displayName: String,
    val defaultBaseUrl: String
) {
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta"),
    CLAUDE("Anthropic Claude", "https://api.anthropic.com/v1"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1"),
    OPENAI_COMPATIBLE("OpenAI-Compatible", "https://api.openai.com/v1")
}

@Serializable
enum class ModelTierBadge(val label: String) {
    FREE_PRIMARY("⭐ Recommended (Free Tier Primary)"),
    FREE_FAST("⚡ Recommended (Free Tier Fast / High-RPM)"),
    PAID_REQUIRED("💎 Paid / Billing Required"),
    STANDARD("Available")
}

@Serializable
data class DiscoveredModel(
    val id: String,
    val displayName: String,
    val provider: AiProviderType,
    val badge: ModelTierBadge = ModelTierBadge.STANDARD,
    val tierNote: String = "",
    val inputPricePerMillion: Double = 0.0,
    val outputPricePerMillion: Double = 0.0,
    val recommendedRpm: Int = 15
)

@Serializable
data class ProviderConfig(
    val activeProvider: AiProviderType = AiProviderType.GEMINI,
    val customBaseUrl: String = "https://api.openai.com/v1",
    val primaryModelId: String = "gemini-3.8-flash",
    val fastModelId: String = "gemini-3.5-flash-lite",
    val dualModelRouting: Boolean = true,
    val freeTierPacerEnabled: Boolean = true,
    val maxRpm: Int = 5,
    val autoRetryOn429: Boolean = true
)

@Serializable
data class TokenUsageStats(
    val totalRequests: Int = 0,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
    val estimatedCostUsd: Double = 0.0
)

data class RateLimitState(
    val isCoolingDown: Boolean = false,
    val remainingSeconds: Int = 0,
    val reason: String = "",
    val attemptNumber: Int = 0
)

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

@Serializable
data class ToolCallRecord(
    val id: String,
    val toolName: String,
    val summary: String,
    val argumentsPreview: String,
    val resultPreview: String,
    val durationMs: Long,
    val success: Boolean
)

@Serializable
data class AgentMessage(
    val id: String,
    val role: MessageRole,
    val content: String,
    val timestampMs: Long,
    val modelUsed: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val checkpointId: String? = null,
    val tokensUsed: Int = 0
)
