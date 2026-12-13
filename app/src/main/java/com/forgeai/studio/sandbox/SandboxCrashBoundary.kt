package com.forgeai.studio.sandbox

import com.forgeai.studio.data.ProjectRepository
import com.forgeai.studio.data.RuntimeCrashReport
import java.io.PrintWriter
import java.io.StringWriter

class SandboxCrashBoundary(
    private val projectId: String,
    private val repository: ProjectRepository,
    private val onCrashCaptured: (RuntimeCrashReport) -> Unit
) {
    inline fun <T> guard(block: () -> T): T? {
        return try {
            block()
        } catch (t: Throwable) {
            report(t)
            null
        }
    }

    fun installThreadHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            report(throwable)
            // Keep studio alive if crash happened on a sandbox background thread (e.g. SurfaceView game loop)
            if (thread.name.contains("GameLoop", ignoreCase = true) || thread != android.os.Looper.getMainLooper().thread) {
                return@setDefaultUncaughtExceptionHandler
            }
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun report(t: Throwable) {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        val topFrame = t.stackTrace.firstOrNull { !it.className.startsWith("com.forgeai.studio.sandbox") }
            ?: t.stackTrace.firstOrNull()
        val report = RuntimeCrashReport(
            timestampMs = System.currentTimeMillis(),
            exceptionClass = t.javaClass.name,
            message = t.message ?: "Unexpected runtime error",
            file = topFrame?.fileName,
            line = topFrame?.lineNumber,
            stackTrace = sw.toString().take(2500)
        )
        repository.recordRuntimeCrash(projectId, report)
        onCrashCaptured(report)
    }
}
