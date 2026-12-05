package com.example.data.project

import com.example.domain.model.CodeSearchResult
import com.example.domain.model.DiffLine
import com.example.domain.model.DiffLineType
import com.example.domain.model.FileBrowserEntry
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ProjectFileManager {

    private val searchableExtensions = setOf(
        "kt", "kts", "java", "xml", "gradle", "properties",
        "toml", "html", "htm", "css", "js", "json", "yml", "yaml", "md", "pro", "txt"
    )

    fun resolveSafePath(rootDir: File, relativePath: String): File {
        val clean = relativePath.trimStart('/', '\\')
        val candidate = if (clean.isEmpty()) rootDir else File(rootDir, clean)
        val rootCanonical = rootDir.canonicalPath
        val candCanonical = candidate.canonicalPath
        if (candCanonical != rootCanonical && !candCanonical.startsWith(rootCanonical + File.separator)) {
            throw SecurityException("Path traversal blocked: $relativePath")
        }
        return candidate
    }

    fun listEntries(rootDir: File, backupDir: File, relativeDir: String): List<FileBrowserEntry> {
        val dir = resolveSafePath(rootDir, relativeDir)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val children = dir.listFiles()?.filter { it.name != ".git" && it.name != "__MACOSX" } ?: emptyList()
        return children
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .map { file ->
                val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                val backupFile = resolveSafePath(backupDir, rel)
                val modified = if (file.isFile) {
                    !backupFile.exists() || file.length() != backupFile.length() ||
                        runCatching { file.readText() != backupFile.readText() }.getOrDefault(false)
                } else false
                FileBrowserEntry(
                    relativePath = rel,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    isModified = modified,
                    childCount = if (file.isDirectory) (file.listFiles()?.size ?: 0) else 0
                )
            }
    }

    fun readTextFile(rootDir: File, relativePath: String): String {
        val file = resolveSafePath(rootDir, relativePath)
        if (!file.exists() || !file.isFile) return ""
        if (file.length() > 2_000_000L) return "// File exceeds 2 MB preview limit (${file.length()} bytes)"
        return file.readText()
    }

    fun writeTextFile(rootDir: File, relativePath: String, content: String) {
        val file = resolveSafePath(rootDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    fun createFileOrFolder(rootDir: File, relativePath: String, isDirectory: Boolean) {
        val target = resolveSafePath(rootDir, relativePath)
        if (isDirectory) {
            target.mkdirs()
        } else {
            target.parentFile?.mkdirs()
            if (!target.exists()) target.writeText("")
        }
    }

    fun deleteEntry(rootDir: File, relativePath: String): Boolean {
        val target = resolveSafePath(rootDir, relativePath)
        if (target.canonicalPath == rootDir.canonicalPath) return false
        return if (target.isDirectory) target.deleteRecursively() else target.delete()
    }

    fun searchFileNames(rootDir: File, query: String): List<FileBrowserEntry> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return emptyList()
        return rootDir.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("/.git/") }
            .filter { it.name.lowercase().contains(trimmed) || it.relativeTo(rootDir).path.lowercase().contains(trimmed) }
            .take(120)
            .map { file ->
                val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                FileBrowserEntry(
                    relativePath = rel,
                    name = file.name,
                    isDirectory = false,
                    sizeBytes = file.length()
                )
            }
            .toList()
    }

    fun searchCode(rootDir: File, query: String): List<CodeSearchResult> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val results = mutableListOf<CodeSearchResult>()
        rootDir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.absolutePath.contains("/.git/") &&
                    it.extension.lowercase() in searchableExtensions &&
                    it.length() <= 1_000_000L
            }
            .forEach { file ->
                if (results.size >= 150) return results
                val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                runCatching {
                    file.useLines { lines ->
                        lines.forEachIndexed { idx, line ->
                            if (results.size < 150 && line.contains(trimmed, ignoreCase = true)) {
                                results.add(
                                    CodeSearchResult(
                                        relativePath = rel,
                                        lineNumber = idx + 1,
                                        previewLine = line.trim().take(160)
                                    )
                                )
                            }
                        }
                    }
                }
            }
        return results
    }

    fun getModifiedFiles(rootDir: File, backupDir: File): List<String> {
        val modified = linkedSetOf<String>()
        rootDir.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("/.git/") }
            .forEach { file ->
                val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                val backupFile = resolveSafePath(backupDir, rel)
                val changed = !backupFile.exists() ||
                    file.length() != backupFile.length() ||
                    runCatching { !file.readBytes().contentEquals(backupFile.readBytes()) }.getOrDefault(false)
                if (changed) modified.add(rel)
            }
        return modified.sorted()
    }

    fun restoreFileFromBackup(rootDir: File, backupDir: File, relativePath: String): Boolean {
        val backupFile = resolveSafePath(backupDir, relativePath)
        val liveFile = resolveSafePath(rootDir, relativePath)
        if (!backupFile.exists()) return false
        liveFile.parentFile?.mkdirs()
        backupFile.copyTo(liveFile, overwrite = true)
        return true
    }

    fun restoreAllFromBackup(rootDir: File, backupDir: File): Boolean {
        if (!backupDir.exists()) return false
        rootDir.listFiles()?.forEach { child ->
            if (child.name != ".git") child.deleteRecursively()
        }
        backupDir.copyRecursively(rootDir, overwrite = true)
        return true
    }

    fun collectKeyProjectFilesForAi(rootDir: File, suspectedPaths: List<String>): Map<String, String> {
        val collected = linkedMapOf<String, String>()
        val priorityPaths = linkedSetOf<String>().apply {
            addAll(suspectedPaths)
            add("settings.gradle.kts")
            add("settings.gradle")
            add("build.gradle.kts")
            add("build.gradle")
            add("app/build.gradle.kts")
            add("app/build.gradle")
            add("gradle/libs.versions.toml")
            add("gradle/wrapper/gradle-wrapper.properties")
            add("gradle.properties")
            add("app/src/main/AndroidManifest.xml")
        }

        for (rel in priorityPaths) {
            val file = runCatching { resolveSafePath(rootDir, rel) }.getOrNull()
            if (file != null && file.exists() && file.isFile && file.length() <= 60_000L) {
                collected[rel] = file.readText()
            }
        }

        // Also include up to 10 Kotlin/Java/XML files if budget allows
        var totalChars = collected.values.sumOf { it.length }
        rootDir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.absolutePath.contains("/.git/") &&
                    it.extension.lowercase() in setOf("kt", "java", "xml", "gradle", "kts") &&
                    it.length() <= 35_000L
            }
            .take(15)
            .forEach { file ->
                val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                if (!collected.containsKey(rel) && totalChars < 90_000) {
                    val content = file.readText()
                    collected[rel] = content
                    totalChars += content.length
                }
            }
        return collected
    }

    fun computeDiff(before: String, after: String): List<DiffLine> {
        val oldLines = before.lines()
        val newLines = after.lines()
        val result = mutableListOf<DiffLine>()
        val max = maxOf(oldLines.size, newLines.size)
        var i = 0
        var j = 0
        while (i < oldLines.size || j < newLines.size) {
            val oldL = oldLines.getOrNull(i)
            val newL = newLines.getOrNull(j)
            when {
                oldL != null && newL != null && oldL == newL -> {
                    result.add(DiffLine(DiffLineType.CONTEXT, j + 1, newL))
                    i++
                    j++
                }
                oldL != null && (newL == null || (j + 1 < newLines.size && oldL == newLines[j + 1])) -> {
                    if (newL != null) {
                        result.add(DiffLine(DiffLineType.ADDED, j + 1, newL))
                        j++
                    } else {
                        result.add(DiffLine(DiffLineType.REMOVED, i + 1, oldL))
                        i++
                    }
                }
                newL != null && (oldL == null || (i + 1 < oldLines.size && oldLines[i + 1] == newL)) -> {
                    result.add(DiffLine(DiffLineType.REMOVED, i + 1, oldL ?: ""))
                    i++
                }
                else -> {
                    if (oldL != null) {
                        result.add(DiffLine(DiffLineType.REMOVED, i + 1, oldL))
                        i++
                    }
                    if (newL != null) {
                        result.add(DiffLine(DiffLineType.ADDED, j + 1, newL))
                        j++
                    }
                }
            }
            if (result.size > max + 400) break
        }
        return result
    }

    fun zipProjectDirectory(rootDir: File, outputZip: File): File {
        outputZip.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            rootDir.walkTopDown()
                .filter { it.isFile && !it.absolutePath.contains("/.git/") }
                .forEach { file ->
                    val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                    zos.putNextEntry(ZipEntry(rel))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
        }
        return outputZip
    }
}
