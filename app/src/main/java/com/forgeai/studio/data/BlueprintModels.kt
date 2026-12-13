package com.forgeai.studio.data

import kotlinx.serialization.Serializable

@Serializable
enum class WiringStatus(val label: String) {
    LINKED("Linked to Java"),
    UNWIRED_ONCLICK("Unwired onClick"),
    MISSING_ID("Missing @+id")
}

@Serializable
data class WidgetNode(
    val widgetType: String,
    val viewId: String?,
    val onClickMethod: String?,
    val text: String?,
    val line: Int,
    val wiringStatus: WiringStatus
)

@Serializable
data class ScreenBlueprint(
    val layoutName: String,
    val layoutPath: String,
    val linkedActivityClass: String?,
    val linkedActivityPath: String?,
    val isRegisteredInManifest: Boolean,
    val widgets: List<WidgetNode>
)

@Serializable
enum class GameSystemCategory(val label: String) {
    GAME_LOOP("Game Loop / FPS"),
    PHYSICS_COLLISION("Physics / Collision"),
    INPUT_TOUCH("Input / Touch"),
    DATA_STORAGE("Data / Storage"),
    AUDIO("Audio"),
    NETWORKING("Networking")
}

@Serializable
data class FeatureModuleInfo(
    val className: String,
    val filePath: String,
    val category: GameSystemCategory,
    val methods: List<String>
)

@Serializable
data class ColorSwatch(
    val name: String,
    val hex: String
)

@Serializable
data class AssetSummary(
    val colors: List<ColorSwatch>,
    val drawables: List<String>,
    val audioFiles: List<String>,
    val fonts: List<String>,
    val webAssets: List<String>,
    val stringCount: Int
)

@Serializable
data class ManifestSummary(
    val appName: String,
    val packageId: String,
    val orientation: String,
    val permissions: List<String>,
    val registeredActivities: List<String>,
    val missingPermissions: List<String>
)

@Serializable
enum class IssueSeverity {
    ERROR,
    WARNING
}

@Serializable
data class FeatureIssue(
    val id: String,
    val severity: IssueSeverity,
    val title: String,
    val detail: String,
    val filePath: String,
    val line: Int = 1,
    val autoFixPrompt: String
)

@Serializable
data class ProjectBlueprint(
    val analyzedAtMs: Long,
    val screens: List<ScreenBlueprint>,
    val featureModules: List<FeatureModuleInfo>,
    val assets: AssetSummary,
    val manifest: ManifestSummary,
    val issues: List<FeatureIssue>
)
