package com.example.data.project

import com.example.domain.model.ImportType
import com.example.domain.model.ProjectAnalysisSummary
import java.io.File

object ProjectAnalyzer {

    private val codeExtensions = setOf(
        "kt", "kts", "java", "xml", "gradle", "properties",
        "toml", "html", "htm", "css", "js", "json", "yml", "yaml", "md", "pro", "txt"
    )

    fun resolveEffectiveProjectRoot(extractedDir: File): File {
        if (!extractedDir.exists() || !extractedDir.isDirectory) return extractedDir
        val children = extractedDir.listFiles()?.filter { it.name != "__MACOSX" } ?: emptyList()
        if (children.size == 1 && children.first().isDirectory) {
            val nested = children.first()
            val nestedHasProjectMarkers = File(nested, "build.gradle").exists() ||
                File(nested, "build.gradle.kts").exists() ||
                File(nested, "settings.gradle").exists() ||
                File(nested, "settings.gradle.kts").exists() ||
                File(nested, "app").isDirectory
            if (nestedHasProjectMarkers) return nested
        }
        return extractedDir
    }

    fun analyze(projectDir: File, fallbackName: String, preferredType: ImportType): ProjectAnalysisSummary {
        val allFiles = projectDir.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains("/.git/") && !it.absolutePath.contains("/__MACOSX/") }
            .toList()

        var totalLines = 0
        var totalSize = 0L
        allFiles.forEach { file ->
            totalSize += file.length()
            val ext = file.extension.lowercase()
            if (ext in codeExtensions && file.length() <= 2_000_000L) {
                totalLines += runCatching { file.useLines { it.count() } }.getOrDefault(0)
            }
        }

        val gradleFiles = allFiles.filter {
            it.name == "build.gradle" || it.name == "build.gradle.kts"
        }
        val hasGradleBuild = gradleFiles.any { it.name == "build.gradle" }
        val hasGradleKts = gradleFiles.any { it.name == "build.gradle.kts" }
        val manifestFiles = allFiles.filter { it.name == "AndroidManifest.xml" }
        val hasManifest = manifestFiles.isNotEmpty()

        val wrapperPropsFile = allFiles.firstOrNull {
            it.name == "gradle-wrapper.properties"
        }
        val hasGradleWrapper = wrapperPropsFile != null || allFiles.any { it.name == "gradlew" }

        val settingsFile = allFiles.firstOrNull {
            it.name == "settings.gradle.kts" || it.name == "settings.gradle"
        }
        val tomlFile = allFiles.firstOrNull { it.name == "libs.versions.toml" }

        val settingsContent = settingsFile?.readTextSafe().orEmpty()
        val tomlContent = tomlFile?.readTextSafe().orEmpty()
        val gradleContents = gradleFiles.associateWith { it.readTextSafe() }
        val combinedGradle = gradleContents.values.joinToString("\n")
        val manifestContent = manifestFiles.firstOrNull()?.readTextSafe().orEmpty()

        val projectName = extractRootProjectName(settingsContent)
            ?: extractAppNameFromStrings(allFiles)
            ?: fallbackName.substringBeforeLast('.').ifBlank { "AndroidProject" }

        val gradleVersion = extractGradleVersion(wrapperPropsFile?.readTextSafe().orEmpty())
        val agpVersion = extractAgpVersion(combinedGradle, tomlContent)
        val kotlinVersion = extractKotlinVersion(combinedGradle, tomlContent)

        val compileSdk = extractSdkValue(combinedGradle, listOf("compileSdk", "compileSdkVersion"))
        val minSdk = extractSdkValue(combinedGradle, listOf("minSdk", "minSdkVersion"))
        val targetSdk = extractSdkValue(combinedGradle, listOf("targetSdk", "targetSdkVersion"))

        val packageId = extractApplicationId(combinedGradle)
            ?: extractNamespace(combinedGradle)
            ?: extractManifestPackage(manifestContent)
            ?: "com.example.app"

        val dependencies = extractDependencies(gradleContents.values, tomlContent)
        val modules = extractModules(settingsContent, projectDir)

        val detectedType = when {
            preferredType == ImportType.APK -> ImportType.APK
            preferredType == ImportType.HTML -> ImportType.HTML
            hasGradleBuild || hasGradleKts || hasManifest -> ImportType.GRADLE_ZIP
            else -> preferredType
        }

