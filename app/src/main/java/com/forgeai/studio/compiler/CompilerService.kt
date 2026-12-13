package com.forgeai.studio.compiler

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.forgeai.studio.data.BuildResult
import com.forgeai.studio.data.ProjectRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Runs inside android:process=":compiler" with largeHeap="true" so heavy ECJ/D8/AAPT2
 * memory usage is completely isolated from the main Studio UI process.
 */
class CompilerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var repository: ProjectRepository
    private lateinit var compiler: OnDeviceCompiler

    private val incomingHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == MSG_COMPILE_REQUEST) {
                val replyTo = msg.replyTo ?: return
                val projectId = msg.data.getString(KEY_PROJECT_ID).orEmpty()
                val fullApk = msg.data.getBoolean(KEY_FULL_APK, false)
                val releaseExport = msg.data.getBoolean(KEY_RELEASE_EXPORT, false)

                scope.launch {
                    val project = repository.getProject(projectId)
                    val result = if (project == null) {
                        BuildResult(
                            success = false,
                            mode = "ERROR",
                            durationMs = 0,
                            rawLogs = "Project '$projectId' not found."
                        )
                    } else if (fullApk) {
                        compiler.compileFullApk(project, releaseExport)
                    } else {
                        compiler.compileFastSandboxDex(project)
                    }
                    val reply = Message.obtain(null, MSG_COMPILE_RESULT).apply {
                        data = Bundle().apply {
                            putString(KEY_RESULT_JSON, json.encodeToString(result))
                        }
                    }
                    runCatching { replyTo.send(reply) }
                }
            }
        }
    }

    private val messenger = Messenger(incomingHandler)

    override fun onCreate() {
        super.onCreate()
        repository = ProjectRepository(applicationContext)
        compiler = OnDeviceCompiler(applicationContext, repository)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val MSG_COMPILE_REQUEST = 1001
        const val MSG_COMPILE_RESULT = 1002
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_FULL_APK = "full_apk"
        const val KEY_RELEASE_EXPORT = "release_export"
        const val KEY_RESULT_JSON = "result_json"
    }
}

class CompilerClient(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun runBuild(
        projectId: String,
        fullApk: Boolean,
        releaseExport: Boolean
    ): BuildResult {
        val deferred = CompletableDeferred<BuildResult>()
        val replyMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what == CompilerService.MSG_COMPILE_RESULT) {
                    val raw = msg.data.getString(CompilerService.KEY_RESULT_JSON)
                    val parsed = if (raw != null) {
                        runCatching { json.decodeFromString<BuildResult>(raw) }.getOrNull()
                    } else null
                    deferred.complete(
                        parsed ?: BuildResult(false, "IPC_ERROR", 0, rawLogs = "Empty compiler IPC payload")
                    )
                }
            }
        })

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val remote = Messenger(service)
                val req = Message.obtain(null, CompilerService.MSG_COMPILE_REQUEST).apply {
                    replyTo = replyMessenger
                    data = Bundle().apply {
                        putString(CompilerService.KEY_PROJECT_ID, projectId)
                        putBoolean(CompilerService.KEY_FULL_APK, fullApk)
                        putBoolean(CompilerService.KEY_RELEASE_EXPORT, releaseExport)
                    }
                }
                runCatching { remote.send(req) }.onFailure { err ->
                    deferred.complete(BuildResult(false, "IPC_SEND_FAIL", 0, rawLogs = err.message.orEmpty()))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (!deferred.isCompleted) {
                    deferred.complete(BuildResult(false, "IPC_DISCONNECTED", 0, rawLogs = "Compiler process crashed or disconnected"))
                }
            }
        }

        val intent = Intent(context, CompilerService::class.java)
        val bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        if (!bound) {
            return BuildResult(false, "IPC_BIND_FAIL", 0, rawLogs = "Failed to bind :compiler process")
        }

        return try {
            deferred.await()
        } finally {
            runCatching { context.unbindService(connection) }
        }
    }
}
