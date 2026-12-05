package com.example.data.remote

import android.util.Base64
import java.security.SecureRandom

/**
 * Pure-Kotlin implementation of LibSodium crypto_box_seal (X25519 + BLAKE2b-192 + XSalsa20-Poly1305)
 * for encrypting GitHub Actions repository secrets directly against GitHub's public key API.
 */
object GitHubSecretEncryptor {

    private val X25519_BASEPOINT = ByteArray(32).apply { this[0] = 9 }

    fun sealForGitHub(secretValue: String, recipientPublicKeyBase64: String): String {
        val recipientPk = Base64.decode(recipientPublicKeyBase64.trim(), Base64.DEFAULT)
        require(recipientPk.size == 32) { "Invalid GitHub Actions public key length: ${recipientPk.size}" }

        val ephemeralSk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val ephemeralPk = x25519ScalarMultBase(ephemeralSk)

        val sealed = sealWithKeypair(
            message = secretValue.toByteArray(Charsets.UTF_8),
            recipientPk = recipientPk,
            ephemeralSk = ephemeralSk,
            ephemeralPk = ephemeralPk
        )
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    internal fun sealWithKeypair(
        message: ByteArray,
        recipientPk: ByteArray,
        ephemeralSk: ByteArray,
        ephemeralPk: ByteArray
    ): ByteArray {
        val nonce = blake2b24(ephemeralPk + recipientPk)
        val sharedSecret = x25519ScalarMult(ephemeralSk, recipientPk)
        val symmetricKey = hsalsa20(sharedSecret, ByteArray(16))
        val boxed = xsalsa20Poly1305Encrypt(message, nonce, symmetricKey)
        return ephemeralPk + boxed
    }

    internal fun openSealedBox(sealed: ByteArray, recipientPk: ByteArray, recipientSk: ByteArray): ByteArray? {
        if (sealed.size < 48) return null
        val ephemeralPk = sealed.copyOfRange(0, 32)
        val boxed = sealed.copyOfRange(32, sealed.size)
        val nonce = blake2b24(ephemeralPk + recipientPk)
        val sharedSecret = x25519ScalarMult(recipientSk, ephemeralPk)
        val symmetricKey = hsalsa20(sharedSecret, ByteArray(16))
        return xsalsa20Poly1305Decrypt(boxed, nonce, symmetricKey)
    }

    internal fun x25519ScalarMultBase(sk: ByteArray): ByteArray = x25519ScalarMult(sk, X25519_BASEPOINT)

    // --- RFC 7748 X25519 ---
    internal fun x25519ScalarMult(scalar: ByteArray, point: ByteArray): ByteArray {
        val z = ByteArray(32)
        System.arraycopy(scalar, 0, z, 0, 32)
        z[0] = (z[0].toInt() and 248).toByte()
        z[31] = (z[31].toInt() and 127).toByte()
        z[31] = (z[31].toInt() or 64).toByte()

        val x = LongArray(16)
        unpack25519(x, point)
        val a = LongArray(16)
        val b = LongArray(16).apply { System.arraycopy(x, 0, this, 0, 16) }
        val c = LongArray(16)
        val d = LongArray(16)
        a[0] = 1
        d[0] = 1

        val e = LongArray(16)
        val f = LongArray(16)

        for (i in 254 downTo 0) {
            val r = (z[i ushr 3].toInt() ushr (i and 7)) and 1
            sel25519(a, b, r)
            sel25519(c, d, r)
            add25519(e, a, c)
            sub25519(a, a, c)
            add25519(c, b, d)
            sub25519(b, b, d)
            mult25519(d, e, e)
            mult25519(f, a, a)
            mult25519(a, c, a)
            mult25519(c, b, e)
            add25519(e, a, c)
            sub25519(a, a, c)
            mult25519(b, a, a)
            sub25519(c, d, f)
            mult25519(a, c, longArrayOf(0xdb41, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
            add25519(a, a, d)
            mult25519(c, c, a)
            mult25519(a, d, f)
            mult25519(d, b, x)
            System.arraycopy(e, 0, b, 0, 16)
            // Wait: b = e^2, so compute b = e*e cleanly
            mult25519(b, e, e)
            sel25519(a, b, r)
            sel25519(c, d, r)
        }

        val inv = LongArray(16)
        inv25519(inv, c)
        val res = LongArray(16)
        mult25519(res, a, inv)
        val out = ByteArray(32)
        pack25519(out, res)
        return out
    }

    private fun unpack25519(o: LongArray, n: ByteArray) {
        for (i in 0 until 16) {
            o[i] = ((n[2 * i].toInt() and 0xFF) + ((n[2 * i + 1].toInt() and 0xFF) shl 8)).toLong()
        }
        o[15] = o[15] and 0x7FFF
    }

    private fun pack25519(o: ByteArray, n: LongArray) {
        val t = n.copyOf()
        car25519(t)
        car25519(t)
        car25519(t)
        val m = LongArray(16)
        for (j in 0 until 2) {
            m[0] = t[0] - 0xffed
            for (i in 1 until 15) {
                m[i] = t[i] - 0xffff - ((m[i - 1] shr 16) and 1)
                m[i - 1] = m[i - 1] and 0xffff
            }
            m[15] = t[15] - 0x7fff - ((m[14] shr 16) and 1)
            val b = ((m[15] shr 16) and 1).toInt()
            m[14] = m[14] and 0xffff
            sel25519(t, m, 1 - b)
        }
        for (i in 0 until 16) {
            o[2 * i] = (t[i] and 0xff).toByte()
            o[2 * i + 1] = ((t[i] shr 8) and 0xff).toByte()
        }
    }

    private fun car25519(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            o[(i + 1) * (if (i < 15) 1 else 0)] += c - 1 + 37 * (c - 1) * (if (i == 15) 1 else 0)
            o[i] -= c shl 16
        }
    }

    private fun sel25519(p: LongArray, q: LongArray, b: Int) {
        val c = (b - 1).inv().toLong()
        for (i in 0 until 16) {
            val t = c and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun add25519(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] + b[i]
    }

    private fun sub25519(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] - b[i]
    }

    private fun mult25519(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until 16) {
            for (j in 0 until 16) {
                t[i + j] += a[i] * b[j]
            }
        }
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        for (i in 0 until 16) o[i] = t[i]
        car25519(o)
        car25519(o)
    }

    private fun inv25519(o: LongArray, i: LongArray) {
        val c = i.copyOf()
        for (a in 253 downTo 0) {
            mult25519(c, c, c)
            if (a != 2 && a != 4) mult25519(c, c, i)
        }
        System.arraycopy(c, 0, o, 0, 16)
    }

    // --- BLAKE2b-192 (24 bytes, unkeyed) ---
    internal fun blake2b24(input: ByteArray): ByteArray {
        val iv = longArrayOf(
            0x6a09e667f3bcc908L, -0x4498517a7b3558c5L, 0x3c6ef372fe94f82bL, -0x5ab00ac5a0e2c90fL,
            0x510e527fade682d1L, -0x64fa9773d4c193e1L, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L
        )
        val sigma = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
            intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
            intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
            intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
            intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
            intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
            intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
            intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
            intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3)
        )

