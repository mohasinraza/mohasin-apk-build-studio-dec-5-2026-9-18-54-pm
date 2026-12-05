package com.example.data.project

import com.example.domain.model.BuildType
import com.example.domain.model.ReadinessCheckItem
import com.example.domain.model.ReadinessSeverity
import com.example.domain.model.StudioPreferences
import java.io.File

object BuildReadinessChecker {

    fun detectRecommendedJdk(projectDir: File): String {
        val allFiles = projectDir.walkTopDown().filter { it.isFile }.toList()
        val gradleText = allFiles
            .filter { it.name == "build.gradle" || it.name == "build.gradle.kts" || it.name == "libs.versions.toml" }
            .joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }

        val jvmToolchain = Regex("""jvmToolchain\s*\(\s*(\d+)\s*\)""").find(gradleText)?.groupValues?.getOrNull(1)
        if (jvmToolchain == "21" || jvmToolchain == "17" || jvmToolchain == "11") return jvmToolchain

        val javaVer = Regex("""JavaVersion\.VERSION_(\d+)""").find(gradleText)?.groupValues?.getOrNull(1)
        if (javaVer == "21") return "21"
        if (javaVer == "17") return "17"

        // AGP 9.x prefers JDK 21/17; AGP 8.x requires JDK 17
        val agp9 = Regex("""agp\s*=\s*["']9\.|com\.android\.application["']\)?\s+version\s+["']9\.""").containsMatchIn(gradleText)
        if (agp9) return "21"

        val compileSdk = Regex("""compileSdk(?:Version)?\s*(?:=|\s)\s*(?:release\()?(\d+)""")
            .find(gradleText)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (compileSdk != null && compileSdk >= 36) return "21"

