package com.forgeai.studio.compiler

import android.content.Context
import com.forgeai.studio.data.BuildResult
import com.forgeai.studio.data.ProjectMetadata
import com.forgeai.studio.data.ProjectRepository
import java.io.File

class OnDeviceCompiler(
    private val context: Context,
    private val repository: ProjectRepository
) {
    private val aapt2 = Aapt2Runner(context)
    private val ecj = EcjRunner()
    private val d8 = D8Runner()
    private val packager = ApkPackagerAndSigner(context)

    fun ensureSdkExtracted(): File {
        val sdkDir = File(context.filesDir, "sdk").apply { mkdirs() }
        val androidJar = File(sdkDir, "android.jar")
        if (!androidJar.exists() || androidJar.length() < 1024) {
            context.assets.open("sdk/android.jar").use { input ->
                androidJar.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        return androidJar
    }

    /**
     * Fast Sandbox DEX Hot-Reload (~1-2.5s):
     * Runs incremental AAPT2 + ECJ + D8 (skipping APK zipping and signing),
     * injecting AiDebugBridge for automatic runtime crash capture.
     */
    fun compileFastSandboxDex(project: ProjectMetadata): BuildResult {
        return runPipeline(project, fullApk = false, releaseExport = false)
    }

    /**
     * Full Debug or Release Signed APK build (aapt2 -> ecj -> d8 -> 4-byte align -> apksig v1/v2/v3).
     * Debug builds include AiDebugBridge; Release exports strip it completely.
     */
    fun compileFullApk(project: ProjectMetadata, releaseExport: Boolean): BuildResult {
        return runPipeline(project, fullApk = true, releaseExport = releaseExport)
    }

    private fun runPipeline(
        project: ProjectMetadata,
        fullApk: Boolean,
        releaseExport: Boolean
    ): BuildResult {
        val startMs = System.currentTimeMillis()
        val logs = StringBuilder()
        val projectRoot = repository.projectDir(project.id)
        val buildWorkDir = File(repository.buildsRoot, project.id).apply { mkdirs() }

        return runCatching {
            val androidJar = ensureSdkExtracted()
            val resDir = File(projectRoot, "app/src/main/res")
            val manifestFile = File(projectRoot, "app/src/main/AndroidManifest.xml")
            val assetsDir = File(projectRoot, "app/src/main/assets")

            val flatCache = File(buildWorkDir, "flat_cache")
            val apFile = File(buildWorkDir, "resources.ap_")
            val rJavaDir = File(buildWorkDir, "gen")
            val classesDir = File(buildWorkDir, "classes")
            val dexDir = File(buildWorkDir, "dex")

            // Step A: AAPT2 compile (incremental)
            val (compileOk, flatFiles) = aapt2.compileResourcesIncremental(resDir, flatCache, logs)
            if (!compileOk) {
                val report = CompilerErrorNormalizer.normalize(logs.toString(), "aapt2-compile", projectRoot)
                return BuildResult(
                    success = false,
                    mode = if (fullApk) "FULL_APK" else "SANDBOX_DEX",
                    durationMs = System.currentTimeMillis() - startMs,
                    rawLogs = logs.toString(),
                    errorReport = report
                )
            }

            // Step B: AAPT2 link
            val linkOut = aapt2.linkResources(
                manifestFile = manifestFile,
                androidJar = androidJar,
                flatFiles = flatFiles,
                outApFile = apFile,
                rJavaOutDir = rJavaDir,
                assetsDir = assetsDir,
                logs = logs
            )
            if (!linkOut.success) {
                val report = CompilerErrorNormalizer.normalize(logs.toString(), "aapt2-link", projectRoot)
                return BuildResult(
                    success = false,
                    mode = if (fullApk) "FULL_APK" else "SANDBOX_DEX",
                    durationMs = System.currentTimeMillis() - startMs,
                    rawLogs = logs.toString(),
                    errorReport = report
                )
            }

            // Step C: Collect Java sources + R.java + optional AiDebugBridge injection
            val javaDir = File(projectRoot, "app/src/main/java")
            val javaFiles = mutableListOf<File>()
            if (javaDir.exists()) {
                javaFiles.addAll(javaDir.walkTopDown().filter { it.isFile && it.extension == "java" })
            }
            javaFiles.addAll(rJavaDir.walkTopDown().filter { it.isFile && it.extension == "java" })

            val bridgeTempDir = File(buildWorkDir, "bridge_gen")
            if (!releaseExport) {
                bridgeTempDir.mkdirs()
                val pkgDir = File(bridgeTempDir, project.packageId.replace('.', '/')).apply { mkdirs() }
                val bridgeFile = File(pkgDir, "AiDebugBridge.java")
                val crashPath = repository.crashFileFor(project.id).absolutePath
                bridgeFile.writeText(repository.createAiDebugBridgeSource(project.packageId, crashPath))
                javaFiles.add(bridgeFile)
            } else {
                bridgeTempDir.deleteRecursively()
            }

            val ecjResult = ecj.compile(javaFiles, androidJar, classesDir)
            if (ecjResult.outputLogs.isNotBlank()) logs.appendLine(ecjResult.outputLogs)
            if (!ecjResult.success) {
                val report = CompilerErrorNormalizer.normalize(ecjResult.outputLogs, "ecj", projectRoot)
                return BuildResult(
                    success = false,
                    mode = if (fullApk) "FULL_APK" else "SANDBOX_DEX",
                    durationMs = System.currentTimeMillis() - startMs,
                    rawLogs = logs.toString(),
                    errorReport = report
                )
            }

            // Step D: D8 DEX compilation
            val d8Result = d8.compileToDex(classesDir, androidJar, dexDir, releaseMode = releaseExport)
            logs.appendLine(d8Result.logs)
            if (!d8Result.success) {
                val report = CompilerErrorNormalizer.normalize(d8Result.logs, "d8", projectRoot)
                return BuildResult(
                    success = false,
                    mode = if (fullApk) "FULL_APK" else "SANDBOX_DEX",
                    durationMs = System.currentTimeMillis() - startMs,
                    rawLogs = logs.toString(),
                    errorReport = report
                )
            }

            if (!fullApk) {
                return BuildResult(
                    success = true,
                    mode = "SANDBOX_DEX",
                    durationMs = System.currentTimeMillis() - startMs,
                    dexPath = d8Result.classesDexFile.absolutePath,
                    resourcesApPath = apFile.absolutePath,
                    rawLogs = logs.toString()
                )
            }

            // Step E & F: Package 4-byte aligned APK + Sign v1/v2/v3
            val safeName = project.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "app" }
            val outDir = if (releaseExport) repository.exportsRoot else buildWorkDir
            val suffix = if (releaseExport) "release-signed.apk" else "debug-signed.apk"
            val apkOut = File(outDir, "${safeName}_$suffix")

            val (signOk, signMsg) = packager.packageAndSignApk(
                resourcesApFile = apFile,
                classesDexFile = d8Result.classesDexFile,
                assetsDir = assetsDir,
                outputApkFile = apkOut,
                isRelease = releaseExport
            )
            logs.appendLine(signMsg)

            if (!signOk) {
                val report = CompilerErrorNormalizer.normalize(signMsg, "apksig", projectRoot)
                return BuildResult(
                    success = false,
                    mode = "FULL_APK",
                    durationMs = System.currentTimeMillis() - startMs,
                    rawLogs = logs.toString(),
                    errorReport = report
                )
            }

            BuildResult(
                success = true,
                mode = if (releaseExport) "RELEASE_APK" else "DEBUG_APK",
                durationMs = System.currentTimeMillis() - startMs,
                dexPath = d8Result.classesDexFile.absolutePath,
                resourcesApPath = apFile.absolutePath,
                apkPath = apkOut.absolutePath,
                rawLogs = logs.toString()
            )
        }.getOrElse { err ->
            val msg = err.message ?: err.javaClass.simpleName
            logs.appendLine("Compiler exception: $msg")
            val report = CompilerErrorNormalizer.normalize(msg, "compiler-pipeline", projectRoot)
            BuildResult(
                success = false,
                mode = if (fullApk) "FULL_APK" else "SANDBOX_DEX",
                durationMs = System.currentTimeMillis() - startMs,
                rawLogs = logs.toString(),
                errorReport = report
            )
        }
    }
}
