package com.example.data

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Exact Kotlin implementation of xopener.html's LMENC2 file encryption format:
 * - Prefix: "LMENC2:"
 * - Payload: Base64(salt[16] || iv[12] || AES-256-GCM ciphertext+tag[16])
 * - Key derivation: PBKDF2-HMAC-SHA256, password = "LinkMasterPro/dosya-anahtari/v2", 20000 iterations, 32 bytes.
 *
 * Uses a compact RFC 2898 PBKDF2-HMAC-SHA256 implementation via Mac("HmacSHA256")
 * so it works identically on all Android API levels (API 24 through 37+).
 */
object XopenerCrypto {
    const val FILE_MAGIC = "LMENC2:"
    private const val FILE_SECRET = "LinkMasterPro/dosya-anahtari/v2"
    private const val PBKDF2_ITERATIONS = 20_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    fun isEncryptedPayload(raw: String): Boolean {
        return raw.trimStart().startsWith(FILE_MAGIC)
    }

    fun encrypt(plainText: String): String {
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val keyBytes = deriveKey(FILE_SECRET.toByteArray(StandardCharsets.UTF_8), salt, PBKDF2_ITERATIONS, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherText = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))

        val combined = ByteArray(SALT_BYTES + IV_BYTES + cipherText.size)
        System.arraycopy(salt, 0, combined, 0, SALT_BYTES)
        System.arraycopy(iv, 0, combined, SALT_BYTES, IV_BYTES)
        System.arraycopy(cipherText, 0, combined, SALT_BYTES + IV_BYTES, cipherText.size)
        return FILE_MAGIC + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(payload: String): String {
        val trimmed = payload.trim()
        require(trimmed.startsWith(FILE_MAGIC)) { "LMENC2 header missing" }
        val b64 = trimmed.substring(FILE_MAGIC.length).replace("\\s+".toRegex(), "")
        val raw = Base64.decode(b64, Base64.DEFAULT)
        require(raw.size > SALT_BYTES + IV_BYTES + 16) { "Encrypted payload too short" }

        val salt = raw.copyOfRange(0, SALT_BYTES)
        val iv = raw.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val cipherText = raw.copyOfRange(SALT_BYTES + IV_BYTES, raw.size)

        val keyBytes = deriveKey(FILE_SECRET.toByteArray(StandardCharsets.UTF_8), salt, PBKDF2_ITERATIONS, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val plainBytes = cipher.doFinal(cipherText)
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    data class DecodeResult(val plainText: String, val wasEncrypted: Boolean)

    fun decodeIfNeeded(rawContent: String): DecodeResult? {
        if (!isEncryptedPayload(rawContent)) {
            return DecodeResult(plainText = rawContent, wasEncrypted = false)
        }
        return runCatching {
            DecodeResult(plainText = decrypt(rawContent), wasEncrypted = true)
        }.getOrNull()
    }

    private fun deriveKey(password: ByteArray, salt: ByteArray, iterations: Int, keyLength: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val hashLen = mac.macLength
        val blocks = (keyLength + hashLen - 1) / hashLen
        val output = ByteArray(blocks * hashLen)

        val blockIndexBytes = ByteArray(4)
        for (block in 1..blocks) {
            blockIndexBytes[0] = ((block shr 24) and 0xFF).toByte()
            blockIndexBytes[1] = ((block shr 16) and 0xFF).toByte()
            blockIndexBytes[2] = ((block shr 8) and 0xFF).toByte()
            blockIndexBytes[3] = (block and 0xFF).toByte()

            mac.reset()
            mac.update(salt)
            mac.update(blockIndexBytes)
            var u = mac.doFinal()
            val t = u.copyOf()

            for (iter in 2..iterations) {
                mac.reset()
                u = mac.doFinal(u)
                for (i in t.indices) {
                    t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, output, (block - 1) * hashLen, hashLen)
        }
        return output.copyOfRange(0, keyLength)
    }
}
