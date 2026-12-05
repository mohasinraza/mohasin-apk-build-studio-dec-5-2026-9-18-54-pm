package com.example.data.project

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.ImportedProjectEntity
import com.example.domain.model.ImportType
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class ProjectImportManager(private val context: Context) {

    private val moshi = Moshi.Builder().build()
    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )

    private val projectsBaseDir: File
        get() = File(context.filesDir, "projects").apply { mkdirs() }

    private val backupsBaseDir: File
        get() = File(context.filesDir, "backups").apply { mkdirs() }

    private val importedApksDir: File
        get() = File(context.filesDir, "imported_apks").apply { mkdirs() }

    suspend fun importFromUri(uri: Uri): Result<ImportedProjectEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(uri)
            val ext = displayName.substringAfterLast('.', "").lowercase()
            when (ext) {
                "apk" -> importApk(uri, displayName)
                "html", "htm" -> importHtml(uri, displayName)
                "zip" -> importZipArchive(uri, displayName)
                else -> {
                    // Inspect magic header in case MIME/filename lacks extension
                    val header = ByteArray(4)
                    context.contentResolver.openInputStream(uri)?.use { it.read(header) }
                    val isZip = header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
                    if (isZip) importZipArchive(uri, displayName)
                    else importHtml(uri, displayName)
                }
            }
        }
    }

    private fun importZipArchive(uri: Uri, displayName: String): ImportedProjectEntity {
        val workspaceId = UUID.randomUUID().toString().take(12)
        val rawExtractDir = File(projectsBaseDir, "raw_$workspaceId").apply { mkdirs() }

        context.contentResolver.openInputStream(uri)?.use { rawStream ->
            ZipInputStream(BufferedInputStream(rawStream)).use { zip ->
                val canonicalRoot = rawExtractDir.canonicalPath + File.separator
                var entry = zip.nextEntry
                while (entry != null) {
                    val destFile = File(rawExtractDir, entry.name)
                    val canonicalDest = destFile.canonicalPath
                    if (!canonicalDest.startsWith(canonicalRoot)) {
                        throw SecurityException("Blocked unsafe zip entry path: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        destFile.mkdirs()
                    } else {
                        destFile.parentFile?.mkdirs()
                        FileOutputStream(destFile).use { out ->
                            zip.copyTo(out)
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: throw IllegalStateException("Unable to read selected ZIP file.")

        val effectiveSource = ProjectAnalyzer.resolveEffectiveProjectRoot(rawExtractDir)
        val projectRoot = File(projectsBaseDir, workspaceId).apply { mkdirs() }
        if (effectiveSource.canonicalPath != rawExtractDir.canonicalPath) {
            effectiveSource.copyRecursively(projectRoot, overwrite = true)
            rawExtractDir.deleteRecursively()
        } else {
            rawExtractDir.renameTo(projectRoot).let { moved ->
                if (!moved) {
                    rawExtractDir.copyRecursively(projectRoot, overwrite = true)
                    rawExtractDir.deleteRecursively()
                }
            }
        }

        // Preserve immutable original backup
        val backupRoot = File(backupsBaseDir, workspaceId).apply { mkdirs() }
        projectRoot.copyRecursively(backupRoot, overwrite = true)

        val summary = ProjectAnalyzer.analyze(
            projectDir = projectRoot,
            fallbackName = displayName,
            preferredType = ImportType.GRADLE_ZIP
        )

        return ImportedProjectEntity(
            name = summary.projectName,
            packageId = summary.packageId,
            rootPath = projectRoot.absolutePath,
            backupPath = backupRoot.absolutePath,
            importType = summary.importType.name,
            gradleVersion = summary.gradleVersion,
            agpVersion = summary.agpVersion,
            kotlinVersion = summary.kotlinVersion,
            compileSdk = summary.compileSdk,
            minSdk = summary.minSdk,
            targetSdk = summary.targetSdk,
            dependenciesJson = stringListAdapter.toJson(summary.dependencies),
            modulesJson = stringListAdapter.toJson(summary.modules),
            hasGradleBuild = summary.hasGradleBuild,
            hasGradleKts = summary.hasGradleKts,
            hasManifest = summary.hasManifest,
            hasGradleWrapper = summary.hasGradleWrapper,
            fileCount = summary.fileCount,
            totalLines = summary.totalLines,
            sizeBytes = summary.totalSizeBytes
        )
    }

    private fun importApk(uri: Uri, displayName: String): ImportedProjectEntity {
        val workspaceId = UUID.randomUUID().toString().take(12)
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val projectRoot = File(projectsBaseDir, workspaceId).apply { mkdirs() }
        val apkDest = File(importedApksDir, "${workspaceId}_$safeName")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(apkDest).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to read selected APK file.")

        // Also place a copy inside project workspace for APK Tools reference
        val workspaceApk = File(projectRoot, safeName)
        apkDest.copyTo(workspaceApk, overwrite = true)

        val backupRoot = File(backupsBaseDir, workspaceId).apply { mkdirs() }
        projectRoot.copyRecursively(backupRoot, overwrite = true)

        val inspection = ApkInspector.inspect(workspaceApk)
        val pkgId = inspection.estimatedPackageId.ifBlank { "com.imported.apk" }
        val appName = safeName.substringBeforeLast('.').ifBlank { "ImportedAPK" }

        return ImportedProjectEntity(
            name = appName,
            packageId = pkgId,
            rootPath = projectRoot.absolutePath,
            backupPath = backupRoot.absolutePath,
            importType = ImportType.APK.name,
            gradleVersion = "N/A (APK)",
            agpVersion = "N/A",
            kotlinVersion = "N/A",
            compileSdk = "—",
            minSdk = "—",
            targetSdk = "—",
            dependenciesJson = stringListAdapter.toJson(inspection.nativeAbis.map { "ABI: $it" }),
            modulesJson = stringListAdapter.toJson(listOf("APK (${inspection.dexCount} DEX)")),
            hasGradleBuild = false,
            hasGradleKts = false,
            hasManifest = inspection.hasManifest,
            hasGradleWrapper = false,
            fileCount = inspection.entryCount,
            totalLines = 0,
            sizeBytes = inspection.fileSizeBytes
        )
    }

    private fun importHtml(uri: Uri, displayName: String): ImportedProjectEntity {
        val workspaceId = UUID.randomUUID().toString().take(12)
        val projectRoot = File(projectsBaseDir, workspaceId).apply { mkdirs() }
        val htmlContent = context.contentResolver.openInputStream(uri)?.use {
            it.bufferedReader().readText()
        } ?: throw IllegalStateException("Unable to read HTML file.")

        val title = Regex("""<title>([^<]+)</title>""", RegexOption.IGNORE_CASE)
            .find(htmlContent)?.groupValues?.getOrNull(1)?.trim()
            ?.ifBlank { null }
            ?: displayName.substringBeforeLast('.').ifBlank { "HtmlWebApp" }

        val slug = title.lowercase().replace(Regex("[^a-z0-9]"), "").take(16).ifBlank { "htmlapp" }
        val pkg = "com.mohasin.html.$slug"

        // Save original HTML file intact AND scaffold an Android WebView Gradle wrapper around it
        File(projectRoot, "original_$displayName").writeText(htmlContent)
        scaffoldWebViewAndroidWrapper(projectRoot, title, pkg, htmlContent)

        val backupRoot = File(backupsBaseDir, workspaceId).apply { mkdirs() }
        projectRoot.copyRecursively(backupRoot, overwrite = true)

        val summary = ProjectAnalyzer.analyze(projectRoot, title, ImportType.HTML)
        return ImportedProjectEntity(
            name = title,
            packageId = pkg,
            rootPath = projectRoot.absolutePath,
            backupPath = backupRoot.absolutePath,
            importType = ImportType.HTML.name,
            gradleVersion = summary.gradleVersion,
            agpVersion = summary.agpVersion,
            kotlinVersion = summary.kotlinVersion,
            compileSdk = summary.compileSdk,
            minSdk = summary.minSdk,
            targetSdk = summary.targetSdk,
            dependenciesJson = stringListAdapter.toJson(summary.dependencies),
            modulesJson = stringListAdapter.toJson(summary.modules),
            hasGradleBuild = summary.hasGradleBuild,
            hasGradleKts = summary.hasGradleKts,
            hasManifest = summary.hasManifest,
            hasGradleWrapper = summary.hasGradleWrapper,
            fileCount = summary.fileCount,
            totalLines = summary.totalLines,
            sizeBytes = summary.totalSizeBytes
        )
    }

    private fun scaffoldWebViewAndroidWrapper(
        root: File,
        appTitle: String,
        packageId: String,
        htmlContent: String
    ) {
        val pkgPath = packageId.replace('.', '/')
        File(root, "settings.gradle.kts").writeText(
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "${appTitle.replace("\"", "")}"
            include(":app")
            """.trimIndent()
        )
        File(root, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application") version "8.7.3" apply false
                id("org.jetbrains.kotlin.android") version "2.0.21" apply false
            }
            """.trimIndent()
        )
        File(root, "gradle.properties").writeText(
            """
            org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
            android.useAndroidX=true
            kotlin.code.style=official
            android.nonTransitiveRClass=true
            """.trimIndent()
        )
        val wrapperDir = File(root, "gradle/wrapper").apply { mkdirs() }
        File(wrapperDir, "gradle-wrapper.properties").writeText(
            """
            distributionBase=GRADLE_USER_HOME
            distributionPath=wrapper/dists
            distributionUrl=https\://services.gradle.org/distributions/gradle-8.11.1-bin.zip
            zipStoreBase=GRADLE_USER_HOME
            zipStorePath=wrapper/dists
            """.trimIndent()
        )
        val appDir = File(root, "app").apply { mkdirs() }
        File(appDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.android")
            }

            android {
                namespace = "$packageId"
                compileSdk = 35

                defaultConfig {
                    applicationId = "$packageId"
                    minSdk = 24
                    targetSdk = 35
                    versionCode = 1
                    versionName = "1.0"
                }

                buildTypes {
                    release {
                        isMinifyEnabled = false
                    }
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                kotlinOptions {
                    jvmTarget = "17"
                }
            }

            dependencies {
                implementation("androidx.core:core-ktx:1.15.0")
                implementation("androidx.appcompat:appcompat:1.7.0")
                implementation("androidx.webkit:webkit:1.12.1")
            }
            """.trimIndent()
        )
        val mainDir = File(appDir, "src/main").apply { mkdirs() }
        File(mainDir, "AndroidManifest.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.INTERNET" />
                <application
                    android:allowBackup="true"
                    android:label="$appTitle"
                    android:theme="@style/Theme.AppCompat.DayNight.NoActionBar">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )
        val assetsDir = File(mainDir, "assets").apply { mkdirs() }
        File(assetsDir, "index.html").writeText(htmlContent)
        val srcDir = File(mainDir, "java/$pkgPath").apply { mkdirs() }
        File(srcDir, "MainActivity.kt").writeText(
            """
            package $packageId

            import android.annotation.SuppressLint
            import android.os.Bundle
            import android.webkit.WebView
            import android.webkit.WebViewClient
            import androidx.appcompat.app.AppCompatActivity

            class MainActivity : AppCompatActivity() {
                @SuppressLint("SetJavaScriptEnabled")
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    val webView = WebView(this).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl("file:///android_asset/index.html")
                    }
                    setContentView(webView)
                }
            }
            """.trimIndent()
        )
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                val name = cursor.getString(index)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "imported_project.zip"
    }
}
