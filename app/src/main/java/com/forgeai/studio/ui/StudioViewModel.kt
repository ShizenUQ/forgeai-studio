package com.forgeai.studio.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.forgeai.studio.ForgeApplication
import com.forgeai.studio.agent.AgentOrchestrator
import com.forgeai.studio.agent.AgentToolRegistry
import com.forgeai.studio.agent.ProviderModelsFetcher
import com.forgeai.studio.agent.RateLimitPacer
import com.forgeai.studio.analyzer.ChangeKind
import com.forgeai.studio.analyzer.WorkspaceFileWatcher
import com.forgeai.studio.data.AgentMessage
import com.forgeai.studio.data.AiProviderType
import com.forgeai.studio.data.BuildResult
import com.forgeai.studio.data.BuildStatus
import com.forgeai.studio.data.DiscoveredModel
import com.forgeai.studio.data.MessageRole
import com.forgeai.studio.data.ProjectBlueprint
import com.forgeai.studio.data.ProjectFileNode
import com.forgeai.studio.data.ProjectHealthSummary
import com.forgeai.studio.data.ProjectMetadata
import com.forgeai.studio.data.ProjectTemplate
import com.forgeai.studio.data.ProviderConfig
import com.forgeai.studio.data.RateLimitState
import com.forgeai.studio.data.RuntimeCrashReport
import com.forgeai.studio.data.TokenUsageStats
import com.forgeai.studio.data.ToolchainStatus
import com.forgeai.studio.sandbox.SandboxPreviewController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class StudioUiState(
    val projects: List<ProjectHealthSummary> = emptyList(),
    val activeProject: ProjectMetadata? = null,
    val activeWorkspaceTab: Int = 0,
    val liveSyncEnabled: Boolean = true,
    val safeAutoFixEnabled: Boolean = true,
    val isBuilding: Boolean = false,
    val lastBuildResult: BuildResult? = null,
    val consoleLogs: String = "ForgeAI Studio ready.\n",
    val previewDexPath: String? = null,
    val previewResourcesApPath: String? = null,
    val previewReloadToken: Long = 0L,
    val activePreviewScreen: String = "activity_main",
    val tapToInspectEnabled: Boolean = false,
    val sandboxCrash: RuntimeCrashReport? = null,
    val blueprint: ProjectBlueprint? = null,
    val projectFiles: List<ProjectFileNode> = emptyList(),
    val selectedFilePath: String? = null,
    val selectedFileContent: String = "",
    val chatMessages: List<AgentMessage> = emptyList(),
    val agentInputDraft: String = "",
    val isAgentBusy: Boolean = false,
    val activeToolStatus: String? = null,
    val providerConfig: ProviderConfig = ProviderConfig(),
    val apiKeyInputs: Map<AiProviderType, String> = emptyMap(),
    val discoveredModels: Map<AiProviderType, List<DiscoveredModel>> = emptyMap(),
    val isFetchingModels: Boolean = false,
    val modelFetchStatus: String? = null,
    val tokenUsage: TokenUsageStats = TokenUsageStats(),
    val rateLimitState: RateLimitState = RateLimitState(),
    val toolchainStatus: ToolchainStatus? = null,
    val networkOnline: Boolean = true,
    val toastMessage: String? = null
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ForgeApplication
    private val repo = app.repository
    private val keyStore = app.keyStore
    private val analyzer = app.blueprintAnalyzer
    private val verifier = app.toolchainVerifier
    private val compilerClient = app.compilerClient
    private val modelsFetcher = ProviderModelsFetcher()
    private val pacer = RateLimitPacer()
    private val fileWatcher = WorkspaceFileWatcher(viewModelScope)

    var previewController: SandboxPreviewController? = null

    private val toolRegistry = AgentToolRegistry(
        context = app,
        repository = repo,
        analyzer = analyzer,
        compilerClient = compilerClient,
        fileWatcher = fileWatcher,
        previewControllerProvider = { previewController }
    )
    private val orchestrator = AgentOrchestrator(repo, keyStore, toolRegistry, pacer)

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    init {
        loadInitialState()
        observePacer()
        observeWorkspaceChanges()
    }

    private fun loadInitialState() {
        viewModelScope.launch(Dispatchers.IO) {
            val config = keyStore.getConfig()
            val keys = AiProviderType.entries.associateWith { keyStore.getApiKey(it) }
            val models = AiProviderType.entries.associateWith { keyStore.getDiscoveredModels(it) }
            val usage = keyStore.getUsageStats()
            val toolchain = verifier.verify()
            val online = checkNetworkOnline()
            _uiState.update {
                it.copy(
                    providerConfig = config,
                    apiKeyInputs = keys,
                    discoveredModels = models,
                    tokenUsage = usage,
                    toolchainStatus = toolchain,
                    networkOnline = online
                )
            }
            refreshProjects()
        }
    }

    private fun observePacer() {
        viewModelScope.launch {
            pacer.state.collect { rl ->
                _uiState.update { it.copy(rateLimitState = rl) }
            }
        }
    }

    private fun observeWorkspaceChanges() {
        viewModelScope.launch {
            fileWatcher.events.collect { ev ->
                val active = _uiState.value.activeProject ?: return@collect
                if (active.id != ev.projectId) return@collect

                refreshActiveProjectArtifacts(active.id)

                if (_uiState.value.liveSyncEnabled) {
                    when (ev.changeKind) {
                        ChangeKind.WEB_ASSET, ChangeKind.XML_OR_RESOURCE -> {
                            _uiState.update { it.copy(previewReloadToken = System.currentTimeMillis()) }
                        }
                        ChangeKind.JAVA_CODE, ChangeKind.MANIFEST_OR_OTHER -> {
                            runFastPreviewBuild(active.id, autoTrigger = true)
                        }
                    }
                }
            }
        }
    }

    fun refreshHealthAndProjects() {
        viewModelScope.launch(Dispatchers.IO) {
            val toolchain = verifier.verify()
            val online = checkNetworkOnline()
            _uiState.update { it.copy(toolchainStatus = toolchain, networkOnline = online) }
            refreshProjects()
        }
    }

    private suspend fun refreshProjects() = withContext(Dispatchers.IO) {
        val list = repo.listProjects().map { meta ->
            val bp = analyzer.analyze(meta.id)
            val errCount = bp.issues.count { it.severity == com.forgeai.studio.data.IssueSeverity.ERROR }
            val warnCount = bp.issues.count { it.severity == com.forgeai.studio.data.IssueSeverity.WARNING }
            ProjectHealthSummary(
                project = meta,
                errorCount = errCount,
                warningCount = warnCount,
                issues = bp.issues,
                lastCrash = repo.readLatestCrash(meta.id)
            )
        }
        _uiState.update { it.copy(projects = list) }
    }

    fun createProject(name: String, packageId: String, template: ProjectTemplate) {
        viewModelScope.launch(Dispatchers.IO) {
            val created = repo.createProject(name, packageId, template)
            refreshProjects()
            openProject(created)
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.duplicateProject(projectId)
            refreshProjects()
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteProject(projectId)
            refreshProjects()
        }
    }

    fun exportProjectZip(projectId: String, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = repo.exportProjectZip(projectId, uri)
            showToast(if (ok) "Exported project ZIP." else "Failed to export ZIP.")
        }
    }

    fun importProjectZip(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val meta = repo.importProjectZip(uri)
            refreshProjects()
            if (meta != null) {
                showToast("Imported '${meta.name}'.")
            } else {
                showToast("ZIP import failed.")
            }
        }
    }

    fun openProject(project: ProjectMetadata, autoFixPrompt: String? = null) {
        orchestrator.clearHistory()
        val root = repo.projectDir(project.id)
        fileWatcher.watchProject(project.id, root)
        viewModelScope.launch(Dispatchers.IO) {
            val files = repo.listFiles(project.id)
            val firstFile = files.firstOrNull { !it.isDirectory && it.relativePath.endsWith(".java") }
                ?: files.firstOrNull { !it.isDirectory }
            val content = firstFile?.let { repo.readFile(project.id, it.relativePath) }.orEmpty()
            val bp = analyzer.analyze(project.id)
            val firstScreen = bp.screens.firstOrNull()?.layoutName ?: "activity_main"
            val crash = repo.readLatestCrash(project.id)

            _uiState.update {
                it.copy(
                    activeProject = project,
                    activeWorkspaceTab = if (autoFixPrompt != null) 0 else 1,
                    projectFiles = files,
                    selectedFilePath = firstFile?.relativePath,
                    selectedFileContent = content,
                    blueprint = bp,
                    activePreviewScreen = firstScreen,
                    sandboxCrash = crash,
                    chatMessages = listOf(
                        AgentMessage(
                            id = UUID.randomUUID().toString(),
                            role = MessageRole.SYSTEM,
                            content = "Workspace loaded for ${project.name} (${project.template.displayName}). Live Blueprint & Pre-Turn Checkpoints are active.",
                            timestampMs = System.currentTimeMillis()
                        )
                    ),
                    previewReloadToken = System.currentTimeMillis()
                )
            }
            if (autoFixPrompt != null) {
                sendAgentPrompt(autoFixPrompt, isAutoFix = true)
            }
        }
    }

    fun closeProject() {
        fileWatcher.stopWatching()
        _uiState.update { it.copy(activeProject = null, previewDexPath = null, previewResourcesApPath = null) }
        refreshHealthAndProjects()
    }

    fun setWorkspaceTab(index: Int) {
        _uiState.update { it.copy(activeWorkspaceTab = index) }
    }

    fun toggleLiveSync(enabled: Boolean) {
        _uiState.update { it.copy(liveSyncEnabled = enabled) }
    }

    fun toggleSafeAutoFix(enabled: Boolean) {
        _uiState.update { it.copy(safeAutoFixEnabled = enabled) }
    }

    fun toggleTapToInspect(enabled: Boolean) {
        _uiState.update { it.copy(tapToInspectEnabled = enabled) }
    }

    fun selectPreviewScreen(layoutName: String) {
        _uiState.update {
            it.copy(
                activePreviewScreen = layoutName,
                previewReloadToken = System.currentTimeMillis()
            )
        }
    }

    fun jumpToPreviewScreen(layoutName: String) {
        _uiState.update {
            it.copy(
                activePreviewScreen = layoutName,
                activeWorkspaceTab = 1,
                previewReloadToken = System.currentTimeMillis()
            )
        }
    }

    fun prefillAgentEditForWidget(file: String, widgetId: String, widgetType: String) {
        val draft = "Edit $widgetType#$widgetId in $file: "
        _uiState.update {
            it.copy(
                agentInputDraft = draft,
                activeWorkspaceTab = 0,
                tapToInspectEnabled = false
            )
        }
    }

    fun updateAgentInputDraft(text: String) {
        _uiState.update { it.copy(agentInputDraft = text) }
    }

    fun selectCodeFile(relativePath: String) {
        val active = _uiState.value.activeProject ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val content = repo.readFile(active.id, relativePath)
            _uiState.update { it.copy(selectedFilePath = relativePath, selectedFileContent = content) }
        }
    }

    fun saveEditedCodeFile(relativePath: String, newContent: String) {
        val active = _uiState.value.activeProject ?: return
        viewModelScope.launch(Dispatchers.IO) {
            repo.writeFile(active.id, relativePath, newContent)
            _uiState.update { it.copy(selectedFileContent = newContent) }
            fileWatcher.notifyManualEdit(active.id, relativePath)
            showToast("Saved ${relativePath.substringAfterLast('/')}")
        }
    }

    fun sendAgentPrompt(promptText: String, isAutoFix: Boolean = false) {
        val active = _uiState.value.activeProject ?: return
        val trimmed = promptText.trim()
        if (trimmed.isEmpty() || _uiState.value.isAgentBusy) return

        val userMsg = AgentMessage(
            id = UUID.randomUUID().toString(),
            role = MessageRole.USER,
            content = trimmed,
            timestampMs = System.currentTimeMillis()
        )
        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + userMsg,
                agentInputDraft = if (isAutoFix) it.agentInputDraft else "",
                isAgentBusy = true,
                activeToolStatus = "Creating checkpoint & planning..."
            )
        }

        viewModelScope.launch {
            val reply = runCatching {
                orchestrator.runAgentTurn(
                    projectId = active.id,
                    userPrompt = trimmed,
                    isAutoFixTurn = isAutoFix,
                    safeAutoFixEnabled = _uiState.value.safeAutoFixEnabled,
                    onToolProgress = { tc ->
                        _uiState.update { it.copy(activeToolStatus = "${tc.toolName}: ${tc.summary}") }
                    }
                )
            }.getOrElse { err ->
                AgentMessage(
                    id = UUID.randomUUID().toString(),
                    role = MessageRole.ASSISTANT,
                    content = "Agent error: ${err.message ?: err.javaClass.simpleName}",
                    timestampMs = System.currentTimeMillis()
                )
            }

            refreshActiveProjectArtifacts(active.id)
            val usage = keyStore.getUsageStats()
            _uiState.update {
                it.copy(
                    chatMessages = it.chatMessages + reply,
                    isAgentBusy = false,
                    activeToolStatus = null,
                    tokenUsage = usage
                )
            }
        }
    }

    fun rollbackToCheckpoint(checkpointId: String) {
        val active = _uiState.value.activeProject ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = repo.restoreCheckpoint(active.id, checkpointId)
            refreshActiveProjectArtifacts(active.id)
            _uiState.update {
                it.copy(
                    previewReloadToken = System.currentTimeMillis(),
                    toastMessage = if (ok) "Rolled back workspace to pre-turn checkpoint." else "Checkpoint not found."
                )
            }
        }
    }

    fun runFastPreviewBuild(projectId: String, autoTrigger: Boolean = false) {
        if (_uiState.value.isBuilding) return
        _uiState.update { it.copy(isBuilding = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val res = compilerClient.runBuild(projectId, fullApk = false, releaseExport = false)
            appendConsoleLog("--- Sandbox DEX Build (${res.durationMs}ms) ---\n${res.rawLogs}")
            if (res.success) {
                repo.clearCrash(projectId)
                repo.getProject(projectId)?.let { meta ->
                    repo.saveMetadata(meta.copy(lastBuildStatus = BuildStatus.PREVIEW_READY, lastBuildTimestampMs = System.currentTimeMillis()))
                }
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        lastBuildResult = res,
                        previewDexPath = res.dexPath,
                        previewResourcesApPath = res.resourcesApPath,
                        previewReloadToken = System.currentTimeMillis(),
                        sandboxCrash = null
                    )
                }
            } else {
                _uiState.update { it.copy(isBuilding = false, lastBuildResult = res) }
                if (_uiState.value.safeAutoFixEnabled && !autoTrigger && !_uiState.value.isAgentBusy) {
                    val errSummary = res.errorReport?.summaryText ?: res.rawLogs.take(600)
                    sendAgentPrompt("Fix these build errors safely:\n$errSummary", isAutoFix = true)
                }
            }
        }
    }

    fun buildAndInstallDebugApk() {
        val active = _uiState.value.activeProject ?: return
        if (_uiState.value.isBuilding) return
        _uiState.update { it.copy(isBuilding = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val res = compilerClient.runBuild(active.id, fullApk = true, releaseExport = false)
            appendConsoleLog("--- Full Debug APK Build (${res.durationMs}ms) ---\n${res.rawLogs}")
            if (res.success && res.apkPath != null) {
                repo.saveMetadata(
                    active.copy(
                        lastBuildStatus = BuildStatus.APK_READY,
                        lastBuildTimestampMs = System.currentTimeMillis(),
                        lastApkPath = res.apkPath
                    )
                )
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        lastBuildResult = res,
                        previewDexPath = res.dexPath,
                        previewResourcesApPath = res.resourcesApPath
                    )
                }
                withContext(Dispatchers.Main) {
                    launchApkInstaller(File(res.apkPath))
                }
            } else {
                _uiState.update { it.copy(isBuilding = false, lastBuildResult = res) }
                if (_uiState.value.safeAutoFixEnabled && !_uiState.value.isAgentBusy) {
                    val errSummary = res.errorReport?.summaryText ?: res.rawLogs.take(600)
                    sendAgentPrompt("Fix APK compilation failure:\n$errSummary", isAutoFix = true)
                } else {
                    showToast("APK build failed. Check Code & Logs.")
                }
            }
        }
    }

    fun exportSignedReleaseApk(outUri: Uri) {
        val active = _uiState.value.activeProject ?: return
        if (_uiState.value.isBuilding) return
        _uiState.update { it.copy(isBuilding = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val res = compilerClient.runBuild(active.id, fullApk = true, releaseExport = true)
            appendConsoleLog("--- Release APK Export (AiDebugBridge stripped) ---\n${res.rawLogs}")
            if (res.success && res.apkPath != null) {
                val apkFile = File(res.apkPath)
                val copied = runCatching {
                    app.contentResolver.openOutputStream(outUri)?.use { os ->
                        apkFile.inputStream().use { it.copyTo(os) }
                    }
                    true
                }.getOrDefault(false)
                _uiState.update { it.copy(isBuilding = false, lastBuildResult = res) }
                showToast(if (copied) "Exported v1/v2/v3 signed Release APK!" else "Failed to write exported APK.")
            } else {
                _uiState.update { it.copy(isBuilding = false, lastBuildResult = res) }
                showToast("Release APK build failed.")
            }
        }
    }

    fun onSandboxRuntimeCrash(report: RuntimeCrashReport) {
        _uiState.update { it.copy(sandboxCrash = report) }
        appendConsoleLog("RUNTIME CRASH: ${report.exceptionClass}: ${report.message} at ${report.file}:${report.line}\n")
    }

    fun autoFixSandboxCrash(report: RuntimeCrashReport) {
        _uiState.update { it.copy(activeWorkspaceTab = 0) }
        sendAgentPrompt(
            "Fix this runtime crash in the sandbox:\n${report.exceptionClass}: ${report.message}\nLocation: ${report.file}:${report.line}\nStack:\n${report.stackTrace.take(800)}",
            isAutoFix = true
        )
    }

    // --- Providers & Free-Tier Model Management ---

    fun selectProvider(provider: AiProviderType) {
        val updated = _uiState.value.providerConfig.copy(activeProvider = provider)
        keyStore.saveConfig(updated)
        _uiState.update { it.copy(providerConfig = updated, modelFetchStatus = null) }
    }

    fun updateApiKeyInput(provider: AiProviderType, value: String) {
        val next = _uiState.value.apiKeyInputs.toMutableMap().apply { put(provider, value) }
        _uiState.update { it.copy(apiKeyInputs = next) }
    }

    fun saveAndFetchModels(provider: AiProviderType) {
        val key = _uiState.value.apiKeyInputs[provider].orEmpty().trim()
        keyStore.saveApiKey(provider, key)
        if (key.isBlank() && provider != AiProviderType.OPENROUTER) {
            _uiState.update { it.copy(modelFetchStatus = "Enter an API key first.") }
            return
        }
        _uiState.update { it.copy(isFetchingModels = true, modelFetchStatus = "Fetching live models from ${provider.displayName}...") }

        viewModelScope.launch {
            val baseUrl = _uiState.value.providerConfig.customBaseUrl
            val result = modelsFetcher.fetchModels(provider, key, baseUrl)
            result.onSuccess { res ->
                keyStore.saveDiscoveredModels(provider, res.models)
                val updatedMap = _uiState.value.discoveredModels.toMutableMap().apply { put(provider, res.models) }
                val curCfg = _uiState.value.providerConfig
                val nextCfg = curCfg.copy(
                    activeProvider = provider,
                    primaryModelId = res.recommendedPrimaryId ?: curCfg.primaryModelId,
                    fastModelId = res.recommendedFastId ?: curCfg.fastModelId,
                    freeTierPacerEnabled = provider == AiProviderType.GEMINI || curCfg.freeTierPacerEnabled,
                    maxRpm = if (provider == AiProviderType.GEMINI) res.recommendedRpm else curCfg.maxRpm
                )
                keyStore.saveConfig(nextCfg)
                _uiState.update {
                    it.copy(
                        discoveredModels = updatedMap,
                        providerConfig = nextCfg,
                        isFetchingModels = false,
                        modelFetchStatus = res.note
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isFetchingModels = false,
                        modelFetchStatus = "Fetch failed: ${err.message}"
                    )
                }
            }
        }
    }

    fun updateProviderConfig(transform: (ProviderConfig) -> ProviderConfig) {
        val updated = transform(_uiState.value.providerConfig)
        keyStore.saveConfig(updated)
        _uiState.update { it.copy(providerConfig = updated) }
    }

    fun resetTokenStats() {
        keyStore.resetUsageStats()
        _uiState.update { it.copy(tokenUsage = TokenUsageStats()) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private suspend fun refreshActiveProjectArtifacts(projectId: String) = withContext(Dispatchers.IO) {
        val files = repo.listFiles(projectId)
        val bp = analyzer.analyze(projectId)
        val selected = _uiState.value.selectedFilePath
        val selectedText = if (selected != null) repo.readFile(projectId, selected) else ""
        _uiState.update {
            it.copy(
                projectFiles = files,
                blueprint = bp,
                selectedFileContent = selectedText
            )
        }
    }

    private fun appendConsoleLog(text: String) {
        _uiState.update {
            val next = (it.consoleLogs + "\n" + text).takeLast(24_000)
            it.copy(consoleLogs = next)
        }
    }

    private fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }

    private fun launchApkInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { app.startActivity(intent) }.onFailure {
            showToast("APK ready at ${apkFile.name}, but system installer could not be opened.")
        }
    }

    private fun checkNetworkOnline(): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
