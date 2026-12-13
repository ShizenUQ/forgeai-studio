package com.forgeai.studio.analyzer

import android.util.Xml
import com.forgeai.studio.data.AssetSummary
import com.forgeai.studio.data.ColorSwatch
import com.forgeai.studio.data.FeatureIssue
import com.forgeai.studio.data.FeatureModuleInfo
import com.forgeai.studio.data.GameSystemCategory
import com.forgeai.studio.data.IssueSeverity
import com.forgeai.studio.data.ManifestSummary
import com.forgeai.studio.data.ProjectBlueprint
import com.forgeai.studio.data.ProjectRepository
import com.forgeai.studio.data.ScreenBlueprint
import com.forgeai.studio.data.WidgetNode
import com.forgeai.studio.data.WiringStatus
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader

class BlueprintAnalyzer(private val repository: ProjectRepository) {

    fun analyze(projectId: String): ProjectBlueprint {
        val root = repository.projectDir(projectId)
        val issues = mutableListOf<FeatureIssue>()

        val manifestFile = File(root, "app/src/main/AndroidManifest.xml")
        val manifest = parseManifest(manifestFile, issues)

        val javaFiles = root.walkTopDown()
            .filter { it.isFile && it.extension == "java" && !it.relativeTo(root).path.startsWith(".forge") }
            .toList()

        val javaContents = javaFiles.associate { file ->
            file.relativeTo(root).path.replace('\\', '/') to file.readText()
        }

        val layoutFiles = File(root, "app/src/main/res/layout")
            .listFiles { f -> f.isFile && f.extension == "xml" }
            ?.sortedBy { it.name }
            .orEmpty()

        val screens = layoutFiles.map { layoutFile ->
            val relPath = layoutFile.relativeTo(root).path.replace('\\', '/')
            val layoutName = layoutFile.nameWithoutExtension
            val matchedJava = findActivityForLayout(layoutName, javaContents)
            val activityClass = matchedJava?.first
                ?.substringAfter("app/src/main/java/")
                ?.removeSuffix(".java")
                ?.replace('/', '.')
            val shortActivity = activityClass?.substringAfterLast('.')
            val isRegistered = shortActivity == null ||
                manifest.registeredActivities.any { it.endsWith(shortActivity) }

            if (shortActivity != null && !isRegistered) {
                issues.add(
                    FeatureIssue(
                        id = "unreg_$shortActivity",
                        severity = IssueSeverity.ERROR,
                        title = "Activity not registered in AndroidManifest.xml",
                        detail = "$shortActivity exists in Java but has no <activity> entry in AndroidManifest.xml.",
                        filePath = "app/src/main/AndroidManifest.xml",
                        line = 1,
                        autoFixPrompt = "Register $shortActivity in app/src/main/AndroidManifest.xml."
                    )
                )
            }

            val widgets = parseLayoutWidgets(
                layoutFile.readText(),
                relPath,
                matchedJava?.second.orEmpty(),
                issues
            )

            ScreenBlueprint(
                layoutName = layoutName,
                layoutPath = relPath,
                linkedActivityClass = activityClass,
                linkedActivityPath = matchedJava?.first,
                isRegisteredInManifest = isRegistered,
                widgets = widgets
            )
        }

        val featureModules = classifyJavaModules(javaContents, issues)
        val assets = collectAssets(root, issues)

        // Semantic cross-checks: missing INTERNET permission when WebView or HttpURLConnection is used
        val usesNetwork = javaContents.values.any {
            it.contains("WebView") || it.contains("HttpURLConnection") || it.contains("URL(")
        }
        val hasInternetPerm = manifest.permissions.any { it.endsWith("INTERNET") }
        val missingPerms = mutableListOf<String>()
        if (usesNetwork && !hasInternetPerm) {
            missingPerms.add("android.permission.INTERNET")
            issues.add(
                FeatureIssue(
                    id = "missing_internet_perm",
                    severity = IssueSeverity.ERROR,
                    title = "Missing INTERNET permission",
                    detail = "Project uses WebView or network classes without android.permission.INTERNET in AndroidManifest.xml.",
                    filePath = "app/src/main/AndroidManifest.xml",
                    line = 3,
                    autoFixPrompt = "Add <uses-permission android:name=\"android.permission.INTERNET\" /> to app/src/main/AndroidManifest.xml."
                )
            )
        }

        // Check latest runtime crash
        repository.readLatestCrash(projectId)?.let { crash ->
            issues.add(
                0,
                FeatureIssue(
                    id = "runtime_crash_${crash.timestampMs}",
                    severity = IssueSeverity.ERROR,
                    title = "Uncaught crash in last run: ${crash.exceptionClass.substringAfterLast('.')}",
                    detail = "${crash.message.ifEmpty { "Crash at ${crash.file}:${crash.line}" }}",
                    filePath = crash.file ?: "MainActivity.java",
                    line = crash.line ?: 1,
                    autoFixPrompt = "Fix the runtime crash ${crash.exceptionClass}: ${crash.message} at ${crash.file}:${crash.line}."
                )
            )
        }

        return ProjectBlueprint(
            analyzedAtMs = System.currentTimeMillis(),
            screens = screens,
            featureModules = featureModules,
            assets = assets,
            manifest = manifest.copy(missingPermissions = missingPerms),
            issues = issues
        )
    }