        return ProjectAnalysisSummary(
            projectName = projectName,
            packageId = packageId,
            importType = detectedType,
            hasGradleBuild = hasGradleBuild,
            hasGradleKts = hasGradleKts,
            hasManifest = hasManifest,
            hasGradleWrapper = hasGradleWrapper,
            gradleVersion = gradleVersion,
            agpVersion = agpVersion,
            kotlinVersion = kotlinVersion,
            compileSdk = compileSdk,
            minSdk = minSdk,
            targetSdk = targetSdk,
            dependencies = dependencies,
            fileCount = allFiles.size,
            totalLines = totalLines,
            totalSizeBytes = totalSize,
            modules = modules
        )
    }

    private fun File.readTextSafe(): String =
        runCatching { if (length() <= 1_000_000L) readText() else "" }.getOrDefault("")

    private fun extractRootProjectName(settings: String): String? {
        val regex = Regex("""rootProject\.name\s*=\s*["']([^"']+)["']""")
        return regex.find(settings)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractAppNameFromStrings(files: List<File>): String? {
        val strings = files.firstOrNull { it.name == "strings.xml" && it.parentFile?.name?.startsWith("values") == true }
            ?: return null
        val regex = Regex("""<string\s+name="app_name">([^<]+)</string>""")
        return regex.find(strings.readTextSafe())?.groupValues?.getOrNull(1)?.trim()
    }

    private fun extractGradleVersion(wrapperProps: String): String {
        val regex = Regex("""gradle-([0-9]+\.[0-9]+(?:\.[0-9]+)?)-(?:bin|all)\.zip""")
        return regex.find(wrapperProps)?.groupValues?.getOrNull(1) ?: "Not detected"
    }

    private fun extractAgpVersion(gradle: String, toml: String): String {
        val tomlRegex = Regex("""agp\s*=\s*["']([^"']+)["']""")
        tomlRegex.find(toml)?.groupValues?.getOrNull(1)?.let { return it }

        val pluginRegex = Regex("""id\s*\(?["']com\.android\.(?:application|library)["']\)?\s+version\s+["']([^"']+)["']""")
        pluginRegex.find(gradle)?.groupValues?.getOrNull(1)?.let { return it }

        val classpathRegex = Regex("""com\.android\.tools\.build:gradle:([0-9A-Za-z._-]+)""")
        return classpathRegex.find(gradle)?.groupValues?.getOrNull(1) ?: "Not detected"
    }

    private fun extractKotlinVersion(gradle: String, toml: String): String {
        val tomlRegex = Regex("""kotlin\s*=\s*["']([^"']+)["']""")
        tomlRegex.find(toml)?.groupValues?.getOrNull(1)?.let { return it }

        val pluginRegex = Regex("""kotlin\.(?:android|jvm|plugin\.compose).*?version\s+["']([^"']+)["']""")
        pluginRegex.find(gradle)?.groupValues?.getOrNull(1)?.let { return it }

        val extRegex = Regex("""kotlin_version\s*=\s*["']([^"']+)["']""")
        return extRegex.find(gradle)?.groupValues?.getOrNull(1) ?: "Not detected"
    }

    private fun extractSdkValue(gradle: String, keys: List<String>): String {
        for (key in keys) {
            val patterns = listOf(
                Regex("""$key\s*=\s*(\d+)"""),
                Regex("""$key\s+(\d+)"""),
                Regex("""$key\s*\{\s*version\s*=\s*release\((\d+)\)""")
            )
            for (pattern in patterns) {
                pattern.find(gradle)?.groupValues?.getOrNull(1)?.let { return it }
            }
        }
        return "—"
    }

    private fun extractApplicationId(gradle: String): String? {
        val regex = Regex("""applicationId\s*=?\s*["']([a-zA-Z0-9_.]+)["']""")
        return regex.find(gradle)?.groupValues?.getOrNull(1)
    }

    private fun extractNamespace(gradle: String): String? {
        val regex = Regex("""namespace\s*=?\s*["']([a-zA-Z0-9_.]+)["']""")
        return regex.find(gradle)?.groupValues?.getOrNull(1)
    }

    private fun extractManifestPackage(manifest: String): String? {
        val regex = Regex("""package\s*=\s*["']([a-zA-Z0-9_.]+)["']""")
        return regex.find(manifest)?.groupValues?.getOrNull(1)
    }

    private fun extractDependencies(gradles: Collection<String>, toml: String): List<String> {
        val found = linkedSetOf<String>()
        val depRegex = Regex("""(?:implementation|api|ksp|kapt|compileOnly|runtimeOnly|testImplementation)\s*\(?\s*["']([^"']+)["']\s*\)?""")
        val libsRegex = Regex("""(?:implementation|api|ksp|kapt)\s*\(\s*(libs\.[a-zA-Z0-9_.]+)\s*\)""")
        gradles.forEach { content ->
            depRegex.findAll(content).forEach { found.add(it.groupValues[1]) }
            libsRegex.findAll(content).forEach { found.add(it.groupValues[1]) }
        }
        val tomlLibRegex = Regex("""\{\s*group\s*=\s*["']([^"']+)["']\s*,\s*name\s*=\s*["']([^"']+)["']""")
        tomlLibRegex.findAll(toml).forEach {
            found.add("${it.groupValues[1]}:${it.groupValues[2]}")
        }
        return found.toList()
    }

    private fun extractModules(settings: String, projectDir: File): List<String> {
        val modules = linkedSetOf<String>()
        val includeRegex = Regex("""include\s*\(?([^\n\)]+)\)?""")
        includeRegex.findAll(settings).forEach { match ->
            Regex("""["'](:[^"']+)["']""").findAll(match.groupValues[1]).forEach {
                modules.add(it.groupValues[1])
            }
        }
        if (modules.isEmpty() && File(projectDir, "app").isDirectory) {
            modules.add(":app")
        }
        return modules.toList()
    }
}
