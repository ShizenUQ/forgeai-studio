package com.forgeai.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forgeai.studio.ui.theme.StudioColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(state: StudioUiState, vm: StudioViewModel) {
    val project = state.activeProject ?: return
    val tabs = listOf("AI Agent", "Preview", "Features", "Code")

    val exportApkLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) vm.exportSignedReleaseApk(uri)
    }

    Scaffold(
        containerColor = StudioColors.CanvasBg,
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { vm.closeProject() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Projects")
                        }
                    },
                    title = {
                        Column {
                            Text(project.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${project.packageId} · ${project.template.badge}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = StudioColors.SurfaceCard,
                        titleContentColor = StudioColors.TextPrimary
                    )
                )
                TabRow(
                    selectedTabIndex = state.activeWorkspaceTab,
                    containerColor = StudioColors.SurfaceCard,
                    contentColor = StudioColors.AccentBlue
                ) {
                    tabs.forEachIndexed { idx, label ->
                        Tab(
                            selected = state.activeWorkspaceTab == idx,
                            onClick = { vm.setWorkspaceTab(idx) },
                            text = {
                                Text(
                                    label,
                                    maxLines = 1,
                                    softWrap = false,
                                    fontSize = 12.sp,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = StudioColors.SurfaceCard,
                border = BorderStroke(1.dp, StudioColors.BorderHairline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = state.liveSyncEnabled,
                            onCheckedChange = { vm.toggleLiveSync(it) },
                            modifier = Modifier.scale(0.8f)
                        )
                        Text(
                            if (state.liveSyncEnabled) "Live" else "Off",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.liveSyncEnabled) StudioColors.AccentEmerald else StudioColors.TextMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            enabled = !state.isBuilding,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = {
                                exportApkLauncher.launch("${project.name.replace(' ', '_')}-release.apk")
                            }
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Export", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }

                        Button(
                            enabled = !state.isBuilding,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = { vm.buildAndInstallDebugApk() },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentEmerald)
                        ) {
                            if (state.isBuilding) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("Build & Run", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (state.activeWorkspaceTab) {
                0 -> AgentTab(state = state, vm = vm)
                1 -> LivePreviewTab(state = state, vm = vm)
                2 -> FeaturesTab(state = state, vm = vm)
                3 -> CodeLogsTab(state = state, vm = vm)
            }
        }
    }
}
