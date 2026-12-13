package com.forgeai.studio.agent

import kotlinx.serialization.Serializable

@Serializable
data class FilePatchEdit(
    val search: String? = null,
    val replace: String,
    val startLine: Int? = null,
    val endLine: Int? = null
)

data class PatchOutcome(
    val success: Boolean,
    val message: String,
    val linesAdded: Int = 0,
    val linesRemoved: Int = 0
)

/**
 * Applies targeted search-and-replace or line-range edits with whitespace-tolerant fuzzy matching.
 * Explicitly blocks full-file overwrites or accidental truncation of existing files.
 */
object PatchEngine {

    fun applyEdits(
        originalContent: String,
        edits: List<FilePatchEdit>,
        strictAutoFixGuard: Boolean
    ): Pair<String, PatchOutcome> {
        if (edits.isEmpty()) {
            return originalContent to PatchOutcome(false, "No edits supplied.")
        }

        var current = originalContent.replace("\r\n", "\n")
        val origLines = current.lines()
        var totalAdded = 0
        var totalRemoved = 0

        for ((idx, edit) in edits.withIndex()) {
            if (edit.startLine != null && edit.endLine != null) {
                val lines = current.lines().toMutableList()
                val startIdx = (edit.startLine - 1).coerceIn(0, lines.size)
                val endIdx = (edit.endLine - 1).coerceIn(startIdx - 1, lines.lastIndex)
                val removedCount = (endIdx - startIdx + 1).coerceAtLeast(0)
                val replacementLines = edit.replace.replace("\r\n", "\n").lines()

                if (strictAutoFixGuard && lines.size > 25 && removedCount > (lines.size * 0.65) && replacementLines.size < removedCount / 2) {
                    return originalContent to PatchOutcome(
                        false,
                        "Auto-fix guard blocked destructive patch (attempting to remove $removedCount of ${lines.size} lines)."
                    )
                }

                val prefix = if (startIdx > 0) lines.subList(0, startIdx) else emptyList()
                val suffix = if (endIdx + 1 < lines.size) lines.subList(endIdx + 1, lines.size) else emptyList()
                current = (prefix + replacementLines + suffix).joinToString("\n")
                totalRemoved += removedCount
                totalAdded += replacementLines.size
            } else {
                val search = edit.search?.replace("\r\n", "\n")
                if (search.isNullOrEmpty()) {
                    return originalContent to PatchOutcome(
                        false,
                        "Edit #$idx rejected: patch_file requires either 'search' or 'startLine/endLine'. Full-file replacement is forbidden."
                    )
                }

                // Guard against whole-file search-and-replace truncation
                if (strictAutoFixGuard && origLines.size > 25 && search.lines().size > origLines.size * 0.85 && edit.replace.lines().size < origLines.size * 0.4) {
                    return originalContent to PatchOutcome(
                        false,
                        "Auto-fix guard blocked near-full-file replacement."
                    )
                }

                val exactIdx = current.indexOf(search)
                if (exactIdx >= 0) {
                    current = current.substring(0, exactIdx) + edit.replace + current.substring(exactIdx + search.length)
                    totalRemoved += search.lines().size
                    totalAdded += edit.replace.lines().size
                } else {
                    // Whitespace-tolerant line-window fuzzy match
                    val fuzzyRange = findFuzzyLineRange(current.lines(), search.lines())
                        ?: return originalContent to PatchOutcome(
                            false,
                            "Edit #$idx failed: target snippet not found (even with whitespace normalization). Read lines first."
                        )

                    val lines = current.lines()
                    val replacementLines = edit.replace.replace("\r\n", "\n").lines()
                    val prefix = lines.subList(0, fuzzyRange.first)
                    val suffix = lines.subList(fuzzyRange.last + 1, lines.size)
                    current = (prefix + replacementLines + suffix).joinToString("\n")
                    totalRemoved += (fuzzyRange.last - fuzzyRange.first + 1)
                    totalAdded += replacementLines.size
                }
            }
        }

        return current to PatchOutcome(
            success = true,
            message = "Patched (+$totalAdded/-$totalRemoved)",
            linesAdded = totalAdded,
            linesRemoved = totalRemoved
        )
    }

    private fun findFuzzyLineRange(haystack: List<String>, needle: List<String>): IntRange? {
        val cleanNeedle = needle.map { normalizeWs(it) }.filter { it.isNotEmpty() }
        if (cleanNeedle.isEmpty()) return null

        for (start in haystack.indices) {
            var hIdx = start
            var nIdx = 0
            var firstMatched = -1
            var lastMatched = -1

            while (hIdx < haystack.size && nIdx < cleanNeedle.size) {
                val normH = normalizeWs(haystack[hIdx])
                if (normH.isEmpty()) {
                    hIdx++
                    continue
                }
                if (normH == cleanNeedle[nIdx]) {
                    if (firstMatched == -1) firstMatched = hIdx
                    lastMatched = hIdx
                    hIdx++
                    nIdx++
                } else {
                    break
                }
            }
            if (nIdx == cleanNeedle.size && firstMatched != -1) {
                return firstMatched..lastMatched
            }
        }
        return null
    }

    private fun normalizeWs(line: String): String =
        line.trim().replace(Regex("\\s+"), " ")
}
