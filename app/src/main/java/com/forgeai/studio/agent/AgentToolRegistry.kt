package com.forgeai.studio.agent

import android.content.Context
import com.forgeai.studio.analyzer.BlueprintAnalyzer
import com.forgeai.studio.analyzer.WorkspaceFileWatcher
import com.forgeai.studio.compiler.CompilerClient
import com.forgeai.studio.data.ProjectRepository
import com.forgeai.studio.sandbox.SandboxPreviewController
import com.forgeai.studio.sandbox.ViewTreeInspector
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class ToolExecutionResult(
    val toolName: String,
    val outputText: String,
    val summary: String,
    val success: Boolean,
    val editedFilePath: String? = null,
    val screenshotWebpBase64: String? = null,
    val compilerErrorFingerprint: String? = null,
    val buildSucceeded: Boolean = false
)

data class ToolSchemaDef(
    val name: String,
    val description: String,
    val requiredParams: List<String>,
    val propertiesJson: String
)

class AgentToolRegistry(
    private val context: Context,
    private val repository: ProjectRepository,
    private val analyzer: BlueprintAnalyzer,
    private val compilerClient: CompilerClient,
    private val fileWatcher: WorkspaceFileWatcher,
    private val previewControllerProvider: () -> SandboxPreviewController?
) {
    private val json = Json { ignoreUnknownKeys = true }

    val staticToolDefinitions: List<ToolSchemaDef> = listOf(
        ToolSchemaDef(
            name = "list_files",
            description = "Returns compact workspace file tree with line counts.",
            requiredParams = emptyList(),
            propertiesJson = "{}"
        ),
        ToolSchemaDef(
            name = "get_blueprint",
            description = "Returns ~300-token live Feature & UI Symbol Map from the static analyzer.",
            requiredParams = emptyList(),
            propertiesJson = "{}"
        ),
        ToolSchemaDef(
            name = "read_lines",
            description = "Reads specific line range of a file (hard max 150 lines per call).",
            requiredParams = listOf("path", "start_line", "end_line"),
            propertiesJson = """
                {
                  "path": {"type": "string", "description": "Relative project path"},
                  "start_line": {"type": "integer", "description": "1-based start line"},
                  "end_line": {"type": "integer", "description": "1-based end line (max start+149)"}
                }
            """.trimIndent()
        ),
        ToolSchemaDef(
            name = "search_code",
            description = "Greps workspace text files for a query and returns matching line numbers.",
            requiredParams = listOf("query"),
            propertiesJson = """
                {
                  "query": {"type": "string", "description": "Substring or regex to search"}
                }
            """.trimIndent()
        ),
        ToolSchemaDef(
            name = "patch_file",
            description = "Applies targeted search-and-replace or line-range edits. Never rewrite full existing files.",
            requiredParams = listOf("path", "edits"),
            propertiesJson = """
                {
                  "path": {"type": "string", "description": "Relative file path"},
                  "edits": {
                    "type": "array",
                    "items": {
                      "type": "object",
                      "properties": {
                        "search": {"type": "string"},
                        "replace": {"type": "string"},
                        "start_line": {"type": "integer"},
                        "end_line": {"type": "integer"}
                      },
                      "required": ["replace"]
                    }
                  }
                }
            """.trimIndent()
        ),
        ToolSchemaDef(
            name = "create_file",
            description = "Creates a new file at relative path with content.",
            requiredParams = listOf("path", "content"),
            propertiesJson = """
                {
                  "path": {"type": "string"},
                  "content": {"type": "string"}
                }
            """.trimIndent()
        ),
        ToolSchemaDef(
            name = "delete_file",
            description = "Deletes a file at relative path.",
            requiredParams = listOf("path"),
            propertiesJson = """
                {
                  "path": {"type": "string"}
                }
            """.trimIndent()
        ),
        ToolSchemaDef(
            name = "run_preview_build",
            description = "Runs fast sandbox DEX/XML build and returns compressed compiler errors.",
            requiredParams = emptyList(),
            propertiesJson = "{}"
        ),
        ToolSchemaDef(
            name = "inspect_ui",
            description = "Returns compact JSON view bounds + overlap/clipping lint. Set include_screenshot=true only when visual layout check is needed.",
            requiredParams = listOf("include_screenshot"),
            propertiesJson = """
                {
                  "include_screenshot": {"type": "boolean"}
                }
            """.trimIndent()
        ),
        ToolSchemaDef(
            name = "read_runtime_crashes",
            description = "Returns the latest caught runtime crash report from the sandbox or debug bridge.",
            requiredParams = emptyList(),
            propertiesJson = "{}"
        )
    )

    suspend fun execute(
        projectId: String,
        toolName: String,
        args: JsonObject,
        strictAutoFixGuard: Boolean
    ): ToolExecutionResult {
        return when (toolName) {
            "list_files" -> {
                val files = repository.listFiles(projectId).filter { !it.isDirectory }
                val text = files.joinToString("\n") { "${it.relativePath} (${it.lineCount}L)" }
                ToolExecutionResult(toolName, text.ifEmpty { "(empty)" }, "Listed ${files.size} files", true)
            }
            "get_blueprint" -> {
                val bp = analyzer.toCompactPromptMap(projectId)
                ToolExecutionResult(toolName, bp, "Fetched Feature & UI Blueprint", true)
            }
            "read_lines" -> {
                val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                val start = (args["start_line"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
                val requestedEnd = args["end_line"]?.jsonPrimitive?.intOrNull ?: (start + 149)
                // Hard max 150 lines per call
                val end = requestedEnd.coerceAtMost(start + 149).coerceAtLeast(start)
                val content = repository.readFile(projectId, path)
                if (content.isEmpty()) {
                    ToolExecutionResult(toolName, "File not found or empty: $path", "Missing $path", false)
                } else {
                    val allLines = content.lines()
                    val sIdx = (start - 1).coerceAtMost(allLines.lastIndex)
                    val eIdx = (end - 1).coerceAtMost(allLines.lastIndex)
                    val numbered = (sIdx..eIdx).joinToString("\n") { idx -> "${idx + 1}: ${allLines[idx]}" }
                    ToolExecutionResult(
                        toolName,
                        "$path (lines ${sIdx + 1}..${eIdx + 1} of ${allLines.size}):\n$numbered",
                        "Read $path:${sIdx + 1}-${eIdx + 1}",
                        true
                    )
                }
            }
            "search_code" -> {
                val query = args["query"]?.jsonPrimitive?.content.orEmpty()
                if (query.isBlank()) {
                    ToolExecutionResult(toolName, "Empty query", "Search failed", false)
                } else {
                    val matches = mutableListOf<String>()
                    repository.listFiles(projectId).filter { !it.isDirectory }.forEach { node ->
                        val lines = repository.readFile(projectId, node.relativePath).lines()
                        lines.forEachIndexed { idx, line ->
                            if (line.contains(query, ignoreCase = true) && matches.size < 35) {
                                matches.add("${node.relativePath}:${idx + 1}: ${line.trim().take(120)}")
                            }
                        }
                    }
                    val out = matches.joinToString("\n").ifEmpty { "No matches for '$query'." }
                    ToolExecutionResult(toolName, out, "Found ${matches.size} matches", true)
                }
            }
            "patch_file" -> {
                val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                val existing = repository.readFile(projectId, path)
                if (existing.isEmpty()) {
                    ToolExecutionResult(toolName, "Cannot patch missing file '$path'. Use create_file for new files.", "Patch failed", false)
                } else {
                    val rawEdits = args["edits"]?.jsonArray.orEmpty().map { el ->
                        val obj = el.jsonObject
                        FilePatchEdit(
                            search = obj["search"]?.jsonPrimitive?.content,
                            replace = obj["replace"]?.jsonPrimitive?.content.orEmpty(),
                            startLine = obj["start_line"]?.jsonPrimitive?.intOrNull,
                            endLine = obj["end_line"]?.jsonPrimitive?.intOrNull
                        )
                    }
                    val (updated, outcome) = PatchEngine.applyEdits(existing, rawEdits, strictAutoFixGuard)
                    if (outcome.success) {
                        repository.writeFile(projectId, path, updated)
                        fileWatcher.notifyManualEdit(projectId, path)
                        ToolExecutionResult(
                            toolName = toolName,
                            outputText = "${outcome.message} in $path",
                            summary = "${outcome.message} ${path.substringAfterLast('/')}",
                            success = true,
                            editedFilePath = path
                        )
                    } else {
                        ToolExecutionResult(toolName, outcome.message, "Patch rejected", false)
                    }
                }
            }
            "create_file" -> {
                val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                val content = args["content"]?.jsonPrimitive?.content.orEmpty()
                val exists = File(repository.projectDir(projectId), path).exists()
                if (exists) {
                    ToolExecutionResult(toolName, "File $path already exists. Use patch_file instead of create_file.", "Create blocked", false)
                } else {
                    repository.writeFile(projectId, path, content)
                    fileWatcher.notifyManualEdit(projectId, path)
                    ToolExecutionResult(toolName, "Created $path (${content.lines().size} lines)", "Created ${path.substringAfterLast('/')}", true, editedFilePath = path)
                }
            }
            "delete_file" -> {
                val path = args["path"]?.jsonPrimitive?.content.orEmpty()
                val ok = repository.deleteFile(projectId, path)
                if (ok) fileWatcher.notifyManualEdit(projectId, path)
                ToolExecutionResult(toolName, if (ok) "Deleted $path" else "File not found: $path", if (ok) "Deleted $path" else "Delete failed", ok)
            }
            "run_preview_build" -> {
                val res = compilerClient.runBuild(projectId, fullApk = false, releaseExport = false)
                if (res.success) {
                    ToolExecutionResult(
                        toolName = toolName,
                        outputText = "Preview build succeeded in ${res.durationMs}ms.",
                        summary = "Built Preview DEX in ${"%.1f".format(res.durationMs / 1000.0)}s",
                        success = true,
                        buildSucceeded = true
                    )
                } else {
                    val errText = res.errorReport?.summaryText ?: res.rawLogs.take(1200)
                    ToolExecutionResult(
                        toolName = toolName,
                        outputText = errText,
                        summary = "Build failed (${res.errorReport?.errors?.size ?: 1} errors)",
                        success = false,
                        compilerErrorFingerprint = res.errorReport?.fingerprint
                    )
                }
            }
            "inspect_ui" -> {
                val includeShot = args["include_screenshot"]?.jsonPrimitive?.booleanOrNull ?: false
                val rootView = previewControllerProvider()?.currentRootView
                val compactTree = ViewTreeInspector.toCompactJson(rootView)
                val webp = if (includeShot) ViewTreeInspector.captureDownscaledWebpBase64(rootView) else null
                ToolExecutionResult(
                    toolName = toolName,
                    outputText = compactTree,
                    summary = if (webp != null) "Inspected UI Tree + 512px WebP" else "Inspected UI Tree",
                    success = true,
                    screenshotWebpBase64 = webp
                )
            }
            "read_runtime_crashes" -> {
                val crash = repository.readLatestCrash(projectId)
                val out = if (crash == null) {
                    "No runtime crashes recorded."
                } else {
                    "Crash: ${crash.exceptionClass}: ${crash.message} at ${crash.file}:${crash.line}\n${crash.stackTrace.take(1000)}"
                }
                ToolExecutionResult(toolName, out, if (crash == null) "No crashes" else "Read crash report", true)
            }
            else -> ToolExecutionResult(toolName, "Unknown tool: $toolName", "Unknown tool", false)
        }
    }

    fun buildStaticSdkManifest(): String {
        return runCatching {
            context.assets.open("sdk/sdk_capabilities.json").bufferedReader().readText()
        }.getOrDefault("{\"javaSourceTarget\":\"11\",\"minSdk\":26,\"targetSdk\":34}")
    }
}
