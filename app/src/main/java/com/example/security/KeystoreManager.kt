package com.example.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface DeviceKeyWrapper {
    fun wrap(data: ByteArray): ByteArray
    fun unwrap(blob: ByteArray): ByteArray
    fun deleteKey()
}

/**
 * Manages two distinct Android Keystore AES-256-GCM keys:
 * 1) Device-bound key (no auth required) used as the second wrap layer around the PIN-wrapped DEK.
 * 2) Biometric-bound key (BIOMETRIC_STRONG required, invalidated when fingerprints change).
 */
class KeystoreManager : DeviceKeyWrapper {

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun wrap(data: ByteArray): ByteArray {
        val key = getOrCreateDeviceKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(data)
        return CryptoEngine.packBlob(iv, ciphertext)
    }

    override fun unwrap(blob: ByteArray): ByteArray {
        val key = keyStore().getKey(DEVICE_KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Device keystore key missing")
        val (iv, ciphertext) = CryptoEngine.unpackBlob(blob)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(CryptoEngine.GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    override fun deleteKey() {
        val ks = keyStore()
        if (ks.containsAlias(DEVICE_KEY_ALIAS)) {
            ks.deleteEntry(DEVICE_KEY_ALIAS)
        }
    }

    private fun getOrCreateDeviceKey(): SecretKey {
        val ks = keyStore()
        (ks.getKey(DEVICE_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val spec = KeyGenParameterSpec.Builder(
            DEVICE_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    fun createBiometricEncryptCipher(): Cipher {
        deleteBiometricKey()
        val specBuilder = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            specBuilder.setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG,
            )
        }

        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(specBuilder.build())
            generateKey()
        }

        return Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    /**
     * Returns a Cipher initialized for decrypting the biometric-wrapped DEK,
     * or throws KeyPermanentlyInvalidatedException if enrolled fingerprints changed.
     */
    fun createBiometricDecryptCipher(wrappedBlob: ByteArray): Cipher {
        val key = keyStore().getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey
            ?: throw KeyPermanentlyInvalidatedException("Biometric key missing")
        val (iv, _) = CryptoEngine.unpackBlob(wrappedBlob)
        return try {
            Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(CryptoEngine.GCM_TAG_BITS, iv))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteBiometricKey()
            throw e
        }
    }

    fun deleteBiometricKey() {
        runCatching {
            val ks = keyStore()
            if (ks.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                ks.deleteEntry(BIOMETRIC_KEY_ALIAS)
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val DEVICE_KEY_ALIAS = "card_rakho_device_wrap_key"
        private const val BIOMETRIC_KEY_ALIAS = "card_rakho_biometric_wrap_key"
    }
}
