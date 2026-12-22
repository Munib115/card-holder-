package com.example.security

import android.content.Context
import android.content.pm.PackageManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import javax.crypto.Cipher

enum class BiometricAvailability {
    AVAILABLE,
    NOT_ENROLLED,
    UNAVAILABLE,
}

/**
 * BiometricPrompt wrapper enforcing BIOMETRIC_STRONG only (never BIOMETRIC_WEAK)
 * and requiring a live CryptoObject-backed Cipher for both setup and unlock.
 */
object BiometricHelper {

    const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG

    fun checkAvailability(context: Context): BiometricAvailability {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NOT_ENROLLED
            else -> BiometricAvailability.UNAVAILABLE
        }
    }

    /**
     * Checks if the device advertises fingerprint hardware.
     * Note: We still enforce BIOMETRIC_STRONG; on devices where the OEM classifies
     * face unlock as strong, the Android system prompt may still offer it.
     */
    fun hasFingerprintHardware(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)

    fun authenticate(
        activity: FragmentActivity,
        cipher: Cipher,
        subtitleRes: Int,
        onSuccess: (Cipher) -> Unit,
        onCancelledOrPin: () -> Unit,
        onError: (isLockout: Boolean, message: String?) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val authedCipher = result.cryptoObject?.cipher
                if (authedCipher != null) {
                    onSuccess(authedCipher)
                } else {
                    onError(false, activity.getString(R.string.lock_biometric_failed))
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_CANCELED -> onCancelledOrPin()

                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                        onError(true, activity.getString(R.string.lock_biometric_lockout))

                    else -> onError(false, activity.getString(R.string.lock_biometric_failed))
                }
            }

            override fun onAuthenticationFailed() {
                // System prompt stays open and allows retry; never unlock here.
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.fingerprint_prompt_title))
            .setSubtitle(activity.getString(subtitleRes))
            .setNegativeButtonText(activity.getString(R.string.fingerprint_prompt_negative))
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()

        BiometricPrompt(activity, executor, callback)
            .authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))
    }
}
