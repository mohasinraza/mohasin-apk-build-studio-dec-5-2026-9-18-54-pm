package com.example

import com.example.data.project.BuildReadinessChecker
import com.example.data.project.KeystoreManager
import com.example.data.project.ProjectAnalyzer
import com.example.data.project.ProjectFileManager
import com.example.data.remote.BuildErrorDiagnoser
import com.example.data.remote.GitHubSecretEncryptor
import com.example.domain.model.BuildType
import com.example.domain.model.ImportType
import com.example.domain.model.ReadinessSeverity
import com.example.domain.model.StudioPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import kotlin.io.path.createTempDirectory

class StudioEngineUnitTest {

    @Test
    fun analyzerDetectsGradleKotlinSdkAndDependencies() {
        val tempDir = createTempDirectory("studio_test").toFile()
        try {
            File(tempDir, "settings.gradle.kts").writeText(
                """
                dependencyResolutionManagement {
                    repositories {
                        google()
                        mavenCentral()
                    }
                }
                rootProject.name = "SampleApp"
                include(":app")
                """.trimIndent()
            )
            val wrapperDir = File(tempDir, "gradle/wrapper").apply { mkdirs() }
            File(wrapperDir, "gradle-wrapper.properties").writeText(
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.11.1-bin.zip"
            )
            val appDir = File(tempDir, "app").apply { mkdirs() }
            File(appDir, "build.gradle.kts").writeText(
                """
                plugins {
                    id("com.android.application") version "8.7.3"
                    id("org.jetbrains.kotlin.android") version "2.0.21"
                }
                android {
                    namespace = "com.sample.app"
                    compileSdk = 35
                    defaultConfig {
                        applicationId = "com.sample.app"
                        minSdk = 24
                        targetSdk = 35
                    }
                }
                dependencies {
                    implementation("androidx.core:core-ktx:1.15.0")
                }
                """.trimIndent()
            )
            val mainDir = File(appDir, "src/main").apply { mkdirs() }
            File(mainDir, "AndroidManifest.xml").writeText(
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <application>
                        <activity android:name=".MainActivity">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                            </intent-filter>
                        </activity>
                    </application>
                </manifest>
                """.trimIndent()
            )

            val summary = ProjectAnalyzer.analyze(tempDir, "fallback.zip", ImportType.GRADLE_ZIP)
            assertEquals("SampleApp", summary.projectName)
            assertEquals("com.sample.app", summary.packageId)
            assertEquals("8.11.1", summary.gradleVersion)
            assertEquals("8.7.3", summary.agpVersion)
            assertEquals("2.0.21", summary.kotlinVersion)
            assertEquals("35", summary.compileSdk)
            assertEquals("24", summary.minSdk)
            assertTrue(summary.dependencies.contains("androidx.core:core-ktx:1.15.0"))

            val checks = BuildReadinessChecker.evaluate(tempDir, BuildType.DEBUG_APK, StudioPreferences())
            assertEquals(10, checks.size)
            assertEquals(0, checks.count { it.severity == ReadinessSeverity.RED })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun readinessAutoFixRepairsJdkMismatchAndNamespace() {
        val tempDir = createTempDirectory("autofix_test").toFile()
        try {
            File(tempDir, "settings.gradle.kts").writeText("rootProject.name = \"BrokenApp\"\ninclude(\":app\")\n")
            File(tempDir, "gradle.properties").writeText("org.gradle.java.home=C:/Program Files/Java/jdk-17\n")
            val appDir = File(tempDir, "app").apply { mkdirs() }
            File(appDir, "build.gradle.kts").writeText(
                """
                android {
                    compileSdk = 35
                    defaultConfig {
                        applicationId = "com.broken.app"
                        minSdk = 24
                        targetSdk = 35
                    }
                    compileOptions {
                        sourceCompatibility = JavaVersion.VERSION_1_8
                        targetCompatibility = JavaVersion.VERSION_1_8
                    }
                    kotlinOptions {
                        jvmTarget = "17"
                    }
                }
                """.trimIndent()
            )
            val mainDir = File(appDir, "src/main").apply { mkdirs() }
            File(mainDir, "AndroidManifest.xml").writeText("<manifest><application><activity android:name=\".MainActivity\"><intent-filter><action android:name=\"android.intent.action.MAIN\"/></intent-filter></activity></application></manifest>")

            val before = BuildReadinessChecker.evaluate(tempDir, BuildType.DEBUG_APK, StudioPreferences())
            assertTrue(before.any { it.id == "jdk_compatibility" && it.severity == ReadinessSeverity.RED })
            assertTrue(before.any { it.id == "namespace" && it.severity == ReadinessSeverity.RED })

            val fixedCount = BuildReadinessChecker.autoFixAllSafeChecks(tempDir)
            assertTrue(fixedCount >= 4)

            val after = BuildReadinessChecker.evaluate(tempDir, BuildType.DEBUG_APK, StudioPreferences())
            assertEquals(0, after.count { it.severity == ReadinessSeverity.RED })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun keystoreManagerGeneratesValidLoadablePkcs12Keystore() {
        val tempDir = createTempDirectory("ks_test").toFile()
        try {
            val ksFile = File(tempDir, "test_release.p12")
            KeystoreManager.generatePkcs12Keystore(
                outputFile = ksFile,
                alias = "upload",
                storePassword = "storepass123",
                keyPassword = "storepass123",
                commonName = "Mohasin Test"
            )
            assertTrue(ksFile.exists())
            val ks = KeyStore.getInstance("PKCS12")
            ksFile.inputStream().use { ks.load(it, "storepass123".toCharArray()) }
            assertTrue(ks.containsAlias("upload"))
            assertNotNull(ks.getCertificate("upload"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sealedBoxEncryptsAndDecryptsRoundTripAndMatchesRfc7748() {
        // RFC 7748 Section 6.1 X25519 scalar multiplication vector
        val scalarHex = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"
        val expectedPkHex = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"
        val pk = GitHubSecretEncryptor.x25519ScalarMultBase(hexToBytes(scalarHex))
        assertArrayEquals(hexToBytes(expectedPkHex), pk)

        // Round-trip sealed box test
        val rng = SecureRandom()
        val recipientSk = ByteArray(32).also { rng.nextBytes(it) }
        val recipientPk = GitHubSecretEncryptor.x25519ScalarMultBase(recipientSk)
        val ephSk = ByteArray(32).also { rng.nextBytes(it) }
        val ephPk = GitHubSecretEncryptor.x25519ScalarMultBase(ephSk)

        val secretMsg = "super-secret-keystore-password-!@#"
        val sealed = GitHubSecretEncryptor.sealWithKeypair(
            message = secretMsg.toByteArray(Charsets.UTF_8),
            recipientPk = recipientPk,
            ephemeralSk = ephSk,
            ephemeralPk = ephPk
        )
        val opened = GitHubSecretEncryptor.openSealedBox(sealed, recipientPk, recipientSk)
        assertNotNull(opened)
        assertEquals(secretMsg, String(opened!!, Charsets.UTF_8))
    }

    @Test(expected = SecurityException::class)
    fun fileManagerBlocksPathTraversal() {
        val tempDir = createTempDirectory("traversal_test").toFile()
        try {
            ProjectFileManager.resolveSafePath(tempDir, "../../etc/passwd")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun diagnoserClassifiesNamespaceAndJdkErrors() {
        val tempDir = createTempDirectory("diag_test").toFile()
        try {
            val nsLog = "Namespace not specified. Specify a namespace in the module's build.gradle file."
            assertEquals("Namespace errors", BuildErrorDiagnoser.diagnose(nsLog, tempDir).category)

            val jdkLog = "Inconsistent JVM-target compatibility detected for tasks 'compileDebugJavaWithJavac' (1.8) and 'compileDebugKotlin' (17)."
            assertEquals("JDK & JVM target errors", BuildErrorDiagnoser.diagnose(jdkLog, tempDir).category)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length
        val out = ByteArray(len / 2)
        for (i in 0 until len step 2) {
            out[i / 2] = hex.substring(i, i + 2).toInt(16).toByte()
        }
        return out
    }
}
