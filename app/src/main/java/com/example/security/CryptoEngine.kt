package com.example.security

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure AES-256-GCM and PBKDF2-HMAC-SHA256 primitives.
 * Encrypted blob format: [version: 1 byte (0x01)] [iv: 12 bytes] [ciphertext + 16-byte GCM tag]
 */
object CryptoEngine {
    const val BLOB_VERSION: Byte = 0x01
    const val AES_KEY_BYTES = 32
    const val GCM_IV_BYTES = 12
    const val GCM_TAG_BITS = 128
    const val SALT_BYTES = 16
    const val PIN_PBKDF2_ITERATIONS = 120_000
    const val BACKUP_PBKDF2_ITERATIONS = 200_000

    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"

    private val secureRandom = SecureRandom()

    fun generateDataKey(): ByteArray = ByteArray(AES_KEY_BYTES).also(secureRandom::nextBytes)

    fun generateSalt(): ByteArray = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)

    fun deriveKey(secret: CharArray, salt: ByteArray, iterations: Int = PIN_PBKDF2_ITERATIONS): SecretKey {
        val spec = PBEKeySpec(secret, salt, iterations, AES_KEY_BYTES * 8)
        val raw = try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            SecretKeySpec(raw, "AES")
        } finally {
            raw.fill(0)
        }
    }

    fun encrypt(plaintext: ByteArray, keyBytes: ByteArray): ByteArray {
        val key = SecretKeySpec(keyBytes, "AES")
        return encryptWithKey(plaintext, key)
    }

    fun decrypt(blob: ByteArray, keyBytes: ByteArray): ByteArray {
        val key = SecretKeySpec(keyBytes, "AES")
        return decryptWithKey(blob, key)
    }

    fun encryptWithKey(plaintext: ByteArray, key: SecretKey): ByteArray {
        val iv = ByteArray(GCM_IV_BYTES).also(secureRandom::nextBytes)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return packBlob(iv, ciphertext)
    }

    fun decryptWithKey(blob: ByteArray, key: SecretKey): ByteArray {
        val (iv, ciphertext) = unpackBlob(blob)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun packBlob(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val out = ByteArray(1 + iv.size + ciphertext.size)
        out[0] = BLOB_VERSION
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(ciphertext, 0, out, 1 + iv.size, ciphertext.size)
        return out
    }

    fun unpackBlob(blob: ByteArray): Pair<ByteArray, ByteArray> {
        require(blob.size > 1 + GCM_IV_BYTES + (GCM_TAG_BITS / 8)) {
            "Encrypted blob is too short"
        }
        require(blob[0] == BLOB_VERSION) {
            "Unsupported encrypted blob version"
        }
        val iv = blob.copyOfRange(1, 1 + GCM_IV_BYTES)
        val ciphertext = blob.copyOfRange(1 + GCM_IV_BYTES, blob.size)
        return iv to ciphertext
    }

    fun encryptString(value: String, keyBytes: ByteArray): ByteArray =
        encrypt(value.toByteArray(Charsets.UTF_8), keyBytes)

    fun decryptString(blob: ByteArray, keyBytes: ByteArray): String =
        String(decrypt(blob, keyBytes), Charsets.UTF_8)

    fun wipe(bytes: ByteArray?) {
        bytes?.fill(0)
    }

    fun wipe(chars: CharArray?) {
        chars?.fill('\u0000')
    }
}
