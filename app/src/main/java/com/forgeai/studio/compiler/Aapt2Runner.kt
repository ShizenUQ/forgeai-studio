package com.forgeai.studio.compiler

import android.content.Context
import java.io.File

class Aapt2Runner(private val context: Context) {

    data class Aapt2LinkOutput(
        val success: Boolean,
        val resourcesApFile: File,
        val rJavaDir: File,
        val logs: String
    )

    private fun locateAapt2(): File {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libaapt2.so")
        check(binary.exists() && binary.canExecute()) {
            "libaapt2.so missing or not executable in ${context.applicationInfo.nativeLibraryDir}. Build APK via GitHub Actions."
        }
        return binary
    }

    fun compileResourcesIncremental(
        resDir: File,
        flatCacheDir: File,
        logs: StringBuilder
    ): Pair<Boolean, List<File>> {
        val aapt2 = locateAapt2()
        flatCacheDir.mkdirs()

        if (!resDir.exists()) return true to emptyList()

        val resourceFiles = resDir.walkTopDown()
            .filter { it.isFile }
            .toList()

        val flatFiles = mutableListOf<File>()
        val filesToCompile = mutableListOf<File>()

        for (resFile in resourceFiles) {
            val parentName = resFile.parentFile?.name ?: continue
            val expectedFlatName = if (parentName.startsWith("values")) {
                "${parentName}_${resFile.nameWithoutExtension}.arsc.flat"
            } else {
                "${parentName}_${resFile.name}.flat"
            }
            val expectedFlat = File(flatCacheDir, expectedFlatName)
            if (expectedFlat.exists() && expectedFlat.lastModified() >= resFile.lastModified()) {
                flatFiles.add(expectedFlat)
            } else {
                filesToCompile.add(resFile)
            }
        }

        if (filesToCompile.isNotEmpty()) {
            val cmd = mutableListOf(aapt2.absolutePath, "compile", "-o", flatCacheDir.absolutePath)
            filesToCompile.forEach { cmd.add(it.absolutePath) }

            val (exitCode, output) = runProcess(cmd)
            if (output.isNotBlank()) logs.appendLine(output)
            if (exitCode != 0) {
                return false to emptyList()
            }
        }

        val allFlats = flatCacheDir.listFiles { f -> f.isFile && f.name.endsWith(".flat") }?.toList().orEmpty()
        return true to allFlats
    }

    fun linkResources(
        manifestFile: File,
        androidJar: File,
        flatFiles: List<File>,
        outApFile: File,
        rJavaOutDir: File,
        assetsDir: File?,
        logs: StringBuilder
    ): Aapt2LinkOutput {
        val aapt2 = locateAapt2()
        outApFile.parentFile?.mkdirs()
        rJavaOutDir.mkdirs()

        val cmd = mutableListOf(
            aapt2.absolutePath, "link",
            "--auto-add-overlay",
            "-I", androidJar.absolutePath,
            "--manifest", manifestFile.absolutePath,
            "--java", rJavaOutDir.absolutePath,
            "-o", outApFile.absolutePath,
            "--min-sdk-version", "26",
            "--target-sdk-version", "34",
            "--version-code", "1",
            "--version-name", "1.0"
        )
        if (assetsDir != null && assetsDir.exists()) {
            cmd.add("-A")
            cmd.add(assetsDir.absolutePath)
        }
        flatFiles.forEach { cmd.add(it.absolutePath) }

        val (exitCode, output) = runProcess(cmd)
        if (output.isNotBlank()) logs.appendLine(output)
        return Aapt2LinkOutput(
            success = exitCode == 0 && outApFile.exists(),
            resourcesApFile = outApFile,
            rJavaDir = rJavaOutDir,
            logs = output
        )
    }

    private fun runProcess(command: List<String>): Pair<Int, String> {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        return exitCode to output
    }
}