        val h = iv.copyOf()
        h[0] = h[0] xor (0x01010000L or 24L) // digest length = 24

        val blockCount = ((input.size + 127) / 128).coerceAtLeast(1)
        var t0 = 0L
        for (blk in 0 until blockCount) {
            val isLast = blk == blockCount - 1
            val start = blk * 128
            val end = minOf(start + 128, input.size)
            val chunkLen = (end - start).coerceAtLeast(0)
            t0 += chunkLen.toLong()

            val block = ByteArray(128)
            if (chunkLen > 0) System.arraycopy(input, start, block, 0, chunkLen)

            val m = LongArray(16) { i -> load64Le(block, i * 8) }
            val v = LongArray(16)
            System.arraycopy(h, 0, v, 0, 8)
            System.arraycopy(iv, 0, v, 8, 8)
            v[12] = v[12] xor t0
            if (isLast) v[14] = v[14] xor -1L

            fun g(r: Int, a: Int, b: Int, c: Int, d: Int, x: Int, y: Int) {
                v[a] = v[a] + v[b] + m[sigma[r][x]]
                v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
                v[c] = v[c] + v[d]
                v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
                v[a] = v[a] + v[b] + m[sigma[r][y]]
                v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
                v[c] = v[c] + v[d]
                v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
            }

            for (r in 0 until 12) {
                g(r, 0, 4, 8, 12, 0, 1)
                g(r, 1, 5, 9, 13, 2, 3)
                g(r, 2, 6, 10, 14, 4, 5)
                g(r, 3, 7, 11, 15, 6, 7)
                g(r, 0, 5, 10, 15, 8, 9)
                g(r, 1, 6, 11, 12, 10, 11)
                g(r, 2, 7, 8, 13, 12, 13)
                g(r, 3, 4, 9, 14, 14, 15)
            }
            for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
        }

