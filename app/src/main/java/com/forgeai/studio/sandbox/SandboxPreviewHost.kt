package com.forgeai.studio.sandbox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.forgeai.studio.data.ProjectMetadata
import com.forgeai.studio.data.ProjectRepository
import com.forgeai.studio.data.ProjectTemplate
import com.forgeai.studio.data.RuntimeCrashReport
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileInputStream
import java.io.StringReader

enum class PreviewRenderMode(val label: String) {
    WEBVIEW_HOT("WebView Hot-Reload (<100ms)"),
    XML_INSTANT("XML Instant Preview (<250ms)"),
    DEX_SANDBOX("Sandbox DEX Runtime")
}

class SandboxPreviewController(
    private val context: Context,
    private val repository: ProjectRepository
) {
    var currentRootView: View? = null
        private set

    var currentMode: PreviewRenderMode = PreviewRenderMode.XML_INSTANT
        private set

    fun buildPreviewView(
        project: ProjectMetadata,
        screenLayoutName: String,
        dexPath: String?,
        resourcesApPath: String?,
        reloadToken: Long,
        onCrash: (RuntimeCrashReport) -> Unit
    ): View {
        val boundary = SandboxCrashBoundary(project.id, repository, onCrash)
        boundary.installThreadHandler()

        val projectRoot = repository.projectDir(project.id)
        val wwwIndex = File(projectRoot, "app/src/main/assets/www/index.html")

        // 1. Instant WebView Hot-Reload (<100ms) for HTML5/Canvas/WebGL templates
        if (project.template == ProjectTemplate.WEBGL_HTML5_SHELL && wwwIndex.exists()) {
            currentMode = PreviewRenderMode.WEBVIEW_HOT
            return boundary.guard {
                createLocalWebView(projectRoot, reloadToken)
            } ?: fallbackErrorView("Failed to load HTML5 WebView")
        }

        // 2. Fast Sandbox DEX Runtime (~1-2.5s) when compiled classes.dex & resources.ap_ exist
        if (!dexPath.isNullOrBlank() && !resourcesApPath.isNullOrBlank()) {
            val dexFile = File(dexPath)
            val apFile = File(resourcesApPath)
            if (dexFile.exists() && apFile.exists()) {
                currentMode = PreviewRenderMode.DEX_SANDBOX
                val loaded = boundary.guard {
                    val loader = SandboxClassLoader(context, dexFile, apFile)
                    // Try instantiating custom SurfaceView directly if layout hosts one, or inflate compiled layout
                    val inflated = loader.inflateLayout(project.packageId, screenLayoutName)
                    inflated
                }
                if (loaded != null) {
                    currentRootView = loaded
                    return loaded
                }
            }
        }

        // 3. Instant XML / Resource Preview (<250ms) directly from workspace XML
        currentMode = PreviewRenderMode.XML_INSTANT
        val xmlPreview = boundary.guard {
            inflateWorkspaceXmlFallback(projectRoot, screenLayoutName, project)
        } ?: fallbackErrorView("Unable to render $screenLayoutName.xml")

        currentRootView = xmlPreview
        return xmlPreview
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createLocalWebView(projectRoot: File, reloadToken: Long): View {
        val wwwDir = File(projectRoot, "app/src/main/assets/www")
        val prefs = context.getSharedPreferences("sandbox_web_${projectRoot.name}", Context.MODE_PRIVATE)
        val webView = WebView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false

            addJavascriptInterface(object {
                @JavascriptInterface
                fun saveHighScore(score: Int) {
                    val best = prefs.getInt("best_score", 0)
                    if (score > best) prefs.edit().putInt("best_score", score).apply()
                }

                @JavascriptInterface
                fun getHighScore(): Int = prefs.getInt("best_score", 0)
            }, "AndroidBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    val url = request.url.toString()
                    val prefix = "https://appassets.androidplatform.net/assets/www/"
                    if (url.startsWith(prefix)) {
                        val rel = url.removePrefix(prefix).substringBefore('?')
                        val target = File(wwwDir, rel).canonicalFile
                        if (target.path.startsWith(wwwDir.canonicalPath) && target.exists() && target.isFile) {
                            val mime = when {
                                rel.endsWith(".html") -> "text/html"
                                rel.endsWith(".js") -> "application/javascript"
                                rel.endsWith(".css") -> "text/css"
                                rel.endsWith(".json") -> "application/json"
                                rel.endsWith(".png") -> "image/png"
                                rel.endsWith(".webp") -> "image/webp"
                                else -> "application/octet-stream"
                            }
                            return WebResourceResponse(mime, "UTF-8", FileInputStream(target))
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }
            loadUrl("https://appassets.androidplatform.net/assets/www/index.html?t=$reloadToken")
        }
        currentRootView = webView
        return webView
    }

    /**
     * Parses workspace XML layout & colors.xml directly without waiting for AAPT2/ECJ/D8 (<250ms).
     */
    private fun inflateWorkspaceXmlFallback(
        projectRoot: File,
        layoutName: String,
        project: ProjectMetadata
    ): View {
        val colors = parseWorkspaceColors(File(projectRoot, "app/src/main/res/values/colors.xml"))
        val strings = parseWorkspaceStrings(File(projectRoot, "app/src/main/res/values/strings.xml"))
        val layoutFile = File(projectRoot, "app/src/main/res/layout/$layoutName.xml")

        if (!layoutFile.exists()) {
            return fallbackErrorView("Layout $layoutName.xml not found")
        }

        val rootContainer = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(StringReader(layoutFile.readText()))

        val containerStack = ArrayDeque<ViewGroup>()
        containerStack.addLast(rootContainer)

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfterLast('.')
                    val idRaw = parser.getAttributeValue(null, "android:id")?.substringAfterLast('/')
                    val bgRaw = parser.getAttributeValue(null, "android:background")
                    val textRaw = parser.getAttributeValue(null, "android:text")
                    val textColorRaw = parser.getAttributeValue(null, "android:textColor")
                    val textSizeRaw = parser.getAttributeValue(null, "android:textSize")
                    val orientation = parser.getAttributeValue(null, "android:orientation")
                    val bgColor = resolveColor(bgRaw, colors)
                    val fgColor = resolveColor(textColorRaw, colors)
                    val resolvedText = resolveString(textRaw, strings)

                    val createdView: View = when {
                        tag == "LinearLayout" -> LinearLayout(context).apply {
                            this.orientation = if (orientation == "horizontal") LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                            setPadding(48, 48, 48, 48)
                            bgColor?.let { setBackgroundColor(it) }
                        }
                        tag == "FrameLayout" || tag == "RelativeLayout" || tag == "ConstraintLayout" || tag == "ScrollView" -> FrameLayout(context).apply {
                            bgColor?.let { setBackgroundColor(it) }
                        }
                        tag == "TextView" -> TextView(context).apply {
                            text = resolvedText.ifEmpty { idRaw ?: "TextView" }
                            textSize = textSizeRaw?.removeSuffix("sp")?.toFloatOrNull() ?: 16f
                            setTextColor(fgColor ?: Color.parseColor("#F0F6FC"))
                            bgColor?.let { setBackgroundColor(it) }
                            setPadding(16, 16, 16, 16)
                        }
                        tag == "Button" -> Button(context).apply {
                            text = resolvedText.ifEmpty { idRaw ?: "Button" }
                            setTextColor(fgColor ?: Color.WHITE)
                            val tint = resolveColor(parser.getAttributeValue(null, "android:backgroundTint"), colors)
                                ?: bgColor ?: Color.parseColor("#3B82F6")
                            background = GradientDrawable().apply {
                                setColor(tint)
                                cornerRadius = 18f
                            }
                            setPadding(32, 20, 32, 20)
                        }
                        tag.contains("SurfaceView") -> TextView(context).apply {
                            text = "2D Canvas Surface (${project.name})\nTap 'Compile DEX' to run 60FPS Java loop"
                            gravity = Gravity.CENTER
                            setTextColor(Color.parseColor("#38BDF8"))
                            setBackgroundColor(Color.parseColor("#090D16"))
                            textSize = 15f
                        }
                        else -> TextView(context).apply {
                            text = "<$tag ${idRaw ?: ""}>"
                            setTextColor(Color.parseColor("#94A3B8"))
                            setPadding(16, 12, 16, 12)
                        }
                    }

                    if (!idRaw.isNullOrBlank()) {
                        createdView.tag = idRaw
                    }
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        if (tag.contains("SurfaceView") || tag == "LinearLayout" || tag == "FrameLayout") {
                            ViewGroup.LayoutParams.MATCH_PARENT
                        } else ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 12, 0, 12)
                    }
                    containerStack.last().addView(createdView, lp)
                    if (createdView is ViewGroup) {
                        containerStack.addLast(createdView)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfterLast('.')
                    if (tag in setOf("LinearLayout", "FrameLayout", "RelativeLayout", "ConstraintLayout", "ScrollView") && containerStack.size > 1) {
                        containerStack.removeLast()
                    }
                }
            }
            event = parser.next()
        }
        return rootContainer
    }

    private fun parseWorkspaceColors(file: File): Map<String, Int> {
        if (!file.exists()) return emptyMap()
        val map = mutableMapOf<String, Int>()
        Regex("""<color\s+name="([^"]+)">\s*(#[0-9a-fA-F]{6,8})\s*</color>""").findAll(file.readText()).forEach {
            runCatching { map[it.groupValues[1]] = Color.parseColor(it.groupValues[2]) }
        }
        return map
    }

    private fun parseWorkspaceStrings(file: File): Map<String, String> {
        if (!file.exists()) return emptyMap()
        val map = mutableMapOf<String, String>()
        Regex("""<string\s+name="([^"]+)">([^<]*)</string>""").findAll(file.readText()).forEach {
            map[it.groupValues[1]] = it.groupValues[2]
        }
        return map
    }

    private fun resolveColor(raw: String?, colors: Map<String, Int>): Int? {
        if (raw.isNullOrBlank()) return null
        if (raw.startsWith("#")) return runCatching { Color.parseColor(raw) }.getOrNull()
        if (raw.startsWith("@color/")) return colors[raw.removePrefix("@color/")]
        return null
    }

    private fun resolveString(raw: String?, strings: Map<String, String>): String {
        if (raw.isNullOrBlank()) return ""
        if (raw.startsWith("@string/")) return strings[raw.removePrefix("@string/")] ?: raw
        return raw
    }

    private fun fallbackErrorView(msg: String): View = TextView(context).apply {
        text = msg
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#F87171"))
        setBackgroundColor(Color.parseColor("#0D1117"))
        setPadding(32, 32, 32, 32)
    }
}
