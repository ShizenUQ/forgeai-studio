package com.forgeai.studio.agent

import com.forgeai.studio.data.AgentMessage
import com.forgeai.studio.data.AiProviderType
import com.forgeai.studio.data.MessageRole
import com.forgeai.studio.data.ProjectRepository
import com.forgeai.studio.data.ProviderConfig
import com.forgeai.studio.data.SecureKeyStore
import com.forgeai.studio.data.ToolCallRecord
import java.util.UUID

class AgentOrchestrator(
    private val repository: ProjectRepository,
    private val keyStore: SecureKeyStore,
    private val toolRegistry: AgentToolRegistry,
    private val pacer: RateLimitPacer
) {
    private val geminiClient = GeminiClient()
    private val claudeClient = ClaudeClient()
    private val openRouterClient = OpenAiCompatibleClient(AiProviderType.OPENROUTER)
    private val openAiClient = OpenAiCompatibleClient(AiProviderType.OPENAI_COMPATIBLE)

    private val conversationHistory = mutableListOf<ConversationTurn>()

    fun clearHistory() {
        conversationHistory.clear()
    }

    suspend fun runAgentTurn(
        projectId: String,
        userPrompt: String,
        isAutoFixTurn: Boolean,
        safeAutoFixEnabled: Boolean,
        onToolProgress: (ToolCallRecord) -> Unit = {}
    ): AgentMessage {
        val config = keyStore.getConfig()
        val apiKey = keyStore.getApiKey(config.activeProvider)
        if (apiKey.isBlank()) {
            return AgentMessage(
                id = UUID.randomUUID().toString(),
                role = MessageRole.ASSISTANT,
                content = "No API key configured for ${config.activeProvider.displayName}. Open the Providers tab to save your key and auto-fetch models.",
                timestampMs = System.currentTimeMillis()
            )
        }

        val turnId = UUID.randomUUID().toString()
        // Mandatory pre-turn checkpoint for 1-tap Undo / Rollback
        val checkpoint = repository.createCheckpoint(
            projectId = projectId,
            turnId = turnId,
            label = if (isAutoFixTurn) "Before Auto-Fix" else "Before: ${userPrompt.take(32)}"
        )

        val client = selectClient(config.activeProvider)
        val baseUrl = when (config.activeProvider) {
            AiProviderType.OPENAI_COMPATIBLE -> config.customBaseUrl
            else -> config.activeProvider.defaultBaseUrl
        }

        // Dual-Model Routing: use fast/lite model for simple XML/UI requests, primary for logic/bugs
        var selectedModelId = if (!isAutoFixTurn && config.dualModelRouting && isSimpleUiOrXmlPrompt(userPrompt)) {
            config.fastModelId.ifBlank { config.primaryModelId }
        } else {
            config.primaryModelId
        }

        val staticSystemPrompt = buildStaticSystemPrompt()
        val toolRecords = mutableListOf<ToolCallRecord>()
        val editedFiles = mutableSetOf<String>()
        val seenErrorFingerprints = mutableMapOf<String, Int>()
        var lastScreenshot: String? = null
        var hadBuildError = false
        var buildSucceeded = false
        var totalPromptTok = 0
        var totalCompTok = 0
        var finalAssistantText = ""

        val maxSteps = if (isAutoFixTurn) 3 else 6
        var stepContext = buildString {
            val history = HistoryPruner.buildCompactHistoryContext(conversationHistory)
            if (history.isNotBlank()) appendLine(history)
            appendLine()
            appendLine("CURRENT USER REQUEST:")
            appendLine(userPrompt)
        }.trim()

        var autoFixAttempts = 0

        for (step in 1..maxSteps) {
            val llmResp = callWithPacingAnd429Retry(
                client = client,
                apiKey = apiKey,
                modelId = selectedModelId,
                baseUrl = baseUrl,
                config = config,
                staticSystemPrompt = staticSystemPrompt,
                payload = stepContext,
                screenshot = lastScreenshot
            )
            lastScreenshot = null // Ephemeral screenshot pruning after 1 turn

            totalPromptTok += llmResp.promptTokens
            totalCompTok += llmResp.completionTokens

            if (llmResp.textContent.isNotBlank()) {
                finalAssistantText = llmResp.textContent
            }

            if (llmResp.toolCalls.isEmpty()) {
                break
            }

            val stepResults = StringBuilder()
            var escalatedByLoopGuard = false

            for (call in llmResp.toolCalls) {
                val t0 = System.currentTimeMillis()
                val exec = toolRegistry.execute(
                    projectId = projectId,
                    toolName = call.name,
                    args = call.arguments,
                    strictAutoFixGuard = safeAutoFixEnabled || isAutoFixTurn
                )
                val dt = System.currentTimeMillis() - t0
                val record = ToolCallRecord(
                    id = call.id,
                    toolName = call.name,
                    summary = exec.summary,
                    argumentsPreview = call.arguments.toString().take(180),
                    resultPreview = exec.outputText.take(260),
                    durationMs = dt,
                    success = exec.success
                )
                toolRecords.add(record)
                onToolProgress(record)

                exec.editedFilePath?.let { editedFiles.add(it) }
                if (exec.screenshotWebpBase64 != null) lastScreenshot = exec.screenshotWebpBase64
                if (exec.buildSucceeded) buildSucceeded = true

                if (call.name == "run_preview_build" && !exec.success) {
                    hadBuildError = true
                    autoFixAttempts++
                    val fp = exec.compilerErrorFingerprint.orEmpty()
                    if (fp.isNotBlank()) {
                        val seenCount = (seenErrorFingerprints[fp] ?: 0) + 1
                        seenErrorFingerprints[fp] = seenCount
                        // Safe Auto-Fix Loop Guard #2: same error fingerprint twice -> stop blind edits, force 40-line read + Primary escalation
                        if (seenCount >= 2) {
                            selectedModelId = config.primaryModelId
                            escalatedByLoopGuard = true
                            stepResults.appendLine(
                                "LOOP GUARD TRIGGERED: Exact same compiler error fingerprint ($fp) occurred twice. " +
                                    "STOP blind patching. Call read_lines (+/-40 lines around the failing line) and analyze the root cause before making another edit."
                            )
                        }
                    }
                    // Safe Auto-Fix Loop Guard #1: max 3 auto-fix attempts per turn
                    if (isAutoFixTurn && autoFixAttempts >= 3) {
                        stepResults.appendLine("AUTO-FIX LIMIT REACHED (3/3). Summarize the remaining blocker cleanly for the user.")
                        break
                    }
                }

                stepResults.appendLine("[Tool ${call.name} -> ${if (exec.success) "OK" else "ERR"}]:\n${exec.outputText}")
            }

            stepContext = buildString {
                appendLine("USER REQUEST: $userPrompt")
                appendLine("TOOL RESULTS (Step $step):")
                appendLine(stepResults.toString().trim())
                if (escalatedByLoopGuard) {
                    appendLine("Escalated to Primary model (${config.primaryModelId}). Inspect surrounding 40 lines before patching.")
                }
            }

            if (isAutoFixTurn && autoFixAttempts >= 3) {
                if (finalAssistantText.isBlank()) {
                    finalAssistantText = "Stopped Safe Auto-Fix after 3 attempts to prevent destructive loops. You can review the logs or roll back using Undo."
                }
                break
            }
        }

        val costUsd = estimateCost(config.activeProvider, totalPromptTok, totalCompTok)
        keyStore.recordUsage(totalPromptTok, totalCompTok, 0, costUsd)

        if (finalAssistantText.isBlank()) {
            finalAssistantText = if (toolRecords.isNotEmpty()) {
                "Completed ${toolRecords.size} actions: ${toolRecords.joinToString(", ") { it.summary }}."
            } else {
                "Done."
            }
        }

        conversationHistory.add(
            ConversationTurn(
                id = turnId,
                userPrompt = userPrompt,
                assistantSummary = finalAssistantText,
                editedFiles = editedFiles,
                hadCompilerError = hadBuildError,
                buildSucceededAfter = buildSucceeded
            )
        )

        return AgentMessage(
            id = turnId,
            role = MessageRole.ASSISTANT,
            content = finalAssistantText,
            timestampMs = System.currentTimeMillis(),
            modelUsed = selectedModelId,
            toolCalls = toolRecords,
            checkpointId = checkpoint.id,
            tokensUsed = totalPromptTok + totalCompTok
        )
    }

    private suspend fun callWithPacingAnd429Retry(
        client: LlmClient,
        apiKey: String,
        modelId: String,
        baseUrl: String,
        config: ProviderConfig,
        staticSystemPrompt: String,
        payload: String,
        screenshot: String?
    ): LlmResponse {
        var attempt = 0
        while (true) {
            attempt++
            pacer.awaitSlot(config.freeTierPacerEnabled, config.maxRpm)
            try {
                return client.generateTurn(
                    apiKey = apiKey,
                    modelId = modelId,
                    baseUrl = baseUrl,
                    staticSystemPrompt = staticSystemPrompt,
                    conversationPayload = payload,
                    tools = toolRegistry.staticToolDefinitions,
                    optionalImageWebpBase64 = screenshot
                )
            } catch (rate: HttpRateLimitException) {
                if (!config.autoRetryOn429 || attempt >= 3) {
                    throw rate
                }
                pacer.countdownFor429(rate.retryAfterSeconds, attempt)
            }
        }
    }

    private fun selectClient(provider: AiProviderType): LlmClient = when (provider) {
        AiProviderType.GEMINI -> geminiClient
        AiProviderType.CLAUDE -> claudeClient
        AiProviderType.OPENROUTER -> openRouterClient
        AiProviderType.OPENAI_COMPATIBLE -> openAiClient
    }

    private fun isSimpleUiOrXmlPrompt(prompt: String): Boolean {
        val lower = prompt.lowercase()
        val uiWords = listOf("color", "text", "label", "button", "padding", "margin", "xml", "title", "theme", "font")
        val complexWords = listOf("physics", "collision", "crash", "bug", "error", "compile", "game loop", "sqlite", "surfaceview")
        return uiWords.any { it in lower } && complexWords.none { it in lower }
    }

    private fun estimateCost(provider: AiProviderType, inTok: Int, outTok: Int): Double {
        return when (provider) {
            AiProviderType.GEMINI -> (inTok * 0.15 + outTok * 0.60) / 1_000_000.0
            AiProviderType.CLAUDE -> (inTok * 3.00 + outTok * 15.00) / 1_000_000.0
            else -> (inTok * 0.50 + outTok * 1.50) / 1_000_000.0
        }
    }

    private fun buildStaticSystemPrompt(): String {
        val sdkManifest = toolRegistry.buildStaticSdkManifest()
        return """
            You are ForgeAI Studio's autonomous on-device Android & Game Engineering Agent.
            RULES FOR EXTREME TOKEN & RPM EFFICIENCY:
            1. Start by calling `get_blueprint()` or `list_files()` instead of blindly reading files.
            2. Batch multiple `patch_file` calls in a SINGLE turn whenever possible to respect Gemini Free Tier RPM limits.
            3. NEVER rewrite entire existing files; always use `patch_file` with targeted search/replace or line-range edits.
            4. When reading code, keep `read_lines` focused (<= 150 lines).
            5. After modifying `.java` or `.xml` files, call `run_preview_build()` to verify compilation.
            6. Use `inspect_ui(include_screenshot=false)` first for layout bounds & overlap checks; pass `include_screenshot=true` only if visual appearance must be checked.
            7. Never invent Gradle or androidx dependencies outside the SDK Capabilities Manifest below.

            SDK CAPABILITIES MANIFEST:
            $sdkManifest
        """.trimIndent()
    }
}
