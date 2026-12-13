package com.forgeai.studio.ui

import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.forgeai.studio.ForgeApplication
import com.forgeai.studio.sandbox.InspectedWidgetBounds
import com.forgeai.studio.sandbox.SandboxPreviewController
import com.forgeai.studio.sandbox.ViewTreeInspector
import com.forgeai.studio.ui.theme.StudioColors

@Composable
fun LivePreviewTab(state: StudioUiState, vm: StudioViewModel) {
    val project = state.activeProject ?: return
    val context = LocalContext.current
    val app = context.applicationContext as ForgeApplication
    val controller = remember(project.id) {
        SandboxPreviewController(context, app.repository).also { vm.previewController = it }
    }

    var screenMenuOpen by remember { mutableStateOf(false) }
    var inspectedWidget by remember { mutableStateOf<InspectedWidgetBounds?>(null) }
    val screens = state.blueprint?.screens?.map { it.layoutName }.orEmpty().ifEmpty { listOf("activity_main") }

    Column(modifier = Modifier.fillMaxSize()) {
        // Preview Toolbar: Screen Switcher, Fast DEX Compile, Tap-to-Inspect Toggle
        Surface(
            color = StudioColors.SurfaceCard,
            border = BorderStroke(1.dp, StudioColors.BorderHairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    OutlinedButton(onClick = { screenMenuOpen = true }) {
                        Text(state.activePreviewScreen)
                    }
                    DropdownMenu(expanded = screenMenuOpen, onDismissRequest = { screenMenuOpen = false }) {
                        screens.forEach { screen ->
                            DropdownMenuItem(
                                text = { Text(screen) },
                                onClick = {
                                    screenMenuOpen = false
                                    vm.selectPreviewScreen(screen)
                                }
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.runFastPreviewBuild(project.id) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Run DEX")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.TouchApp, contentDescription = null, tint = StudioColors.AccentBlue)
                        Spacer(Modifier.width(4.dp))
                        Switch(
                            checked = state.tapToInspectEnabled,
                            onCheckedChange = {
                                vm.toggleTapToInspect(it)
                                if (!it) inspectedWidget = null
                            }
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    FrameLayout(ctx)
                },
                update = { container ->
                    val tagKey = "${project.id}_${state.activePreviewScreen}_${state.previewReloadToken}_${state.previewDexPath}"
                    if (container.tag != tagKey) {
                        container.tag = tagKey
                        container.removeAllViews()
                        val view = controller.buildPreviewView(
                            project = project,
                            screenLayoutName = state.activePreviewScreen,
                            dexPath = state.previewDexPath,
                            resourcesApPath = state.previewResourcesApPath,
                            reloadToken = state.previewReloadToken,
                            onCrash = { crash -> vm.onSandboxRuntimeCrash(crash) }
                        )
                        container.addView(view)
                    }
                }
            )

            // Interactive Tap-to-Inspect Overlay
            if (state.tapToInspectEnabled) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        android.view.View(ctx).apply {
                            setOnTouchListener { _, event ->
                                if (event.action == MotionEvent.ACTION_UP) {
                                    inspectedWidget = ViewTreeInspector.hitTest(
                                        controller.currentRootView,
                                        event.x,
                                        event.y
                                    )
                                }
                                true
                            }
                        }
                    }
                )

                inspectedWidget?.let { w ->
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color(0xFF3B82F6),
                            topLeft = Offset(w.left.toFloat(), w.top.toFloat()),
                            size = Size((w.right - w.left).toFloat(), (w.bottom - w.top).toFloat()),
                            style = Stroke(width = 6f)
                        )
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                        border = BorderStroke(1.dp, StudioColors.AccentBlue),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "${w.widgetClass}#${w.idName}",
                                fontWeight = FontWeight.Bold,
                                color = StudioColors.AccentBlue
                            )
                            Text(
                                "File: app/src/main/res/layout/${state.activePreviewScreen}.xml · Bounds: [${w.left},${w.top}..${w.right},${w.bottom}]",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioColors.TextMuted
                            )
                            Button(
                                onClick = {
                                    vm.prefillAgentEditForWidget(
                                        file = "app/src/main/res/layout/${state.activePreviewScreen}.xml",
                                        widgetId = w.idName,
                                        widgetType = w.widgetClass
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                            ) {
                                Text("Ask AI to Edit This Element")
                            }
                        }
                    }
                }
            }

            // Crash Boundary Inline Overlay
            state.sandboxCrash?.let { crash ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
                    border = BorderStroke(1.dp, StudioColors.AccentRed),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.BugReport, contentDescription = null, tint = StudioColors.AccentRed)
                            Spacer(Modifier.width(8.dp))
                            Text("Runtime Error (Isolated Sandbox)", fontWeight = FontWeight.Bold, color = StudioColors.AccentRed)
                        }
                        Text("${crash.exceptionClass}: ${crash.message}", style = MaterialTheme.typography.bodyMedium)
                        Text("${crash.file ?: "unknown"}:${crash.line ?: 0}", style = MaterialTheme.typography.labelMedium, color = StudioColors.TextMuted)
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { vm.autoFixSandboxCrash(crash) },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                        ) {
                            Text("Safe Auto-Fix Crash")
                        }
                    }
                }
            }
        }
    }
}
