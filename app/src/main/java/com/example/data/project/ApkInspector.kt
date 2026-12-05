package com.example.data.project

import com.example.domain.model.ApkInspectionInfo
import java.io.File
import java.util.zip.ZipFile

object ApkInspector {

    fun inspect(apkFile: File): ApkInspectionInfo {
        if (!apkFile.exists()) {
            return ApkInspectionInfo(
                fileName = apkFile.name,
                filePath = apkFile.absolutePath,
                fileSizeBytes = 0L,
                entryCount = 0,
                dexCount = 0,
                nativeAbis = emptyList(),
                hasManifest = false,
                hasResourcesArsc = false,
                isSigned = false,
                signatureSchemes = emptyList(),
                extractedStringsHint = emptyList(),
                estimatedPackageId = ""
            )
        }

        var entryCount = 0
        var dexCount = 0
        val abis = linkedSetOf<String>()
        var hasManifest = false
        var hasResources = false
        val signatures = linkedSetOf<String>()
        var manifestBytes: ByteArray? = null

        runCatching {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    entryCount++
                    val name = entry.name
                    when {
                        name == "AndroidManifest.xml" -> {
                            hasManifest = true
                            manifestBytes = zip.getInputStream(entry).use { it.readBytes() }
                        }
                        name == "resources.arsc" -> hasResources = true
                        name.startsWith("classes") && name.endsWith(".dex") -> dexCount++
                        name.startsWith("lib/") -> {
                            val parts = name.split('/')
                            if (parts.size >= 2 && parts[1].isNotBlank()) {
                                abis.add(parts[1])
                            }
                        }
                        name.startsWith("META-INF/") &&
                            (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC")) -> {
                            signatures.add("v1 JAR (${name.substringAfterLast('/')})")
                        }
                    }
                }
            }
        }

        // Check APK Signing Block magic ("APK Sig Block 42") for v2/v3 signatures
        runCatching {
            val bytes = apkFile.inputStream().use { input ->
                val size = apkFile.length().coerceAtMost(512_000L).toInt()
                val buf = ByteArray(size)
                input.read(buf)
                buf
            }
            val tailSearch = apkFile.length() > 64
            if (tailSearch) {
                val tailBuf = ByteArray(minOf(apkFile.length(), 131072L).toInt())
                apkFile.inputStream().use { fis ->
                    val skip = (apkFile.length() - tailBuf.size).coerceAtLeast(0L)
                    fis.skip(skip)
                    fis.read(tailBuf)
                }
                val marker = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
                if (containsBytes(tailBuf, marker) || containsBytes(bytes, marker)) {
                    signatures.add("v2/v3 APK Signature Block")
                }
            }
        }

        val strings = manifestBytes?.let { extractPrintableStrings(it) } ?: emptyList()
        val pkgHint = strings.firstOrNull { candidate ->
            candidate.matches(Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){1,6}$""")) &&
                !candidate.startsWith("android.") &&
                !candidate.startsWith("androidx.") &&
                !candidate.startsWith("com.android.") &&
                !candidate.contains("schemas")
        }.orEmpty()

        return ApkInspectionInfo(
            fileName = apkFile.name,
            filePath = apkFile.absolutePath,
            fileSizeBytes = apkFile.length(),
            entryCount = entryCount,
            dexCount = dexCount,
            nativeAbis = abis.toList(),
            hasManifest = hasManifest,
            hasResourcesArsc = hasResources,
            isSigned = signatures.isNotEmpty(),
            signatureSchemes = signatures.toList(),
            extractedStringsHint = strings.take(24),
            estimatedPackageId = pkgHint
        )
    }

    private fun extractPrintableStrings(bytes: ByteArray): List<String> {
        val found = linkedSetOf<String>()
        // Scan UTF-16LE strings (standard Android binary XML string pool)
        val sb16 = StringBuilder()
        var i = 0
        while (i + 1 < bytes.size) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt() and 0xFF
            if (hi == 0 && lo in 32..126) {
                sb16.append(lo.toChar())
                i += 2
            } else {
                if (sb16.length >= 4) found.add(sb16.toString())
                sb16.clear()
                i++
            }
        }
        // Scan ASCII strings
        val sb8 = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) {
                sb8.append(c.toChar())
            } else {
                if (sb8.length >= 4) found.add(sb8.toString())
                sb8.clear()
            }
        }
        return found.filter { it.length in 4..80 }.toList()
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
