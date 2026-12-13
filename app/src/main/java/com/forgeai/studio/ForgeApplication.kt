package com.forgeai.studio

import android.app.Application
import com.forgeai.studio.analyzer.BlueprintAnalyzer
import com.forgeai.studio.analyzer.ToolchainVerifier
import com.forgeai.studio.compiler.CompilerClient
import com.forgeai.studio.data.ProjectRepository
import com.forgeai.studio.data.SecureKeyStore

class ForgeApplication : Application() {

    lateinit var repository: ProjectRepository
        private set
    lateinit var keyStore: SecureKeyStore
        private set
    lateinit var blueprintAnalyzer: BlueprintAnalyzer
        private set
    lateinit var toolchainVerifier: ToolchainVerifier
        private set
    lateinit var compilerClient: CompilerClient
        private set

    override fun onCreate() {
        super.onCreate()
        repository = ProjectRepository(this)
        keyStore = SecureKeyStore(this)
        blueprintAnalyzer = BlueprintAnalyzer(repository)
        toolchainVerifier = ToolchainVerifier(this)
        compilerClient = CompilerClient(this)
    }
}
