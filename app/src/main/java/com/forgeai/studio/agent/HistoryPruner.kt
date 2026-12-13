package com.forgeai.studio.agent

data class ConversationTurn(
    val id: String,
    val userPrompt: String,
    val assistantSummary: String,
    val editedFiles: Set<String> = emptySet(),
    val hadCompilerError: Boolean = false,
    val buildSucceededAfter: Boolean = false,
    val attachedScreenshotBase64: String? = null,
    val readFileSnippets: Map<String, String> = emptyMap()
)

object HistoryPruner {

    /**
     * Ephemeral Tool Pruning & Rolling Summary:
     * - Drops stale `read_lines` results for files edited in later turns.
     * - Drops fixed compiler error logs after a successful build.
     * - Drops old screenshots after 1 turn.
     * - Compresses turns older than the last 5 raw turns into a compact Project Memory summary.
     */
    fun buildCompactHistoryContext(turns: List<ConversationTurn>): String {
        if (turns.isEmpty()) return ""

        val recentStart = (turns.size - 5).coerceAtLeast(0)
        val olderTurns = turns.subList(0, recentStart)
        val recentTurns = turns.subList(recentStart, turns.size)

        // Track files edited later so older read snippets for those files are pruned
        val filesEditedLater = mutableSetOf<String>()
        val anyLaterBuildSucceeded = recentTurns.any { it.buildSucceededAfter }

        val sb = StringBuilder()
        if (olderTurns.isNotEmpty()) {
            sb.appendLine("PROJECT MEMORY (compressed ${olderTurns.size} earlier turns):")
            olderTurns.forEachIndexed { idx, t ->
                val files = if (t.editedFiles.isEmpty()) "read-only" else t.editedFiles.joinToString(",")
                sb.appendLine("${idx + 1}. User: ${t.userPrompt.take(80)} | Files: $files -> ${t.assistantSummary.take(100)}")
            }
            sb.appendLine()
        }

        sb.appendLine("RECENT TURNS:")
        for (i in recentTurns.indices.reversed()) {
            val t = recentTurns[i]
            val keepScreenshot = (i == recentTurns.lastIndex) && t.attachedScreenshotBase64 != null
            val validReads = t.readFileSnippets.filterKeys { it !in filesEditedLater }
            filesEditedLater.addAll(t.editedFiles)

            val turnSummary = buildString {
                append("User: ${t.userPrompt}\n")
                append("Assistant: ${t.assistantSummary}")
                if (validReads.isNotEmpty()) {
                    append("\n[Active reads: ${validReads.keys.joinToString(",")}]")
                }
                if (t.hadCompilerError && anyLaterBuildSucceeded) {
                    append("\n[Prior compiler errors resolved & pruned]")
                }
                if (t.attachedScreenshotBase64 != null && !keepScreenshot) {
                    append("\n[Older screenshot pruned]")
                }
            }
            sb.appendLine(turnSummary)
        }
        return sb.toString().trim()
    }
}
