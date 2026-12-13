package com.forgeai.studio.compiler

import org.eclipse.jdt.internal.compiler.batch.Main
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class EcjRunner {

    data class EcjResult(
        val success: Boolean,
        val outputLogs: String,
        val classOutputDir: File
    )

    fun compile(
        javaFiles: List<File>,
        androidJar: File,
        classOutputDir: File
    ): EcjResult {
        if (classOutputDir.exists()) {
            classOutputDir.deleteRecursively()
        }
        classOutputDir.mkdirs()

        if (javaFiles.isEmpty()) {
            return EcjResult(true, "No Java source files to compile.", classOutputDir)
        }

        val outWriter = StringWriter()
        val errWriter = StringWriter()
        val compiler = Main(
            PrintWriter(outWriter),
            PrintWriter(errWriter),
            false,
            null,
            null
        )

        val args = mutableListOf(
            "-1.8",
            "-nowarn",
            "-proc:none",
            "-encoding", "UTF-8",
            "-classpath", "${androidJar.absolutePath}${java.io.File.pathSeparator}${classOutputDir.absolutePath}",
            "-d", classOutputDir.absolutePath
        )
        javaFiles.forEach { args.add(it.absolutePath) }

        val ok = compiler.compile(args.toTypedArray())
        val combinedLogs = buildString {
            val std = outWriter.toString().trim()
            val err = errWriter.toString().trim()
            if (std.isNotEmpty()) appendLine(std)
            if (err.isNotEmpty()) appendLine(err)
        }.trim()

        return EcjResult(
            success = ok,
            outputLogs = combinedLogs,
            classOutputDir = classOutputDir
        )
    }
}