        val out = ByteArray(24)
        for (i in 0 until 3) store64Le(out, i * 8, h[i])
        return out
    }

    // --- HSalsa20 + XSalsa20 + Poly1305 ---
    private val SIGMA = "expand 32-byte k".toByteArray(Charsets.US_ASCII)

    private fun salsaCore(inp: IntArray, hsalsa: Boolean): IntArray {
        val x = inp.copyOf()
        for (i in 0 until 10) {
            x[4] = x[4] xor Integer.rotateLeft(x[0] + x[12], 7)
            x[8] = x[8] xor Integer.rotateLeft(x[4] + x[0], 9)
            x[12] = x[12] xor Integer.rotateLeft(x[8] + x[4], 13)
            x[0] = x[0] xor Integer.rotateLeft(x[12] + x[8], 18)

            x[9] = x[9] xor Integer.rotateLeft(x[5] + x[1], 7)
            x[13] = x[13] xor Integer.rotateLeft(x[9] + x[5], 9)
            x[1] = x[1] xor Integer.rotateLeft(x[13] + x[9], 13)
            x[5] = x[5] xor Integer.rotateLeft(x[1] + x[13], 18)

            x[14] = x[14] xor Integer.rotateLeft(x[10] + x[6], 7)
            x[2] = x[2] xor Integer.rotateLeft(x[14] + x[10], 9)
            x[6] = x[6] xor Integer.rotateLeft(x[2] + x[14], 13)
            x[10] = x[10] xor Integer.rotateLeft(x[6] + x[2], 18)

            x[3] = x[3] xor Integer.rotateLeft(x[15] + x[11], 7)
            x[7] = x[7] xor Integer.rotateLeft(x[3] + x[15], 9)
            x[11] = x[11] xor Integer.rotateLeft(x[7] + x[3], 13)
            x[15] = x[15] xor Integer.rotateLeft(x[11] + x[7], 18)

            x[1] = x[1] xor Integer.rotateLeft(x[0] + x[3], 7)
            x[2] = x[2] xor Integer.rotateLeft(x[1] + x[0], 9)
            x[3] = x[3] xor Integer.rotateLeft(x[2] + x[1], 13)
            x[0] = x[0] xor Integer.rotateLeft(x[3] + x[2], 18)

            x[6] = x[6] xor Integer.rotateLeft(x[5] + x[4], 7)
            x[7] = x[7] xor Integer.rotateLeft(x[6] + x[5], 9)
            x[4] = x[4] xor Integer.rotateLeft(x[7] + x[6], 13)
            x[5] = x[5] xor Integer.rotateLeft(x[4] + x[7], 18)

            x[11] = x[11] xor Integer.rotateLeft(x[10] + x[9], 7)
            x[8] = x[8] xor Integer.rotateLeft(x[11] + x[10], 9)
            x[9] = x[9] xor Integer.rotateLeft(x[8] + x[11], 13)
            x[10] = x[10] xor Integer.rotateLeft(x[9] + x[8], 18)

            x[12] = x[12] xor Integer.rotateLeft(x[15] + x[14], 7)
            x[13] = x[13] xor Integer.rotateLeft(x[12] + x[15], 9)
            x[14] = x[14] xor Integer.rotateLeft(x[13] + x[12], 13)
            x[15] = x[15] xor Integer.rotateLeft(x[14] + x[13], 18)
        }
        return if (hsalsa) {
            intArrayOf(x[0], x[5], x[10], x[15], x[6], x[7], x[8], x[9])
        } else {
            IntArray(16) { i -> x[i] + inp[i] }
        }
    }

    private fun hsalsa20(key: ByteArray, input16: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = load32Le(SIGMA, 0)
        state[1] = load32Le(key, 0)
        state[2] = load32Le(key, 4)
        state[3] = load32Le(key, 8)
        state[4] = load32Le(key, 12)
        state[5] = load32Le(SIGMA, 4)
        state[6] = load32Le(input16, 0)
        state[7] = load32Le(input16, 4)
        state[8] = load32Le(input16, 8)
        state[9] = load32Le(input16, 12)
        state[10] = load32Le(SIGMA, 8)
        state[11] = load32Le(key, 16)
        state[12] = load32Le(key, 20)
        state[13] = load32Le(key, 24)
        state[14] = load32Le(key, 28)
        state[15] = load32Le(SIGMA, 12)

        val res = salsaCore(state, hsalsa = true)
        val out = ByteArray(32)
        for (i in 0 until 8) store32Le(out, i * 4, res[i])
        return out
    }

    private fun xsalsa20StreamXor(input: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        val subkey = hsalsa20(key32, nonce24.copyOfRange(0, 16))
        val subNonce = nonce24.copyOfRange(16, 24)
        val out = ByteArray(input.size)
        var counter = 0L
        var offset = 0
        while (offset < input.size) {
            val state = IntArray(16)
            state[0] = load32Le(SIGMA, 0)
            state[1] = load32Le(subkey, 0)
            state[2] = load32Le(subkey, 4)
            state[3] = load32Le(subkey, 8)
            state[4] = load32Le(subkey, 12)
            state[5] = load32Le(SIGMA, 4)
            state[6] = load32Le(subNonce, 0)
            state[7] = load32Le(subNonce, 4)
            state[8] = (counter and 0xFFFFFFFFL).toInt()
            state[9] = ((counter ushr 32) and 0xFFFFFFFFL).toInt()
            state[10] = load32Le(SIGMA, 8)
            state[11] = load32Le(subkey, 16)
            state[12] = load32Le(subkey, 20)
            state[13] = load32Le(subkey, 24)
            state[14] = load32Le(subkey, 28)
            state[15] = load32Le(SIGMA, 12)

            val blockWords = salsaCore(state, hsalsa = false)
            val keystream = ByteArray(64)
            for (i in 0 until 16) store32Le(keystream, i * 4, blockWords[i])

            val len = minOf(64, input.size - offset)
            for (i in 0 until len) {
                out[offset + i] = (input[offset + i].toInt() xor keystream[i].toInt()).toByte()
            }
            offset += len
            counter++
        }
        return out
    }

    private fun xsalsa20Poly1305Encrypt(message: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        val padded = ByteArray(32 + message.size)
        System.arraycopy(message, 0, padded, 32, message.size)
        val stream = xsalsa20StreamXor(padded, nonce24, key32)
        val polyKey = stream.copyOfRange(0, 32)
        val ciphertext = stream.copyOfRange(32, stream.size)
        val tag = poly1305Mac(ciphertext, polyKey)
        return tag + ciphertext
    }

    private fun xsalsa20Poly1305Decrypt(boxed: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray? {
        if (boxed.size < 16) return null
        val tag = boxed.copyOfRange(0, 16)
        val ciphertext = boxed.copyOfRange(16, boxed.size)
        val polyKey = xsalsa20StreamXor(ByteArray(32), nonce24, key32)
        val expected = poly1305Mac(ciphertext, polyKey)
        var diff = 0
        for (i in 0 until 16) diff = diff or (tag[i].toInt() xor expected[i].toInt())
        if (diff != 0) return null

        val padded = ByteArray(32 + ciphertext.size)
        System.arraycopy(ciphertext, 0, padded, 32, ciphertext.size)
        val plain = xsalsa20StreamXor(padded, nonce24, key32)
        return plain.copyOfRange(32, plain.size)
    }

    private fun poly1305Mac(message: ByteArray, key32: ByteArray): ByteArray {
        val rBytes = key32.copyOfRange(0, 16)
        rBytes[3] = (rBytes[3].toInt() and 15).toByte()
        rBytes[7] = (rBytes[7].toInt() and 15).toByte()
        rBytes[11] = (rBytes[11].toInt() and 15).toByte()
        rBytes[15] = (rBytes[15].toInt() and 15).toByte()
        rBytes[4] = (rBytes[4].toInt() and 252).toByte()
        rBytes[8] = (rBytes[8].toInt() and 252).toByte()
        rBytes[12] = (rBytes[12].toInt() and 252).toByte()

        val r = java.math.BigInteger(1, rBytes.reversedArray())
        val s = java.math.BigInteger(1, key32.copyOfRange(16, 32).reversedArray())
        val p = java.math.BigInteger.ONE.shiftLeft(130).subtract(java.math.BigInteger.valueOf(5))

        var acc = java.math.BigInteger.ZERO
        var offset = 0
        while (offset < message.size) {
            val len = minOf(16, message.size - offset)
            val chunk = ByteArray(len + 1)
            System.arraycopy(message, offset, chunk, 0, len)
            chunk[len] = 1
            val n = java.math.BigInteger(1, chunk.reversedArray())
            acc = acc.add(n).multiply(r).mod(p)
            offset += len
        }
        acc = acc.add(s)
        val accLe = acc.toByteArray().reversedArray()
        val tag = ByteArray(16)
        System.arraycopy(accLe, 0, tag, 0, minOf(16, accLe.size))
        return tag
    }

    private fun load32Le(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun store32Le(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
        b[o + 2] = ((v ushr 16) and 0xFF).toByte()
        b[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun load64Le(b: ByteArray, o: Int): Long =
        (load32Le(b, o).toLong() and 0xFFFFFFFFL) or
            ((load32Le(b, o + 4).toLong() and 0xFFFFFFFFL) shl 32)

    private fun store64Le(b: ByteArray, o: Int, v: Long) {
        store32Le(b, o, (v and 0xFFFFFFFFL).toInt())
        store32Le(b, o + 4, ((v ushr 32) and 0xFFFFFFFFL).toInt())
    }
}
