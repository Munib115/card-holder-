package com.example.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import com.example.data.AppPreferences
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher

sealed interface PinUnlockResult {
    data class Success(val dek: ByteArray) : PinUnlockResult
    data class WrongPin(val remainingWaitMs: Long, val attempts: Int) : PinUnlockResult
    data class LockedOut(val remainingWaitMs: Long) : PinUnlockResult
    data object NotConfigured : PinUnlockResult
}

sealed interface BiometricCipherResult {
    data class Ready(val cipher: Cipher) : BiometricCipherResult
    data object Invalidated : BiometricCipherResult
    data object Unavailable : BiometricCipherResult
}

/**
 * Orchestrates DEK generation, dual key wrapping (PIN+device Keystore, and Biometric Keystore),
 * increasing wrong-PIN lockout persisted across restarts, and key invalidation recovery.
 */
class VaultKeyManager(
    private val prefs: AppPreferences,
    private val keystoreManager: KeystoreManager,
    private val deviceWrapper: DeviceKeyWrapper = keystoreManager,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    fun isSetupComplete(): Boolean =
        prefs.isSetupComplete && prefs.pinSalt != null && prefs.pinWrappedDek != null

    /**
     * Generates a fresh random 256-bit DEK and wraps it using PBKDF2(PIN, salt) + device Keystore key.
     * Returns the raw DEK in memory for the active session.
     */
    fun setupWithPin(pin: CharArray): ByteArray {
        require(pin.size == PIN_LENGTH) { "PIN must be $PIN_LENGTH digits" }
        val dek = CryptoEngine.generateDataKey()
        val salt = CryptoEngine.generateSalt()
        val wrapped = wrapDekWithPinAndDevice(dek, pin, salt)
        prefs.savePinMaterial(salt, wrapped)
        prefs.resetPinFailures()
        prefs.clearBiometricMaterial(markInvalidated = false)
        keystoreManager.deleteBiometricKey()
        return dek
    }

    fun getRemainingLockoutMs(): Long {
        val until = prefs.pinLockoutUntilEpochMs
        if (until <= 0L) return 0L
        val now = clockMs()
        val setAt = prefs.pinLockoutSetAtEpochMs
        // Guard against backward device clock manipulation locking out indefinitely
        if (setAt > 0L && now < setAt) {
            val clampedDuration = (until - setAt).coerceIn(0L, MAX_LOCKOUT_MS)
            prefs.recordPinFailure(prefs.failedPinAttempts, now + clampedDuration, now)
            return clampedDuration
        }
        val remaining = until - now
        return if (remaining > 0L) remaining else 0L
    }

    fun unlockWithPin(pin: CharArray): PinUnlockResult {
        val salt = prefs.pinSalt ?: return PinUnlockResult.NotConfigured
        val doubleWrapped = prefs.pinWrappedDek ?: return PinUnlockResult.NotConfigured

        val waitRemaining = getRemainingLockoutMs()
        if (waitRemaining > 0L) {
            return PinUnlockResult.LockedOut(waitRemaining)
        }

        return try {
            val pinWrapped = deviceWrapper.unwrap(doubleWrapped)
            val pinKey = CryptoEngine.deriveKey(pin, salt)
            val dek = try {
                CryptoEngine.decryptWithKey(pinWrapped, pinKey)
            } finally {
                CryptoEngine.wipe(pinWrapped)
            }
            prefs.resetPinFailures()
            PinUnlockResult.Success(dek)
        } catch (_: AEADBadTagException) {
            handleFailedAttempt()
        } catch (_: Exception) {
            handleFailedAttempt()
        }
    }

    private fun handleFailedAttempt(): PinUnlockResult.WrongPin {
        val attempts = prefs.failedPinAttempts + 1
        val delayMs = calculateBackoffMs(attempts)
        val now = clockMs()
        val until = if (delayMs > 0L) now + delayMs else 0L
        prefs.recordPinFailure(attempts, until, if (delayMs > 0L) now else 0L)
        return PinUnlockResult.WrongPin(remainingWaitMs = delayMs, attempts = attempts)
    }

    fun changePin(currentPin: CharArray, newPin: CharArray, activeDek: ByteArray): PinUnlockResult {
        require(newPin.size == PIN_LENGTH) { "PIN must be $PIN_LENGTH digits" }
        val verify = unlockWithPin(currentPin)
        if (verify !is PinUnlockResult.Success) {
            return verify
        }
        CryptoEngine.wipe(verify.dek)

        val newSalt = CryptoEngine.generateSalt()
        val newWrapped = wrapDekWithPinAndDevice(activeDek, newPin, newSalt)
        prefs.savePinMaterial(newSalt, newWrapped)
        prefs.resetPinFailures()
        return PinUnlockResult.Success(activeDek.copyOf())
    }

    fun prepareBiometricEncryptCipher(): BiometricCipherResult =
        try {
            BiometricCipherResult.Ready(keystoreManager.createBiometricEncryptCipher())
        } catch (_: Exception) {
            BiometricCipherResult.Unavailable
        }

    fun finishEnableBiometric(authenticatedCipher: Cipher, activeDek: ByteArray): Boolean =
        try {
            val iv = authenticatedCipher.iv
            val ciphertext = authenticatedCipher.doFinal(activeDek)
            val blob = CryptoEngine.packBlob(iv, ciphertext)
            prefs.saveBiometricMaterial(blob)
            true
        } catch (_: Exception) {
            prefs.clearBiometricMaterial(markInvalidated = false)
            keystoreManager.deleteBiometricKey()
            false
        }

    fun prepareBiometricDecryptCipher(): BiometricCipherResult {
        val wrapped = prefs.biometricWrappedDek ?: return BiometricCipherResult.Unavailable
        return try {
            BiometricCipherResult.Ready(keystoreManager.createBiometricDecryptCipher(wrapped))
        } catch (_: KeyPermanentlyInvalidatedException) {
            prefs.clearBiometricMaterial(markInvalidated = true)
            BiometricCipherResult.Invalidated
        } catch (_: Exception) {
            BiometricCipherResult.Unavailable
        }
    }

    fun finishUnlockWithBiometric(authenticatedCipher: Cipher): ByteArray? {
        val wrapped = prefs.biometricWrappedDek ?: return null
        return try {
            val (_, ciphertext) = CryptoEngine.unpackBlob(wrapped)
            val dek = authenticatedCipher.doFinal(ciphertext)
            prefs.resetPinFailures()
            dek
        } catch (_: KeyPermanentlyInvalidatedException) {
            prefs.clearBiometricMaterial(markInvalidated = true)
            null
        } catch (_: Exception) {
            null
        }
    }

    fun disableBiometric() {
        prefs.clearBiometricMaterial(markInvalidated = false)
        keystoreManager.deleteBiometricKey()
    }

    fun consumeBiometricInvalidatedNotice(): Boolean {
        val value = prefs.biometricInvalidatedNotice
        if (value) prefs.biometricInvalidatedNotice = false
        return value
    }

    fun eraseAllKeys() {
        keystoreManager.deleteBiometricKey()
        deviceWrapper.deleteKey()
        prefs.clearAllPreservingAppearance()
    }

    private fun wrapDekWithPinAndDevice(dek: ByteArray, pin: CharArray, salt: ByteArray): ByteArray {
        val pinKey = CryptoEngine.deriveKey(pin, salt)
        val pinWrapped = CryptoEngine.encryptWithKey(dek, pinKey)
        return try {
            deviceWrapper.wrap(pinWrapped)
        } finally {
            CryptoEngine.wipe(pinWrapped)
        }
    }

    companion object {
        const val PIN_LENGTH = 6
        private const val MAX_LOCKOUT_MS = 30 * 60 * 1000L

        /**
         * Backoff delay schedule persisted across restarts.
         * Allows two honest typos, then increases on every wrong attempt.
         */
        fun calculateBackoffMs(attempts: Int): Long = when {
            attempts <= 2 -> 0L
            attempts == 3 -> 5_000L
            attempts == 4 -> 15_000L
            attempts == 5 -> 30_000L
            attempts == 6 -> 60_000L
            attempts == 7 -> 180_000L
            attempts == 8 -> 300_000L
            attempts == 9 -> 900_000L
            else -> MAX_LOCKOUT_MS
        }
    }
}