    /**
     * Compact ~300-token symbol map for the AI agent's `get_blueprint()` tool.
     */
    fun toCompactPromptMap(projectId: String): String {
        val bp = analyze(projectId)
        return buildString {
            appendLine("PKG: ${bp.manifest.packageId} | ORIENT: ${bp.manifest.orientation} | PERMS: ${bp.manifest.permissions.joinToString(",") { it.substringAfterLast('.') }.ifEmpty { "none" }}")
            appendLine("SCREENS (${bp.screens.size}):")
            bp.screens.forEach { s ->
                val widgets = s.widgets.joinToString(", ") { w ->
                    val idStr = w.viewId?.let { "#$it" } ?: "(no-id)"
                    "${w.widgetType}$idStr[${w.wiringStatus.name}]"
                }
                appendLine("- ${s.layoutName} -> ${s.linkedActivityClass?.substringAfterLast('.') ?: "unlinked"} (manifest=${s.isRegisteredInManifest}): $widgets")
            }
            if (bp.featureModules.isNotEmpty()) {
                appendLine("SYSTEMS:")
                bp.featureModules.forEach { m ->
                    appendLine("- ${m.className} [${m.category.label}]: ${m.methods.take(6).joinToString(",")}")
                }
            }
            if (bp.assets.webAssets.isNotEmpty()) {
                appendLine("WEB_ASSETS: ${bp.assets.webAssets.joinToString(", ")}")
            }
            if (bp.issues.isNotEmpty()) {
                appendLine("ISSUES (${bp.issues.size}):")
                bp.issues.take(6).forEach { issue ->
                    appendLine("- [${issue.severity}] ${issue.title} (${issue.filePath}:${issue.line})")
                }
            }
        }.trim()
    }

