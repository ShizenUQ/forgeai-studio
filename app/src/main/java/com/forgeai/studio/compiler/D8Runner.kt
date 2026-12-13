package com.forgeai.studio.compiler

import com.android.tools.r8.CompilationMode
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import java.io.File

class D8Runner {

    data class D8Result(
        val success: Boolean,
        val classesDexFile: File,
        val logs: String
    )

    fun compileToDex(
        classOutputDir: File,
        androidJar: File,
        dexOutputDir: File,
        releaseMode: Boolean
    ): D8Result {
        if (dexOutputDir.exists()) {
            dexOutputDir.deleteRecursively()
        }
        dexOutputDir.mkdirs()

        val classFiles = classOutputDir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .map { it.toPath() }
            .toList()

        val dexFile = File(dexOutputDir, "classes.dex")
        if (classFiles.isEmpty()) {
            return D8Result(false, dexFile, "No .class files produced by ECJ.")
        }

        return runCatching {
            val command = D8Command.builder()
                .addProgramFiles(classFiles)
                .addLibraryFiles(androidJar.toPath())
                .setMinApiLevel(26)
                .setMode(if (releaseMode) CompilationMode.RELEASE else CompilationMode.DEBUG)
                .setOutput(dexOutputDir.toPath(), OutputMode.DexIndexed)
                .build()
            D8.run(command)
            D8Result(
                success = dexFile.exists() && dexFile.length() > 0,
                classesDexFile = dexFile,
                logs = "D8 compiled ${classFiles.size} class files -> classes.dex (${dexFile.length() / 1024} KB)"
            )
        }.getOrElse { err ->
            D8Result(
                success = false,
                classesDexFile = dexFile,
                logs = "D8 error: ${err.message ?: err.javaClass.simpleName}"
            )
        }
    }
}
