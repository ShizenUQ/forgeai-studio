package com.forgeai.studio.data

import android.content.Context
import android.net.Uri
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ProjectRepository(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    val projectsRoot: File
        get() = File(context.filesDir, "projects").apply { mkdirs() }

    val buildsRoot: File
        get() = File(context.filesDir, "builds").apply { mkdirs() }

    val exportsRoot: File
        get() = File(context.filesDir, "exports").apply { mkdirs() }

    val crashesRoot: File
        get() = File(context.filesDir, "crashes").apply { mkdirs() }

    fun projectDir(projectId: String): File = File(projectsRoot, projectId)

    fun listProjects(): List<ProjectMetadata> {
        val dirs = projectsRoot.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val metaFile = File(dir, ".forge/project.json")
            if (!metaFile.exists()) return@mapNotNull null
            runCatching {
                json.decodeFromString<ProjectMetadata>(metaFile.readText())
            }.getOrNull()
        }.sortedByDescending { it.updatedAtMs }
    }

    fun getProject(projectId: String): ProjectMetadata? {
        val metaFile = File(projectDir(projectId), ".forge/project.json")
        if (!metaFile.exists()) return null
        return runCatching { json.decodeFromString<ProjectMetadata>(metaFile.readText()) }.getOrNull()
    }

    fun saveMetadata(meta: ProjectMetadata) {
        val metaDir = File(projectDir(meta.id), ".forge").apply { mkdirs() }
        File(metaDir, "project.json").writeText(json.encodeToString(meta))
    }

    fun createProject(
        name: String,
        packageId: String,
        template: ProjectTemplate
    ): ProjectMetadata {
        val id = "proj_${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val sanitizedPkg = sanitizePackageId(packageId)
        val meta = ProjectMetadata(
            id = id,
            name = name.trim().ifEmpty { "Untitled App" },
            packageId = sanitizedPkg,
            template = template,
            createdAtMs = now,
            updatedAtMs = now
        )
        val root = projectDir(id).apply { mkdirs() }
        val files = ProjectTemplates.generateFiles(template, meta.name, sanitizedPkg)
        files.forEach { (relPath, content) ->
            val target = safeResolve(root, relPath)
            target.parentFile?.mkdirs()
            target.writeText(content)
        }
        saveMetadata(meta)
        return meta
    }

    fun duplicateProject(projectId: String): ProjectMetadata? {
        val original = getProject(projectId) ?: return null
        val newId = "proj_${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val copyMeta = original.copy(
            id = newId,
            name = "${original.name} Copy",
            createdAtMs = now,
            updatedAtMs = now,
            lastBuildStatus = BuildStatus.NEVER_BUILT,
            lastApkPath = null
        )
        val srcDir = projectDir(projectId)
        val dstDir = projectDir(newId)
        srcDir.copyRecursively(dstDir, overwrite = true)
        File(dstDir, ".forge/checkpoints").deleteRecursively()
        saveMetadata(copyMeta)
        return copyMeta
    }

    fun deleteProject(projectId: String): Boolean {
        File(buildsRoot, projectId).deleteRecursively()
        File(crashesRoot, "$projectId.json").delete()
        return projectDir(projectId).deleteRecursively()
    }

    fun listFiles(projectId: String): List<ProjectFileNode> {
        val root = projectDir(projectId)
        if (!root.exists()) return emptyList()
        return root.walkTopDown()
            .filter { file ->
                file != root && !file.relativeTo(root).path.startsWith(".forge")
            }
            .map { file ->
                val rel = file.relativeTo(root).path.replace('\\', '/')
                val lines = if (file.isFile && isTextFile(rel)) {
                    runCatching { file.readLines().size }.getOrDefault(0)
                } else 0
                ProjectFileNode(
                    relativePath = rel,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    lineCount = lines,
                    lastModifiedMs = file.lastModified()
                )
            }
            .sortedWith(compareBy<ProjectFileNode> { !it.isDirectory }.thenBy { it.relativePath })
            .toList()
    }

    fun readFile(projectId: String, relativePath: String): String {
        val target = safeResolve(projectDir(projectId), relativePath)
        return if (target.exists() && target.isFile) target.readText() else ""
    }

    fun writeFile(projectId: String, relativePath: String, content: String) {
        val target = safeResolve(projectDir(projectId), relativePath)
        target.parentFile?.mkdirs()
        target.writeText(content)
        getProject(projectId)?.let { meta ->
            saveMetadata(meta.copy(updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun deleteFile(projectId: String, relativePath: String): Boolean {
        val target = safeResolve(projectDir(projectId), relativePath)
        val deleted = target.delete()
        if (deleted) {
            getProject(projectId)?.let { meta ->
                saveMetadata(meta.copy(updatedAtMs = System.currentTimeMillis()))
            }
        }
        return deleted
    }

    // --- Checkpoint & 1-Tap Rollback Manager ---

    fun createCheckpoint(projectId: String, turnId: String, label: String): CheckpointSnapshot {
        val root = projectDir(projectId)
        val cpId = "cp_${System.currentTimeMillis()}"
        val cpDir = File(root, ".forge/checkpoints/$cpId").apply { mkdirs() }
        var count = 0
        root.walkTopDown()
            .filter { it.isFile && !it.relativeTo(root).path.startsWith(".forge") }
            .forEach { file ->
                val rel = file.relativeTo(root).path
                val dest = File(cpDir, rel)
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
                count++
            }
        val snapshot = CheckpointSnapshot(
            id = cpId,
            turnId = turnId,
            label = label,
            createdAtMs = System.currentTimeMillis(),
            fileCount = count,
            snapshotDirPath = cpDir.absolutePath
        )
        File(cpDir, ".meta.json").writeText(json.encodeToString(snapshot))
        pruneOldCheckpoints(root, maxToKeep = 20)
        return snapshot
    }

    fun restoreCheckpoint(projectId: String, checkpointId: String): Boolean {
        val root = projectDir(projectId)
        val cpDir = File(root, ".forge/checkpoints/$checkpointId")
        if (!cpDir.exists() || !cpDir.isDirectory) return false

        // Remove current non-.forge files and restore snapshot cleanly
        root.listFiles()?.forEach { child ->
            if (child.name != ".forge") {
                child.deleteRecursively()
            }
        }
        cpDir.walkTopDown()
            .filter { it.isFile && it.name != ".meta.json" }
            .forEach { file ->
                val rel = file.relativeTo(cpDir).path
                val dest = File(root, rel)
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
            }
        getProject(projectId)?.let { meta ->
            saveMetadata(meta.copy(updatedAtMs = System.currentTimeMillis()))
        }
        return true
    }

    private fun pruneOldCheckpoints(root: File, maxToKeep: Int) {
        val base = File(root, ".forge/checkpoints")
        val all = base.listFiles { f -> f.isDirectory }?.sortedByDescending { it.name } ?: return
        all.drop(maxToKeep).forEach { it.deleteRecursively() }
    }

    // --- ZIP Export / Import ---

    fun exportProjectZip(projectId: String, outUri: Uri): Boolean {
        val root = projectDir(projectId)
        if (!root.exists()) return false
        return runCatching {
            context.contentResolver.openOutputStream(outUri)?.use { os ->
                ZipOutputStream(BufferedOutputStream(os)).use { zos ->
                    root.walkTopDown()
                        .filter { it.isFile && !it.relativeTo(root).path.startsWith(".forge/checkpoints") }
                        .forEach { file ->
                            val rel = file.relativeTo(root).path.replace('\\', '/')
                            zos.putNextEntry(ZipEntry(rel))
                            FileInputStream(file).use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                }
            }
            true
        }.getOrDefault(false)
    }

    fun importProjectZip(uri: Uri): ProjectMetadata? {
        val tempId = "proj_${UUID.randomUUID().toString().take(8)}"
        val targetRoot = projectDir(tempId).apply { mkdirs() }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(BufferedInputStream(input)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val outFile = safeResolve(targetRoot, entry.name)
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                zis.copyTo(fos)
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            val metaFile = File(targetRoot, ".forge/project.json")
            val now = System.currentTimeMillis()
            val meta = if (metaFile.exists()) {
                json.decodeFromString<ProjectMetadata>(metaFile.readText()).copy(
                    id = tempId,
                    updatedAtMs = now
                )
            } else {
                ProjectMetadata(
                    id = tempId,
                    name = "Imported Project",
                    packageId = "com.forgeai.imported",
                    template = ProjectTemplate.MATERIAL_APP,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            }
            saveMetadata(meta)
            meta
        }.onFailure {
            targetRoot.deleteRecursively()
        }.getOrNull()
    }

    // --- Runtime Crash Bridge Storage ---

    fun crashFileFor(projectId: String): File = File(crashesRoot, "$projectId.json")

    fun recordRuntimeCrash(projectId: String, report: RuntimeCrashReport) {
        crashFileFor(projectId).writeText(json.encodeToString(report))
    }

    fun readLatestCrash(projectId: String): RuntimeCrashReport? {
        val file = crashFileFor(projectId)
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<RuntimeCrashReport>(file.readText()) }.getOrNull()
    }

    fun clearCrash(projectId: String) {
        crashFileFor(projectId).delete()
    }

    fun createAiDebugBridgeSource(packageId: String, crashOutputPath: String): String {
        val escapedPath = crashOutputPath.replace("\\", "\\\\").replace("\"", "\\\"")
        return """
            package $packageId;

            import java.io.FileWriter;
            import java.io.PrintWriter;
            import java.io.StringWriter;

            public final class AiDebugBridge {
                private static boolean installed = false;

                public static void install() {
                    if (installed) return;
                    installed = true;
                    final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
                    Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                        @Override
                        public void uncaughtException(Thread thread, Throwable throwable) {
                            writeCrash(throwable);
                            if (previous != null) {
                                previous.uncaughtException(thread, throwable);
                            }
                        }
                    });
                }

                public static void writeCrash(Throwable t) {
                    try {
                        StringWriter sw = new StringWriter();
                        t.printStackTrace(new PrintWriter(sw));
                        String stack = sw.toString().replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
                        String file = "";
                        int line = 0;
                        StackTraceElement[] trace = t.getStackTrace();
                        if (trace != null && trace.length > 0) {
                            file = trace[0].getFileName() != null ? trace[0].getFileName() : "";
                            line = trace[0].getLineNumber();
                        }
                        String msg = t.getMessage() != null ? t.getMessage().replace("\"", "\\\"") : "";
                        String json = "{\"timestampMs\":" + System.currentTimeMillis()
                            + ",\"exceptionClass\":\"" + t.getClass().getName() + "\""
                            + ",\"message\":\"" + msg + "\""
                            + ",\"file\":\"" + file + "\""
                            + ",\"line\":" + line
                            + ",\"stackTrace\":\"" + stack + "\"}";
                        FileWriter fw = new FileWriter("$escapedPath", false);
                        fw.write(json);
                        fw.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        """.trimIndent()
    }

    private fun safeResolve(root: File, relativePath: String): File {
        val clean = relativePath.trimStart('/')
        val resolved = File(root, clean).canonicalFile
        val canonicalRoot = root.canonicalFile
        require(resolved.path.startsWith(canonicalRoot.path + File.separator) || resolved == canonicalRoot) {
            "Unsafe path outside project workspace: $relativePath"
        }
        return resolved
    }

    private fun sanitizePackageId(raw: String): String {
        val parts = raw.lowercase()
            .split('.')
            .map { it.replace(Regex("[^a-z0-9_]"), "") }
            .filter { it.isNotEmpty() && it.first().isLetter() }
        return if (parts.size >= 2) parts.joinToString(".") else "com.forgeai.app"
    }

    private fun isTextFile(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf("java", "kt", "xml", "json", "html", "css", "js", "txt", "md", "gradle", "kts")
    }
}
