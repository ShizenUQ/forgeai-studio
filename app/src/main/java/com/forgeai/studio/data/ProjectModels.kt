package com.forgeai.studio.data

import kotlinx.serialization.Serializable

@Serializable
enum class ProjectTemplate(
    val displayName: String,
    val badge: String,
    val description: String
) {
    MATERIAL_APP(
        displayName = "Material Android App",
        badge = "Java + XML",
        description = "Native Android Views, XML layouts, and interactive activity wiring"
    ),
    CANVAS_2D_GAME(
        displayName = "2D Canvas Game",
        badge = "60FPS SurfaceView",
        description = "60FPS GameSurfaceView loop, touch physics, and synthesized SoundPool audio"
    ),
    WEBGL_HTML5_SHELL(
        displayName = "WebGL / HTML5 Game Shell",
        badge = "WebView + JS Bridge",
        description = "Local WebViewAssetLoader shell with JS-to-Android bridge for instant HTML5/Canvas games"
    )
}

@Serializable
enum class BuildStatus {
    NEVER_BUILT,
    PREVIEW_READY,
    APK_READY,
    FAILED
}

@Serializable
data class ProjectMetadata(
    val id: String,
    val name: String,
    val packageId: String,
    val template: ProjectTemplate,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val lastBuildStatus: BuildStatus = BuildStatus.NEVER_BUILT,
    val lastBuildTimestampMs: Long? = null,
    val lastApkPath: String? = null
)

data class ProjectFileNode(
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lineCount: Int,
    val lastModifiedMs: Long
)

@Serializable
data class CheckpointSnapshot(
    val id: String,
    val turnId: String,
    val label: String,
    val createdAtMs: Long,
    val fileCount: Int,
    val snapshotDirPath: String
)

@Serializable
data class CompilerError(
    val file: String,
    val line: Int,
    val column: Int = 1,
    val message: String,
    val stage: String,
    val contextSnippet: String = ""
)

@Serializable
data class NormalizedErrorReport(
    val totalRawErrors: Int,
    val errors: List<CompilerError>,
    val fingerprint: String,
    val summaryText: String
)

@Serializable
data class BuildResult(
    val success: Boolean,
    val mode: String,
    val durationMs: Long,
    val dexPath: String? = null,
    val resourcesApPath: String? = null,
    val apkPath: String? = null,
    val rawLogs: String = "",
    val errorReport: NormalizedErrorReport? = null
)

@Serializable
data class RuntimeCrashReport(
    val timestampMs: Long,
    val exceptionClass: String,
    val message: String,
    val file: String? = null,
    val line: Int? = null,
    val stackTrace: String
)

data class ToolchainCheckItem(
    val id: String,
    val title: String,
    val ok: Boolean,
    val detail: String,
    val remediation: String? = null
)

data class ToolchainStatus(
    val aapt2Ready: Boolean,
    val androidJarReady: Boolean,
    val ecjReady: Boolean,
    val d8Ready: Boolean,
    val apksigReady: Boolean,
    val checks: List<ToolchainCheckItem>
) {
    val allReady: Boolean
        get() = aapt2Ready && androidJarReady && ecjReady && d8Ready && apksigReady
}

data class ProjectHealthSummary(
    val project: ProjectMetadata,
    val errorCount: Int,
    val warningCount: Int,
    val issues: List<FeatureIssue>,
    val lastCrash: RuntimeCrashReport?
)
