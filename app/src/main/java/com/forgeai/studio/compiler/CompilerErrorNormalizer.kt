package com.forgeai.studio.compiler

import com.forgeai.studio.data.CompilerError
import com.forgeai.studio.data.NormalizedErrorReport
import java.io.File
import java.security.MessageDigest

object CompilerErrorNormalizer {

    private val ecjHeaderRegex = Regex("""^\d+\.\s+(ERROR|WARNING)\s+in\s+(.+?)\s+\(at line (\d+)\)\s*$""")
    private val aaptErrorRegex = Regex("""^(.+?):(\d+)(?::(\d+))?:\s*(?:error|ERROR):\s*(.+)$""")

    fun normalize(
        rawLog: String,
        stage: String,
        projectRoot: File
    ): NormalizedErrorReport {
        val parsed = mutableListOf<CompilerError>()
        val lines = rawLog.lines()
        val rootPath = projectRoot.absolutePath.trimEnd('/') + "/"

        var i = 0
        while (i < lines.size) {
            val line = lines[i].trimEnd()

            val ecjMatch = ecjHeaderRegex.matchEntire(line)
            if (ecjMatch != null && ecjMatch.groupValues[1] == "ERROR") {
                val rawFile = ecjMatch.groupValues[2]
                val lineNum = ecjMatch.groupValues[3].toIntOrNull() ?: 1
                var msg = ""
                var j = i + 1
                while (j < lines.size && j <= i + 5) {
                    val candidate = lines[j].trim()
                    if (candidate.isNotEmpty() && !candidate.startsWith("^") && !candidate.contains("----------")) {
                        if (j > i + 1 && !candidate.endsWith(";")) {
                            msg = candidate
                        }
                    }
                    if (candidate.contains("----------")) break
                    j++
                }
                if (msg.isBlank()) {
                    msg = lines.getOrNull(i + 3)?.trim()?.ifBlank { lines.getOrNull(i + 1)?.trim() } ?: "Java compilation error"
                }
                val relFile = rawFile.removePrefix(rootPath).substringAfter("/app/src/main/").let {
                    if (rawFile.startsWith(rootPath)) rawFile.removePrefix(rootPath) else it
                }
                parsed.add(
                    CompilerError(
                        file = relFile,
                        line = lineNum,
                        message = msg,
                        stage = stage,
                        contextSnippet = readContextSnippet(projectRoot, relFile, lineNum)
                    )
                )
                i = j
                continue
            }

            val aaptMatch = aaptErrorRegex.matchEntire(line)
            if (aaptMatch != null) {
                val rawFile = aaptMatch.groupValues[1]
                val lineNum = aaptMatch.groupValues[2].toIntOrNull() ?: 1
                val colNum = aaptMatch.groupValues[3].toIntOrNull() ?: 1
                val msg = aaptMatch.groupValues[4].trim()
                val relFile = rawFile.removePrefix(rootPath)
                parsed.add(
                    CompilerError(
                        file = relFile,
                        line = lineNum,
                        column = colNum,
                        message = msg,
                        stage = stage,
                        contextSnippet = readContextSnippet(projectRoot, relFile, lineNum)
                    )
                )
            }
            i++
        }

        if (parsed.isEmpty() && rawLog.isNotBlank()) {
            parsed.add(
                CompilerError(
                    file = "build.log",
                    line = 1,
                    message = rawLog.lines().firstOrNull { it.isNotBlank() }?.take(220) ?: "Build failed",
                    stage = stage
                )
            )
        }

        // Deduplicate cascading errors on the same file+line and cap to top 6 root-cause errors
        val deduped = parsed
            .distinctBy { "${it.file}:${it.line}:${it.message.take(40)}" }
            .take(6)

        val fingerprint = sha256Short(deduped.joinToString("|") { "${it.stage}:${it.file}:${it.line}:${it.message}" })

        val summary = buildString {
            appendLine("Build failed at $stage (${deduped.size}/${parsed.size} root-cause errors shown):")
            deduped.forEachIndexed { idx, err ->
                appendLine("${idx + 1}. ${err.file}:${err.line} -> ${err.message}")
                if (err.contextSnippet.isNotBlank()) {
                    appendLine(err.contextSnippet)
                }
            }
        }.trim()

        return NormalizedErrorReport(
            totalRawErrors = parsed.size,
            errors = deduped,
            fingerprint = fingerprint,
            summaryText = summary
        )
    }

    private fun readContextSnippet(projectRoot: File, relFile: String, targetLine: Int): String {
        val file = File(projectRoot, relFile)
        if (!file.exists() || !file.isFile) return ""
        val allLines = runCatching { file.readLines() }.getOrNull() ?: return ""
        val start = (targetLine - 4).coerceAtLeast(0)
        val end = (targetLine + 2).coerceAtMost(allLines.lastIndex)
        if (start > end) return ""
        return buildString {
            for (idx in start..end) {
                val ln = idx + 1
                val marker = if (ln == targetLine) ">" else " "
                appendLine("   $marker $ln: ${allLines[idx]}")
            }
        }.trimEnd()
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
