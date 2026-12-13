package com.forgeai.studio.analyzer

import android.os.Build
import android.os.FileObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.File

data class WorkspaceEditEvent(
    val projectId: String,
    val relativePath: String,
    val changeKind: ChangeKind,
    val timestampMs: Long = System.currentTimeMillis()
)

enum class ChangeKind {
    WEB_ASSET,
    XML_OR_RESOURCE,
    JAVA_CODE,
    MANIFEST_OR_OTHER
}

class WorkspaceFileWatcher(
    private val scope: CoroutineScope
) {
    private val _events = MutableSharedFlow<WorkspaceEditEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<WorkspaceEditEvent> = _events.asSharedFlow()

    private val observers = mutableListOf<FileObserver>()
    private var debounceJob: Job? = null

    fun notifyManualEdit(projectId: String, relativePath: String) {
        debounceJob?.cancel()
        debounceJob = scope.launch(Dispatchers.Default) {
            delay(90)
            _events.emit(
                WorkspaceEditEvent(
                    projectId = projectId,
                    relativePath = relativePath,
                    changeKind = classifyPath(relativePath)
                )
            )
        }
    }

    fun watchProject(projectId: String, projectRoot: File) {
        stopWatching()
        val dirs = listOf(
            File(projectRoot, "app/src/main/res/layout"),
            File(projectRoot, "app/src/main/res/values"),
            File(projectRoot, "app/src/main/assets/www"),
            File(projectRoot, "app/src/main")
        ).filter { it.exists() && it.isDirectory }

        dirs.forEach { dir ->
            val observer = createObserver(dir) { fileName ->
                if (fileName.isNullOrBlank()) return@createObserver
                val rel = File(dir, fileName).relativeTo(projectRoot).path.replace('\\', '/')
                notifyManualEdit(projectId, rel)
            }
            observer.startWatching()
            observers.add(observer)
        }
    }

    fun stopWatching() {
        observers.forEach { runCatching { it.stopWatching() } }
        observers.clear()
    }

    @Suppress("DEPRECATION")
    private fun createObserver(dir: File, onEvent: (String?) -> Unit): FileObserver {
        val mask = FileObserver.MODIFY or FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_TO
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(dir, mask) {
                override fun onEvent(event: Int, path: String?) = onEvent(path)
            }
        } else {
            object : FileObserver(dir.absolutePath, mask) {
                override fun onEvent(event: Int, path: String?) = onEvent(path)
            }
        }
    }

    companion object {
        fun classifyPath(relativePath: String): ChangeKind {
            val lower = relativePath.lowercase()
            return when {
                lower.contains("assets/www/") || lower.endsWith(".html") || lower.endsWith(".js") || lower.endsWith(".css") ->
                    ChangeKind.WEB_ASSET
                lower.endsWith(".java") -> ChangeKind.JAVA_CODE
                lower.contains("res/") && lower.endsWith(".xml") -> ChangeKind.XML_OR_RESOURCE
                else -> ChangeKind.MANIFEST_OR_OTHER
            }
        }
    }
}