    private fun parseManifest(manifestFile: File, issues: MutableList<FeatureIssue>): ManifestSummary {
        if (!manifestFile.exists()) {
            issues.add(
                FeatureIssue(
                    id = "missing_manifest",
                    severity = IssueSeverity.ERROR,
                    title = "Missing AndroidManifest.xml",
                    detail = "app/src/main/AndroidManifest.xml does not exist.",
                    filePath = "app/src/main/AndroidManifest.xml",
                    line = 1,
                    autoFixPrompt = "Create a valid app/src/main/AndroidManifest.xml."
                )
            )
            return ManifestSummary("Unknown", "com.forgeai.app", "unspecified", emptyList(), emptyList(), emptyList())
        }
        val text = manifestFile.readText()
        var pkg = "com.forgeai.app"
        var appName = "ForgeAI App"
        var orientation = "unspecified"
        val perms = mutableListOf<String>()
        val activities = mutableListOf<String>()

        runCatching {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(text))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "manifest" -> {
                            pkg = parser.getAttributeValue(null, "package") ?: pkg
                        }
                        "uses-permission" -> {
                            val name = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "name")
                                ?: parser.getAttributeValue(null, "android:name")
                            if (!name.isNullOrBlank()) perms.add(name)
                        }
                        "application" -> {
                            val label = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "label")
                                ?: parser.getAttributeValue(null, "android:label")
                            if (!label.isNullOrBlank() && !label.startsWith("@string/")) {
                                appName = label
                            }
                        }
                        "activity" -> {
                            val actName = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "name")
                                ?: parser.getAttributeValue(null, "android:name")
                            if (!actName.isNullOrBlank()) activities.add(actName)
                            val orient = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "screenOrientation")
                                ?: parser.getAttributeValue(null, "android:screenOrientation")
                            if (!orient.isNullOrBlank()) orientation = orient
                        }
                    }
                }
                event = parser.next()
            }
        }.onFailure { err ->
            issues.add(
                FeatureIssue(
                    id = "broken_manifest_xml",
                    severity = IssueSeverity.ERROR,
                    title = "Broken XML in AndroidManifest.xml",
                    detail = err.message ?: "Malformed XML syntax",
                    filePath = "app/src/main/AndroidManifest.xml",
                    line = 1,
                    autoFixPrompt = "Fix the malformed XML in app/src/main/AndroidManifest.xml: ${err.message}"
                )
            )
        }
        return ManifestSummary(appName, pkg, orientation, perms, activities, emptyList())
    }

    private fun findActivityForLayout(
        layoutName: String,
        javaContents: Map<String, String>
    ): Pair<String, String>? {
        val pattern = "R.layout.$layoutName"
        return javaContents.entries.firstOrNull { (_, code) -> code.contains(pattern) }?.toPair()
    }

    private fun parseLayoutWidgets(
        xmlText: String,
        relPath: String,
        javaCode: String,
        issues: MutableList<FeatureIssue>
    ): List<WidgetNode> {
        val widgets = mutableListOf<WidgetNode>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(xmlText))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val tag = parser.name
                    val rawId = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "id")
                        ?: parser.getAttributeValue(null, "android:id")
                    val viewId = rawId?.substringAfterLast('/')
                    val onClick = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "onClick")
                        ?: parser.getAttributeValue(null, "android:onClick")
                    val text = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "text")
                        ?: parser.getAttributeValue(null, "android:text")

                    val status = when {
                        !onClick.isNullOrBlank() && !javaCode.contains("void $onClick(") -> WiringStatus.UNWIRED_ONCLICK
                        viewId == null && tag in setOf("Button", "ImageButton", "EditText", "Switch", "CheckBox", "WebView") ->
                            WiringStatus.MISSING_ID
                        viewId != null && javaCode.contains("R.id.$viewId") -> WiringStatus.LINKED
                        viewId != null -> WiringStatus.LINKED
                        else -> WiringStatus.LINKED
                    }

                    if (status == WiringStatus.UNWIRED_ONCLICK) {
                        issues.add(
                            FeatureIssue(
                                id = "unwired_${relPath}_$onClick",
                                severity = IssueSeverity.WARNING,
                                title = "Unwired android:onClick=\"$onClick\"",
                                detail = "$tag references onClick='$onClick' in $relPath, but method was not found in linked Activity.",
                                filePath = relPath,
                                line = parser.lineNumber,
                                autoFixPrompt = "Implement public void $onClick(View view) in the Activity or wire click listener in Java."
                            )
                        )
                    }

                    widgets.add(
                        WidgetNode(
                            widgetType = tag.substringAfterLast('.'),
                            viewId = viewId,
                            onClickMethod = onClick,
                            text = text,
                            line = parser.lineNumber.coerceAtLeast(1),
                            wiringStatus = status
                        )
                    )
                }
                event = parser.next()
            }
        }.onFailure { err ->
            issues.add(
                FeatureIssue(
                    id = "broken_xml_${relPath.hashCode()}",
                    severity = IssueSeverity.ERROR,
                    title = "Broken XML tag in ${relPath.substringAfterLast('/')}",
                    detail = err.message ?: "XML parse error",
                    filePath = relPath,
                    line = 1,
                    autoFixPrompt = "Fix the broken XML syntax in $relPath: ${err.message}"
                )
            )
        }
        return widgets
    }

    private fun classifyJavaModules(
        javaContents: Map<String, String>,
        issues: MutableList<FeatureIssue>
    ): List<FeatureModuleInfo> {
        val methodRegex = Regex("""(?:public|private|protected)\s+(?:static\s+)?[\w<>\[\]]+\s+(\w+)\s*\(""")
        return javaContents.map { (path, code) ->
            val className = path.substringAfterLast('/').removeSuffix(".java")
            val methods = methodRegex.findAll(code).map { it.groupValues[1] }.distinct().toList()

            val category = when {
                code.contains("SurfaceView") || code.contains("requestAnimationFrame") || code.contains("Runnable") ->
                    GameSystemCategory.GAME_LOOP
                code.contains("updatePhysics") || code.contains("RectF") || code.contains("collision") ->
                    GameSystemCategory.PHYSICS_COLLISION
                code.contains("onTouchEvent") || code.contains("MotionEvent") || code.contains("OnClickListener") ->
                    GameSystemCategory.INPUT_TOUCH
                code.contains("SoundPool") || code.contains("MediaPlayer") || code.contains("ToneGenerator") ->
                    GameSystemCategory.AUDIO
                code.contains("WebView") || code.contains("HttpURLConnection") ->
                    GameSystemCategory.NETWORKING
                else -> GameSystemCategory.DATA_STORAGE
            }

            // Quick syntax sanity check: unbalanced braces
            val opens = code.count { it == '{' }
            val closes = code.count { it == '}' }
            if (opens != closes) {
                issues.add(
                    FeatureIssue(
                        id = "braces_${className}",
                        severity = IssueSeverity.ERROR,
                        title = "Unbalanced braces in $className.java",
                        detail = "Found $opens '{' and $closes '}' characters.",
                        filePath = path,
                        line = 1,
                        autoFixPrompt = "Fix unbalanced braces in $path."
                    )
                )
            }

            FeatureModuleInfo(
                className = className,
                filePath = path,
                category = category,
                methods = methods
            )
        }
    }

    private fun collectAssets(root: File, issues: MutableList<FeatureIssue>): AssetSummary {
        val colorsFile = File(root, "app/src/main/res/values/colors.xml")
        val colors = mutableListOf<ColorSwatch>()
        if (colorsFile.exists()) {
            val regex = Regex("""<color\s+name="([^"]+)">\s*(#[0-9a-fA-F]{6,8})\s*</color>""")
            regex.findAll(colorsFile.readText()).forEach {
                colors.add(ColorSwatch(it.groupValues[1], it.groupValues[2]))
            }
        }

        val stringsFile = File(root, "app/src/main/res/values/strings.xml")
        val stringCount = if (stringsFile.exists()) {
            Regex("""<string\s+name="[^"]+">""").findAll(stringsFile.readText()).count()
        } else 0

        val drawables = File(root, "app/src/main/res")
            .listFiles { f -> f.isDirectory && f.name.startsWith("drawable") }
            ?.flatMap { dir -> dir.listFiles()?.map { it.name }.orEmpty() }
            .orEmpty()

        val audioFiles = File(root, "app/src/main/res/raw")
            .listFiles()?.map { it.name }
            .orEmpty()

        val fonts = File(root, "app/src/main/res/font")
            .listFiles()?.map { it.name }
            .orEmpty()

        val webDir = File(root, "app/src/main/assets/www")
        val webAssets = if (webDir.exists()) {
            webDir.walkTopDown().filter { it.isFile }.map { it.relativeTo(webDir).path }.toList()
        } else emptyList()

        // Verify HTML script tags reference existing assets if web shell is used
        val indexHtml = File(webDir, "index.html")
        if (indexHtml.exists()) {
            val html = indexHtml.readText()
            Regex("""src="([^"]+\.js)"""").findAll(html).forEach { match ->
                val scriptName = match.groupValues[1]
                if (!scriptName.startsWith("http") && !File(webDir, scriptName).exists()) {
                    issues.add(
                        FeatureIssue(
                            id = "missing_js_$scriptName",
                            severity = IssueSeverity.ERROR,
                            title = "Missing script '$scriptName'",
                            detail = "index.html references $scriptName which does not exist in assets/www/.",
                            filePath = "app/src/main/assets/www/index.html",
                            line = 1,
                            autoFixPrompt = "Create app/src/main/assets/www/$scriptName or update index.html."
                        )
                    )
                }
            }
        }

        return AssetSummary(
            colors = colors,
            drawables = drawables,
            audioFiles = audioFiles,
            fonts = fonts,
            webAssets = webAssets,
            stringCount = stringCount
        )
    }
}