        return "17"
    }

    fun evaluate(
        projectDir: File,
        buildType: BuildType,
        preferences: StudioPreferences
    ): List<ReadinessCheckItem> {
        val allFiles = projectDir.walkTopDown().filter { it.isFile }.toList()
        val gradleFiles = allFiles.filter { it.name == "build.gradle" || it.name == "build.gradle.kts" }
        val settingsFile = allFiles.firstOrNull { it.name == "settings.gradle.kts" || it.name == "settings.gradle" }
        val manifestFile = allFiles.firstOrNull { it.name == "AndroidManifest.xml" }
        val wrapperProps = allFiles.firstOrNull { it.name == "gradle-wrapper.properties" }
        val gradlewFile = allFiles.firstOrNull { it.name == "gradlew" }
        val gradlePropsFile = allFiles.firstOrNull { it.name == "gradle.properties" }

        val combinedGradle = gradleFiles.joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }
        val settingsText = settingsFile?.let { runCatching { it.readText() }.getOrDefault("") }.orEmpty()
        val manifestText = manifestFile?.let { runCatching { it.readText() }.getOrDefault("") }.orEmpty()
        val gradlePropsText = gradlePropsFile?.let { runCatching { it.readText() }.getOrDefault("") }.orEmpty()

        val checks = mutableListOf<ReadinessCheckItem>()

        // 1. Gradle Build Scripts
        checks += when {
            gradleFiles.isNotEmpty() && settingsFile != null -> ReadinessCheckItem(
                id = "gradle_scripts",
                title = "Gradle Build Scripts",
                severity = ReadinessSeverity.GREEN,
                message = "Found ${gradleFiles.size} build script(s) and ${settingsFile.name}."
            )
            gradleFiles.isNotEmpty() -> ReadinessCheckItem(
                id = "gradle_scripts",
                title = "Gradle Build Scripts",
                severity = ReadinessSeverity.YELLOW,
                message = "Build scripts found, but settings.gradle(.kts) is missing.",
                fixHint = "Tap Fix to generate settings.gradle.kts.",
                canAutoFix = true
            )
            else -> ReadinessCheckItem(
                id = "gradle_scripts",
                title = "Gradle Build Scripts",
                severity = ReadinessSeverity.RED,
                message = "No build.gradle or build.gradle.kts detected.",
                fixHint = "Import a valid Android Gradle project archive."
            )
        }

        // 2. Gradle Wrapper
        val wrapperJar = allFiles.firstOrNull { it.name == "gradle-wrapper.jar" }
        checks += when {
            gradlewFile != null && wrapperProps != null && wrapperJar != null -> ReadinessCheckItem(
                id = "gradle_wrapper",
                title = "Gradle Wrapper",
                severity = ReadinessSeverity.GREEN,
                message = "gradlew, gradle-wrapper.properties, and gradle-wrapper.jar are present."
            )
            wrapperProps != null -> ReadinessCheckItem(
                id = "gradle_wrapper",
                title = "Gradle Wrapper",
                severity = ReadinessSeverity.YELLOW,
                message = "gradle-wrapper.properties exists; cloud runner will bootstrap wrapper jar.",
                fixHint = "Cloud workflow automatically repairs missing gradle-wrapper.jar."
            )
            else -> ReadinessCheckItem(
                id = "gradle_wrapper",
                title = "Gradle Wrapper",
                severity = ReadinessSeverity.YELLOW,
                message = "Gradle Wrapper missing; 1-tap repair can generate gradle-wrapper.properties.",
                fixHint = "Tap Fix to generate Gradle 8.11.1 wrapper properties.",
                canAutoFix = true
            )
        }

        // 3. JDK & JVM Target Compatibility
        val hasLocalJavaHome = gradlePropsText.contains("org.gradle.java.home", ignoreCase = true)
        val sourceCompat = Regex("""sourceCompatibility\s*=?\s*JavaVersion\.VERSION_([0-9_]+)""")
            .find(combinedGradle)?.groupValues?.getOrNull(1)?.replace("1_8", "8")
        val kotlinJvm = Regex("""jvmTarget\s*=?\s*["']([0-9.]+)["']""")
            .find(combinedGradle)?.groupValues?.getOrNull(1)?.replace("1.8", "8")
        val recommendedJdk = detectRecommendedJdk(projectDir)
        val jvmMismatch = sourceCompat != null && kotlinJvm != null && sourceCompat != kotlinJvm

        checks += when {
            hasLocalJavaHome -> ReadinessCheckItem(
                id = "jdk_compatibility",
                title = "JDK & JVM Target",
                severity = ReadinessSeverity.RED,
                message = "gradle.properties hardcodes local org.gradle.java.home (fails on cloud runner).",
                fixHint = "Tap Fix to remove local org.gradle.java.home and align JVM target to JDK $recommendedJdk.",
                canAutoFix = true
            )
            jvmMismatch -> ReadinessCheckItem(
                id = "jdk_compatibility",
                title = "JDK & JVM Target",
                severity = ReadinessSeverity.RED,
                message = "JVM target mismatch: Java sourceCompatibility=$sourceCompat vs Kotlin jvmTarget=$kotlinJvm.",
                fixHint = "Tap Fix to align Java & Kotlin JVM targets to 17.",
                canAutoFix = true
            )
            sourceCompat == "8" || kotlinJvm == "8" -> ReadinessCheckItem(
                id = "jdk_compatibility",
                title = "JDK & JVM Target",
                severity = ReadinessSeverity.YELLOW,
                message = "Using legacy Java 8 target; modern AGP/Compose libraries often require Java 17.",
                fixHint = "Tap Fix to upgrade compileOptions & jvmTarget to Java 17 (Cloud JDK $recommendedJdk).",
                canAutoFix = true
            )
            else -> ReadinessCheckItem(
                id = "jdk_compatibility",
                title = "JDK & JVM Target",
                severity = ReadinessSeverity.GREEN,
                message = "Cloud JDK $recommendedJdk selected${sourceCompat?.let { " (Java $it)" } ?: ""}."
            )
        }

        // 4. AndroidManifest.xml
        val hasAppTag = manifestText.contains("<application")
        val hasLauncher = manifestText.contains("android.intent.action.MAIN")
        checks += when {
            manifestFile != null && hasAppTag && hasLauncher -> ReadinessCheckItem(
                id = "manifest",
                title = "AndroidManifest.xml",
                severity = ReadinessSeverity.GREEN,
                message = "Manifest valid with <application> and MAIN launcher activity."
            )
            manifestFile != null -> ReadinessCheckItem(
                id = "manifest",
                title = "AndroidManifest.xml",
                severity = ReadinessSeverity.YELLOW,
                message = "Manifest found, but missing explicit <application> or MAIN launcher intent.",
                fixHint = "Verify launcher activity intent-filter in AndroidManifest.xml."
            )
            else -> ReadinessCheckItem(
                id = "manifest",
                title = "AndroidManifest.xml",
                severity = ReadinessSeverity.RED,
                message = "AndroidManifest.xml not found in project.",
                fixHint = "Add app/src/main/AndroidManifest.xml."
            )
        }

        // 5. Package ID (applicationId)
        val appIdMatch = Regex("""applicationId\s*=?\s*["']([a-zA-Z0-9_.]+)["']""").find(combinedGradle)
        val appId = appIdMatch?.groupValues?.getOrNull(1)
        checks += when {
            appId != null && appId.contains('.') -> ReadinessCheckItem(
                id = "package_id",
                title = "Package ID (applicationId)",
                severity = ReadinessSeverity.GREEN,
                message = "applicationId = $appId"
            )
            else -> ReadinessCheckItem(
                id = "package_id",
                title = "Package ID (applicationId)",
                severity = ReadinessSeverity.RED,
                message = "No valid applicationId found in module build.gradle(.kts).",
                fixHint = "Define defaultConfig { applicationId = \"com.company.app\" }."
            )
        }

        // 6. Namespace
        val nsMatch = Regex("""namespace\s*=?\s*["']([a-zA-Z0-9_.]+)["']""").find(combinedGradle)
        val manifestPkg = Regex("""package\s*=\s*["']([a-zA-Z0-9_.]+)["']""").find(manifestText)
        checks += when {
            nsMatch != null -> ReadinessCheckItem(
                id = "namespace",
                title = "AGP Namespace",
                severity = ReadinessSeverity.GREEN,
                message = "namespace = ${nsMatch.groupValues[1]}"
            )
            manifestPkg != null -> ReadinessCheckItem(
                id = "namespace",
                title = "AGP Namespace",
                severity = ReadinessSeverity.YELLOW,
                message = "Using legacy manifest package attribute; AGP 8+ requires DSL namespace.",
                fixHint = "Tap Fix to inject namespace = \"${manifestPkg.groupValues[1]}\" into build.gradle.",
                canAutoFix = true
            )
            else -> ReadinessCheckItem(
                id = "namespace",
                title = "AGP Namespace",
                severity = ReadinessSeverity.RED,
                message = "Neither android.namespace nor manifest package attribute is set.",
                fixHint = "Tap Fix to add namespace = \"${appId ?: "com.example.app"}\" inside android { }.",
                canAutoFix = appId != null
            )
        }

        // 7. SDK Configuration
        val compileSdk = Regex("""compileSdk(?:Version)?\s*(?:=|\s)\s*(?:release\()?(\d+)""")
            .find(combinedGradle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val minSdk = Regex("""minSdk(?:Version)?\s*(?:=|\s)\s*(\d+)""")
            .find(combinedGradle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val targetSdk = Regex("""targetSdk(?:Version)?\s*(?:=|\s)\s*(\d+)""")
            .find(combinedGradle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        checks += when {
            compileSdk != null && minSdk != null && minSdk <= compileSdk -> ReadinessCheckItem(
                id = "sdk_config",
                title = "SDK Configuration",
                severity = ReadinessSeverity.GREEN,
                message = "compileSdk=$compileSdk, minSdk=$minSdk, targetSdk=${targetSdk ?: compileSdk}"
            )
            compileSdk != null -> ReadinessCheckItem(
                id = "sdk_config",
                title = "SDK Configuration",
                severity = ReadinessSeverity.YELLOW,
                message = "compileSdk=$compileSdk detected; verify minSdk/targetSdk values.",
                fixHint = "Check defaultConfig minSdk and targetSdk compatibility."
            )
            else -> ReadinessCheckItem(
                id = "sdk_config",
                title = "SDK Configuration",
                severity = ReadinessSeverity.RED,
                message = "Missing compileSdk declaration in Gradle script.",
                fixHint = "Set compileSdk = 35 in android { }."
            )
        }

        // 8. Required Dependencies
        val hasDeps = combinedGradle.contains("dependencies") &&
            (combinedGradle.contains("implementation") || combinedGradle.contains("api("))
        checks += if (hasDeps) {
            ReadinessCheckItem(
                id = "dependencies",
                title = "Required Dependencies",
                severity = ReadinessSeverity.GREEN,
                message = "Dependencies block configured."
            )
        } else {
            ReadinessCheckItem(
                id = "dependencies",
                title = "Required Dependencies",
                severity = ReadinessSeverity.YELLOW,
                message = "No dependencies block or standard libraries detected.",
                fixHint = "Ensure AndroidX / Kotlin dependencies are declared."
            )
        }

        // 9. Repository Configuration
        val repoSource = settingsText + "\n" + combinedGradle
        val hasGoogle = repoSource.contains("google()")
        val hasMavenCentral = repoSource.contains("mavenCentral()")
        checks += when {
            hasGoogle && hasMavenCentral -> ReadinessCheckItem(
                id = "repositories",
                title = "Repository Configuration",
                severity = ReadinessSeverity.GREEN,
                message = "google() and mavenCentral() repositories configured."
            )
            hasGoogle || hasMavenCentral -> ReadinessCheckItem(
                id = "repositories",
                title = "Repository Configuration",
                severity = ReadinessSeverity.YELLOW,
                message = "Only partial repositories configured (${if (hasGoogle) "google()" else "mavenCentral()"}).",
                fixHint = "Tap Fix to add google() & mavenCentral() to settings.gradle.",
                canAutoFix = settingsFile != null
            )
            else -> ReadinessCheckItem(
                id = "repositories",
                title = "Repository Configuration",
                severity = ReadinessSeverity.RED,
                message = "google() and mavenCentral() missing from Gradle configuration.",
                fixHint = "Tap Fix to configure google() and mavenCentral().",
                canAutoFix = settingsFile != null
            )
        }

        // 10. Signing Configuration
        val releaseRequested = buildType != BuildType.DEBUG_APK
        val signingReady = preferences.keystoreFileName.isNotBlank() &&
            preferences.keystoreAlias.isNotBlank() &&
            preferences.hasKeystorePassword &&
            preferences.hasKeyPassword
        checks += when {
            !releaseRequested -> ReadinessCheckItem(
                id = "signing",
                title = "Signing Configuration",
                severity = ReadinessSeverity.GREEN,
                message = "Debug APK uses standard Android debug signing."
            )
            signingReady -> ReadinessCheckItem(
                id = "signing",
                title = "Signing Configuration",
                severity = ReadinessSeverity.GREEN,
                message = "Release keystore (${preferences.keystoreFileName}, alias '${preferences.keystoreAlias}') ready & auto-synced to GitHub Secrets."
            )
            else -> ReadinessCheckItem(
                id = "signing",
                title = "Signing Configuration",
                severity = ReadinessSeverity.RED,
                message = "Release keystore missing for ${buildType.displayName}.",
                fixHint = "Tap Fix to generate or import a Release Keystore now.",
                canAutoFix = true
            )
        }

        return checks
    }

    fun generateDefaultGradleWrapper(projectDir: File) {
        val wrapperDir = File(projectDir, "gradle/wrapper").apply { mkdirs() }
        val propsFile = File(wrapperDir, "gradle-wrapper.properties")
        if (!propsFile.exists()) {
            propsFile.writeText(
                """
                distributionBase=GRADLE_USER_HOME
                distributionPath=wrapper/dists
                distributionUrl=https\://services.gradle.org/distributions/gradle-8.11.1-bin.zip
                zipStoreBase=GRADLE_USER_HOME
                zipStorePath=wrapper/dists
                """.trimIndent()
            )
        }
    }

    fun autoFixCheck(projectDir: File, checkId: String): Boolean {
        return when (checkId) {
            "gradle_wrapper" -> {
                generateDefaultGradleWrapper(projectDir)
                true
            }
            "gradle_scripts" -> autoFixMissingSettingsGradle(projectDir)
            "jdk_compatibility" -> autoFixJdkCompatibility(projectDir)
            "namespace" -> autoFixNamespace(projectDir)
            "repositories" -> autoFixRepositories(projectDir)
            else -> false
        }
    }

    fun autoFixAllSafeChecks(projectDir: File): Int {
        var fixed = 0
        listOf("gradle_scripts", "gradle_wrapper", "jdk_compatibility", "namespace", "repositories").forEach { id ->
            if (autoFixCheck(projectDir, id)) fixed++
        }
        return fixed
    }

    private fun autoFixMissingSettingsGradle(projectDir: File): Boolean {
        val kts = File(projectDir, "settings.gradle.kts")
        val groovy = File(projectDir, "settings.gradle")
        if (kts.exists() || groovy.exists()) return false
        val hasApp = File(projectDir, "app").isDirectory
        kts.writeText(
            buildString {
                appendLine("pluginManagement {")
                appendLine("    repositories { google(); mavenCentral(); gradlePluginPortal() }")
                appendLine("}")
                appendLine("dependencyResolutionManagement {")
                appendLine("    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)")
                appendLine("    repositories { google(); mavenCentral() }")
                appendLine("}")
                appendLine("rootProject.name = \"${projectDir.name}\"")
                if (hasApp) appendLine("include(\":app\")")
            }
        )
        return true
    }

    private fun autoFixJdkCompatibility(projectDir: File): Boolean {
        var changed = false
        val propsFile = File(projectDir, "gradle.properties")
        if (propsFile.exists()) {
            val lines = propsFile.readLines()
            val filtered = lines.filterNot { it.trim().startsWith("org.gradle.java.home", ignoreCase = true) }
            if (filtered.size != lines.size) {
                propsFile.writeText(filtered.joinToString("\n") + "\n")
                changed = true
            }
        }

        val moduleGradles = projectDir.walkTopDown()
            .filter { it.isFile && (it.name == "build.gradle" || it.name == "build.gradle.kts") }
            .toList()

        moduleGradles.forEach { file ->
            var text = file.readText()
            val orig = text
            text = text
                .replace("JavaVersion.VERSION_1_8", "JavaVersion.VERSION_17")
                .replace("JavaVersion.VERSION_11", "JavaVersion.VERSION_17")
                .replace(Regex("""jvmTarget\s*=\s*["'](?:1\.8|8|11)["']"""), "jvmTarget = \"17\"")
                .replace(Regex("""jvmTarget\s+"(?:1\.8|8|11)""""), "jvmTarget = \"17\"")
            if (text != orig) {
                file.writeText(text)
                changed = true
            }
        }
        return changed
    }

    private fun autoFixNamespace(projectDir: File): Boolean {
        val appGradle = File(projectDir, "app/build.gradle.kts").takeIf { it.exists() }
            ?: File(projectDir, "app/build.gradle").takeIf { it.exists() }
            ?: return false
        val text = appGradle.readText()
        if (Regex("""namespace\s*=?\s*["']""").containsMatchIn(text)) return false

        val manifestFile = File(projectDir, "app/src/main/AndroidManifest.xml")
        val manifestText = if (manifestFile.exists()) manifestFile.readText() else ""
        val pkg = Regex("""package\s*=\s*["']([a-zA-Z0-9_.]+)["']""").find(manifestText)?.groupValues?.getOrNull(1)
            ?: Regex("""applicationId\s*=?\s*["']([a-zA-Z0-9_.]+)["']""").find(text)?.groupValues?.getOrNull(1)
            ?: return false

        val isKts = appGradle.name.endsWith(".kts")
        val nsLine = if (isKts) "    namespace = \"$pkg\"" else "    namespace '$pkg'"
        val updated = text.replaceFirst(Regex("""android\s*\{"""), "android {\n$nsLine")
        if (updated != text) {
            appGradle.writeText(updated)
            return true
        }
        return false
    }

    private fun autoFixRepositories(projectDir: File): Boolean {
        val settingsFile = File(projectDir, "settings.gradle.kts").takeIf { it.exists() }
            ?: File(projectDir, "settings.gradle").takeIf { it.exists() }
            ?: return false
        val text = settingsFile.readText()
        if (text.contains("google()") && text.contains("mavenCentral()")) return false

        val block = if (settingsFile.name.endsWith(".kts")) {
            """
            dependencyResolutionManagement {
                repositories {
                    google()
                    mavenCentral()
                }
            }
            """.trimIndent()
        } else {
            """
            dependencyResolutionManagement {
                repositories {
                    google()
                    mavenCentral()
                }
            }
            """.trimIndent()
        }
        settingsFile.writeText("$text\n\n$block\n")
        return true
    }
}
