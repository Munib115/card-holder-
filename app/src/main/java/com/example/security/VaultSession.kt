package com.example.security

import com.example.data.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the decrypted 256-bit DEK only in volatile memory while the vault is unlocked.
 * Wipes the key array with zeros on lock.
 */
class VaultSession(
    private val prefs: AppPreferences,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private var activeDek: ByteArray? = null
    private var backgroundedAtMs: Long? = null
    private var externalFlowStartedAtMs: Long? = null

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    @Synchronized
    fun unlock(dek: ByteArray) {
        CryptoEngine.wipe(activeDek)
        activeDek = dek.copyOf()
        CryptoEngine.wipe(dek)
        backgroundedAtMs = null
        externalFlowStartedAtMs = null
        _isUnlocked.value = true
    }

    @Synchronized
    fun getDekOrNull(): ByteArray? = activeDek?.copyOf()

    @Synchronized
    fun lock() {
        CryptoEngine.wipe(activeDek)
        activeDek = null
        backgroundedAtMs = null
        externalFlowStartedAtMs = null
        _isUnlocked.value = false
    }

    /**
     * Marks that a system camera permission dialog, Photo Picker, or SAF document picker
     * is temporarily covering our Activity so the card draft is not lost by auto-lock.
     */
    @Synchronized
    fun beginExternalFlow() {
        externalFlowStartedAtMs = clockMs()
    }

    @Synchronized
    fun endExternalFlow() {
        externalFlowStartedAtMs = null
        backgroundedAtMs = null
    }

    @Synchronized
    fun onAppBackgrounded() {
        if (!_isUnlocked.value) return
        if (backgroundedAtMs == null) {
            backgroundedAtMs = clockMs()
        }
    }

    @Synchronized
    fun onAppForegrounded(): Boolean {
        if (!_isUnlocked.value) return false
        val now = clockMs()

        val externalStart = externalFlowStartedAtMs
        if (externalStart != null) {
            // Allow system picker / camera flows up to 3 minutes without losing the draft
            if (now - externalStart <= MAX_EXTERNAL_FLOW_GRACE_MS) {
                backgroundedAtMs = null
                return false
            }
            externalFlowStartedAtMs = null
        }

        val bgAt = backgroundedAtMs ?: return false
        backgroundedAtMs = null
        val timeoutMs = prefs.autoLockTimeout.millis
        if (now - bgAt >= timeoutMs) {
            lock()
            return true
        }
        return false
    }

    companion object {
        private const val MAX_EXTERNAL_FLOW_GRACE_MS = 3 * 60 * 1000L
    }
}
