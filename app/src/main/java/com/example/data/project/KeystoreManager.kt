package com.example.data.project

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object KeystoreManager {

    fun generatePkcs12Keystore(
        outputFile: File,
        alias: String,
        storePassword: String,
        keyPassword: String,
        commonName: String = "Mohasin APK Build Studio"
    ): File {
        require(alias.isNotBlank()) { "Key alias cannot be blank." }
        require(storePassword.length >= 6) { "Keystore password must be at least 6 characters." }
        require(keyPassword.length >= 6) { "Key password must be at least 6 characters." }

        val keyGen = KeyPairGenerator.getInstance("RSA")
        keyGen.initialize(2048, SecureRandom())
        val keyPair = keyGen.generateKeyPair()

        val cert = buildSelfSignedX509Certificate(
            privateKey = keyPair.private,
            publicKeyEncoded = keyPair.public.encoded,
            commonName = commonName.ifBlank { "Android Release" }
        )

        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(
            alias.trim(),
            keyPair.private,
            keyPassword.toCharArray(),
            arrayOf<Certificate>(cert)
        )

        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { fos ->
            ks.store(fos, storePassword.toCharArray())
        }

        // Verify written keystore can be reopened cleanly
        val verifyKs = KeyStore.getInstance("PKCS12")
        outputFile.inputStream().use { verifyKs.load(it, storePassword.toCharArray()) }
        require(verifyKs.containsAlias(alias.trim())) { "Generated keystore verification failed." }

        return outputFile
    }

    private fun buildSelfSignedX509Certificate(
        privateKey: PrivateKey,
        publicKeyEncoded: ByteArray,
        commonName: String
    ): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 25L * 365 * 24 * 60 * 60 * 1000)

        val serial = BigInteger(64, SecureRandom()).abs().max(BigInteger.ONE)

        // OID 1.2.840.113549.1.1.11 = sha256WithRSAEncryption
        val sha256RsaOid = derObjectId(intArrayOf(1, 2, 840, 113549, 1, 1, 11))
        val sigAlgId = derSequence(sha256RsaOid, derNull())

        // CN=<commonName>, O=MohasinStudio
        val cnOid = derObjectId(intArrayOf(2, 5, 4, 3))
        val orgOid = derObjectId(intArrayOf(2, 5, 4, 10))
        val rdnCn = derSet(derSequence(cnOid, derUtf8String(commonName)))
        val rdnOrg = derSet(derSequence(orgOid, derUtf8String("MohasinStudio")))
        val nameDer = derSequence(rdnCn, rdnOrg)

        val validity = derSequence(derTime(notBefore), derTime(notAfter))
        val versionExplicit = derTagged(0, derInteger(BigInteger.valueOf(2))) // v3

        val tbsCert = derSequence(
            versionExplicit,
            derInteger(serial),
            sigAlgId,
            nameDer,
            validity,
            nameDer,
            publicKeyEncoded
        )

        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(tbsCert)
        val signatureBytes = signer.sign()

        val fullCertDer = derSequence(
            tbsCert,
            sigAlgId,
            derBitString(signatureBytes)
        )

        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
    }

    private fun derSequence(vararg items: ByteArray): ByteArray = derWrap(0x30, concat(*items))
    private fun derSet(vararg items: ByteArray): ByteArray = derWrap(0x31, concat(*items))
    private fun derTagged(tagNum: Int, content: ByteArray): ByteArray = derWrap(0xA0 or tagNum, content)
    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)
    private fun derInteger(value: BigInteger): ByteArray = derWrap(0x02, value.toByteArray())
    private fun derUtf8String(value: String): ByteArray = derWrap(0x0C, value.toByteArray(Charsets.UTF_8))

    private fun derBitString(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size + 1)
        out[0] = 0x00
        System.arraycopy(bytes, 0, out, 1, bytes.size)
        return derWrap(0x03, out)
    }

    private fun derTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derWrap(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun derObjectId(arcs: IntArray): ByteArray {
        val bos = ByteArrayOutputStream()
        bos.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            var v = arcs[i]
            val stack = IntArray(5)
            var len = 0
            do {
                stack[len++] = v and 0x7F
                v = v ushr 7
            } while (v > 0)
            for (j in len - 1 downTo 0) {
                val b = stack[j] or (if (j > 0) 0x80 else 0)
                bos.write(b)
            }
        }
        return derWrap(0x06, bos.toByteArray())
    }

    private fun derWrap(tag: Int, content: ByteArray): ByteArray {
        val lenBytes = encodeLength(content.size)
        val out = ByteArray(1 + lenBytes.size + content.size)
        out[0] = tag.toByte()
        System.arraycopy(lenBytes, 0, out, 1, lenBytes.size)
        System.arraycopy(content, 0, out, 1 + lenBytes.size, content.size)
        return out
    }

    private fun encodeLength(len: Int): ByteArray {
        if (len < 128) return byteArrayOf(len.toByte())
        val tmp = mutableListOf<Byte>()
        var rem = len
        while (rem > 0) {
            tmp.add(0, (rem and 0xFF).toByte())
            rem = rem ushr 8
        }
        val out = ByteArray(1 + tmp.size)
        out[0] = (0x80 or tmp.size).toByte()
        for (i in tmp.indices) out[1 + i] = tmp[i]
        return out
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (a in arrays) {
            System.arraycopy(a, 0, out, pos, a.size)
            pos += a.size
        }
        return out
    }
}
