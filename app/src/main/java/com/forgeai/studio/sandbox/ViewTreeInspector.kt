package com.forgeai.studio.sandbox

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

@Serializable
data class InspectedWidgetBounds(
    val idName: String,
    val widgetClass: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val text: String? = null,
    val clipped: Boolean = false
)

@Serializable
data class ViewTreeInspectionReport(
    val width: Int,
    val height: Int,
    val nodeCount: Int,
    val lintWarnings: List<String>,
    val widgets: List<InspectedWidgetBounds>
)

object ViewTreeInspector {

    private val json = Json { prettyPrint = false }

    fun inspect(root: View?): ViewTreeInspectionReport {
        if (root == null) {
            return ViewTreeInspectionReport(0, 0, 0, listOf("Preview view is not mounted."), emptyList())
        }

        val widgets = mutableListOf<InspectedWidgetBounds>()
        val warnings = mutableListOf<String>()
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)

        fun traverse(view: View) {
            if (view.visibility != View.VISIBLE) return
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            val l = loc[0] - rootLoc[0]
            val t = loc[1] - rootLoc[1]
            val r = l + view.width
            val b = t + view.height

            val idName = resolveIdName(view)
            val text = (view as? TextView)?.text?.toString()?.take(36)
            var clipped = false
            if (view is TextView && view.layout != null) {
                val ellipsized = view.layout.getEllipsisCount((view.lineCount - 1).coerceAtLeast(0)) > 0
                if (ellipsized) {
                    clipped = true
                    warnings.add("Text clipped in ${view.javaClass.simpleName}#$idName")
                }
            }
            if (r > root.width + 4 || b > root.height + 4) {
                clipped = true
                warnings.add("Bounds overflow screen in ${view.javaClass.simpleName}#$idName")
            }

            if (view.width > 0 && view.height > 0) {
                widgets.add(
                    InspectedWidgetBounds(
                        idName = idName,
                        widgetClass = view.javaClass.simpleName,
                        left = l,
                        top = t,
                        right = r,
                        bottom = b,
                        text = text,
                        clipped = clipped
                    )
                )
            }

            if (view is ViewGroup) {
                val childRects = mutableListOf<Pair<String, Rect>>()
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i)
                    if (child.visibility == View.VISIBLE && child.width > 0 && child.height > 0) {
                        val cLoc = IntArray(2)
                        child.getLocationInWindow(cLoc)
                        val rect = Rect(cLoc[0], cLoc[1], cLoc[0] + child.width, cLoc[1] + child.height)
                        val name = "${child.javaClass.simpleName}#${resolveIdName(child)}"
                        if (view !is android.widget.FrameLayout) {
                            childRects.forEach { (prevName, prevRect) ->
                                if (Rect.intersects(prevRect, rect)) {
                                    warnings.add("Overlap between $prevName and $name")
                                }
                            }
                        }
                        childRects.add(name to rect)
                    }
                    traverse(child)
                }
            }
        }

        traverse(root)

        return ViewTreeInspectionReport(
            width = root.width,
            height = root.height,
            nodeCount = widgets.size,
            lintWarnings = warnings.distinct().take(6),
            widgets = widgets.take(30)
        )
    }

    fun toCompactJson(root: View?): String = json.encodeToString(inspect(root))

    fun hitTest(root: View?, x: Float, y: Float): InspectedWidgetBounds? {
        val report = inspect(root)
        return report.widgets.lastOrNull { w ->
            x >= w.left && x <= w.right && y >= w.top && y <= w.bottom
        }
    }

    suspend fun captureDownscaledWebpBase64(view: View?): String? {
        if (view == null || view.width <= 0 || view.height <= 0) return null
        val bitmap = captureBitmap(view) ?: return null
        val maxDim = 512f
        val scale = minOf(maxDim / bitmap.width.toFloat(), maxDim / bitmap.height.toFloat(), 1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val baos = ByteArrayOutputStream()
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        scaled.compress(format, 75, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private suspend fun captureBitmap(view: View): Bitmap? {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val window = findWindow(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && window != null) {
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            val rect = Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
            val deferred = CompletableDeferred<Bitmap?>()
            runCatching {
                PixelCopy.request(
                    window,
                    rect,
                    bmp,
                    { result ->
                        if (result == PixelCopy.SUCCESS) deferred.complete(bmp)
                        else deferred.complete(drawSoftwareFallback(view, bmp))
                    },
                    Handler(Looper.getMainLooper())
                )
            }.onFailure {
                deferred.complete(drawSoftwareFallback(view, bmp))
            }
            return deferred.await()
        }
        return drawSoftwareFallback(view, bmp)
    }

    private fun drawSoftwareFallback(view: View, bmp: Bitmap): Bitmap {
        val canvas = Canvas(bmp)
        view.draw(canvas)
        return bmp
    }

    private fun findWindow(context: Context): Window? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx.window
            ctx = ctx.baseContext
        }
        return null
    }

    private fun resolveIdName(view: View): String {
        if (view.id == View.NO_ID) return "no-id"
        return runCatching {
            view.resources.getResourceEntryName(view.id)
        }.getOrDefault("id_${view.id}")
    }
}
