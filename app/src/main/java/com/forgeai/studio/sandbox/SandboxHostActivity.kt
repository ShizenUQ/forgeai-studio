package com.forgeai.studio.sandbox

import android.app.Activity
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.widget.FrameLayout
import com.forgeai.studio.data.ProjectRepository

/**
 * Isolated Activity running inside android:process=":sandbox" for full-screen sandbox testing.
 */
class SandboxHostActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectId = intent.getStringExtra(EXTRA_PROJECT_ID).orEmpty()
        val layoutName = intent.getStringExtra(EXTRA_LAYOUT_NAME) ?: "activity_main"
        val dexPath = intent.getStringExtra(EXTRA_DEX_PATH)
        val resourcesApPath = intent.getStringExtra(EXTRA_RESOURCES_AP_PATH)

        val repo = ProjectRepository(applicationContext)
        val project = repo.getProject(projectId)
        val container = FrameLayout(this)
        setContentView(container)

        if (project != null) {
            val controller = SandboxPreviewController(this, repo)
            val view = controller.buildPreviewView(
                project = project,
                screenLayoutName = layoutName,
                dexPath = dexPath,
                resourcesApPath = resourcesApPath,
                reloadToken = System.currentTimeMillis(),
                onCrash = { _ -> }
            )
            container.addView(view)
        }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "project_id"
        const val EXTRA_LAYOUT_NAME = "layout_name"
        const val EXTRA_DEX_PATH = "dex_path"
        const val EXTRA_RESOURCES_AP_PATH = "resources_ap_path"
    }
}

/**
 * Dedicated :sandbox process service keeping the sandbox runtime isolated from the main Studio UI.
 */
class SandboxService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
