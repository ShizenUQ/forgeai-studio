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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forgeai.studio.data.ProjectHealthSummary
import com.forgeai.studio.data.ProjectTemplate
import com.forgeai.studio.ui.theme.StudioColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(state: StudioUiState, vm: StudioViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val importZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importProjectZip(uri)
    }

    Scaffold(
        containerColor = StudioColors.CanvasBg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ForgeAI Studio", fontWeight = FontWeight.Bold)
                        Text(
                            "On-Device Agentic APK Builder",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextMuted
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioColors.SurfaceCard,
                    titleContentColor = StudioColors.TextPrimary
                ),
                actions = {
                    if (selectedTab == 0) {
                        TextButton(onClick = { importZipLauncher.launch(arrayOf("application/zip", "*/*")) }) {
                            Icon(Icons.Default.FileUpload, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Import ZIP")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = StudioColors.SurfaceCard) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.FolderOpen, contentDescription = "Projects") },
                    label = { Text("Projects") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Key, contentDescription = "Providers") },
                    label = { Text("Providers") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = {
                        selectedTab = 2
                        vm.refreshHealthAndProjects()
                    },
                    icon = { Icon(Icons.Default.HealthAndSafety, contentDescription = "Health") },
                    label = { Text("Health") }
                )
            }
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    containerColor = StudioColors.AccentBlue,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New Project")
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> ProjectsTabContent(
                    state = state,
                    vm = vm,
                    onCreateClicked = { showCreateDialog = true }
                )
                1 -> ProvidersTab(state = state, vm = vm)
                2 -> HealthTab(state = state, vm = vm)
            }
        }
    }

    if (showCreateDialog) {
        CreateProjectDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, pkg, tpl ->
                showCreateDialog = false
                vm.createProject(name, pkg, tpl)
            }
        )
    }
}

@Composable
private fun ProjectsTabContent(
    state: StudioUiState,
    vm: StudioViewModel,
    onCreateClicked: () -> Unit
) {
    var pendingExportProjectId by remember { mutableStateOf<String?>(null) }
    val exportZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val id = pendingExportProjectId
        if (uri != null && id != null) vm.exportProjectZip(id, uri)
        pendingExportProjectId = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Immediate non-crashing Toolchain Readiness Warning Banner
        if (state.toolchainStatus != null && !state.toolchainStatus.allReady) {
            Surface(
                color = StudioColors.AccentAmber.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, StudioColors.AccentAmber.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = StudioColors.AccentAmber)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "On-device SDK toolchain incomplete (android.jar or libaapt2.so missing). Open Health tab for details.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextPrimary
                    )
                }
            }
        }

        if (state.projects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Build,
                        contentDescription = null,
                        tint = StudioColors.AccentBlue,
                        modifier = Modifier.height(48.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("No Projects Yet", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Create a Material Android App, 2D Canvas Game, or WebGL/HTML5 Shell to start building with the AI agent.",
                        color = StudioColors.TextMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onCreateClicked,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Create First Project")
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.projects, key = { it.project.id }) { summary ->
                    ProjectCard(
                        summary = summary,
                        onOpen = { vm.openProject(summary.project) },
                        onDuplicate = { vm.duplicateProject(summary.project.id) },
                        onExportZip = {
                            pendingExportProjectId = summary.project.id
                            exportZipLauncher.launch("${summary.project.name.replace(' ', '_')}.zip")
                        },
                        onDelete = { vm.deleteProject(summary.project.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    summary: ProjectHealthSummary,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onExportZip: () -> Unit,
    onDelete: () -> Unit
) {
    val p = summary.project
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioColors.SurfaceCard),
        border = BorderStroke(1.dp, StudioColors.BorderHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(p.packageId, style = MaterialTheme.typography.labelMedium, color = StudioColors.TextMuted)
                }
                val errorText = if (summary.errorCount > 0) "${summary.errorCount} Errors" else "Ready"
                val errorColor = if (summary.errorCount > 0) StudioColors.AccentRed else StudioColors.AccentEmerald
                Surface(
                    color = errorColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, errorColor.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = errorText,
                        color = errorColor,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = StudioColors.AccentBlue.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = "${p.template.displayName} · ${p.template.badge}",
                        color = StudioColors.AccentBlue,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = StudioColors.SurfaceElevated,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = "Build: ${p.lastBuildStatus.name.replace('_', ' ')}",
                        color = StudioColors.TextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpen,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentBlue)
                ) {
                    Text("Open Workspace")
                }
                Row {
                    IconButton(onClick = onDuplicate) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", tint = StudioColors.TextMuted)
                    }
                    IconButton(onClick = onExportZip) {
                        Icon(Icons.Default.FileDownload, contentDescription = "Export ZIP", tint = StudioColors.TextMuted)
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StudioColors.AccentRed)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, ProjectTemplate) -> Unit
) {
    var name by remember { mutableStateOf("My Forge Game") }
    var packageId by remember { mutableStateOf("com.forgeai.mygame") }
    var selectedTemplate by remember { mutableStateOf(ProjectTemplate.CANVAS_2D_GAME) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.SurfaceCard,
        title = { Text("Create New Project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = packageId,
                    onValueChange = { packageId = it },
                    label = { Text("Package ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Starter Template", style = MaterialTheme.typography.labelLarge)
                ProjectTemplate.entries.forEach { tpl ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = selectedTemplate == tpl,
                            onClick = { selectedTemplate = tpl }
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text("${tpl.displayName} (${tpl.badge})", fontWeight = FontWeight.SemiBold)
                            Text(tpl.description, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextMuted)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(name, packageId, selectedTemplate) }) {
                Text("Create")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
