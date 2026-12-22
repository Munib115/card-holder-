package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64

enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    URDU("ur");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

enum class AppThemeMode(val code: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromCode(code: String?): AppThemeMode =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

enum class AutoLockTimeout(val millis: Long) {
    IMMEDIATE(0L),
    SECONDS_30(30_000L),
    MINUTE_1(60_000L),
    MINUTES_5(300_000L);

    companion object {
        fun fromMillis(ms: Long): AutoLockTimeout =
            entries.firstOrNull { it.millis == ms } ?: IMMEDIATE
    }
}

/**
 * Stores non-sensitive UI preferences and wrapped key metadata only.
 * No plain PIN, plain data key, or card data is ever stored here.
 */
class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isSetupComplete: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETE, false)
        set(value) = prefs.edit().putBoolean(KEY_SETUP_COMPLETE, value).apply()

    var language: AppLanguage
        get() = AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.code))
        set(value) = prefs.edit().putString(KEY_LANGUAGE, value.code).apply()

    var themeMode: AppThemeMode
        get() = AppThemeMode.fromCode(prefs.getString(KEY_THEME, AppThemeMode.SYSTEM.code))
        set(value) = prefs.edit().putString(KEY_THEME, value.code).apply()

    var autoLockTimeout: AutoLockTimeout
        get() = AutoLockTimeout.fromMillis(
            prefs.getLong(KEY_AUTO_LOCK_MS, AutoLockTimeout.IMMEDIATE.millis)
        )
        set(value) = prefs.edit().putLong(KEY_AUTO_LOCK_MS, value.millis).apply()

    var pinSalt: ByteArray?
        get() = getBytes(KEY_PIN_SALT)
        set(value) = putBytes(KEY_PIN_SALT, value)

    /** DEK wrapped by PBKDF2(PIN, salt), then wrapped again by device-bound Keystore key. */
    var pinWrappedDek: ByteArray?
        get() = getBytes(KEY_PIN_WRAPPED_DEK)
        set(value) = putBytes(KEY_PIN_WRAPPED_DEK, value)

    /** DEK wrapped by biometric-bound Keystore key (AES-GCM blob: version|iv|ciphertext+tag). */
    var biometricWrappedDek: ByteArray?
        get() = getBytes(KEY_BIO_WRAPPED_DEK)
        set(value) = putBytes(KEY_BIO_WRAPPED_DEK, value)

    var biometricEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIO_ENABLED, false) && biometricWrappedDek != null
        set(value) = prefs.edit().putBoolean(KEY_BIO_ENABLED, value).apply()

    var biometricInvalidatedNotice: Boolean
        get() = prefs.getBoolean(KEY_BIO_INVALIDATED, false)
        set(value) = prefs.edit().putBoolean(KEY_BIO_INVALIDATED, value).apply()

    var failedPinAttempts: Int
        get() = prefs.getInt(KEY_FAILED_PIN_ATTEMPTS, 0)
        set(value) = prefs.edit().putInt(KEY_FAILED_PIN_ATTEMPTS, value).apply()

    var pinLockoutUntilEpochMs: Long
        get() = prefs.getLong(KEY_PIN_LOCKOUT_UNTIL, 0L)
        set(value) = prefs.edit().putLong(KEY_PIN_LOCKOUT_UNTIL, value).apply()

    var pinLockoutSetAtEpochMs: Long
        get() = prefs.getLong(KEY_PIN_LOCKOUT_SET_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_PIN_LOCKOUT_SET_AT, value).apply()

    fun savePinMaterial(salt: ByteArray, wrappedDek: ByteArray) {
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_WRAPPED_DEK, Base64.encodeToString(wrappedDek, Base64.NO_WRAP))
            .putBoolean(KEY_SETUP_COMPLETE, true)
            .commit()
    }

    fun saveBiometricMaterial(wrappedDek: ByteArray) {
        prefs.edit()
            .putString(KEY_BIO_WRAPPED_DEK, Base64.encodeToString(wrappedDek, Base64.NO_WRAP))
            .putBoolean(KEY_BIO_ENABLED, true)
            .putBoolean(KEY_BIO_INVALIDATED, false)
            .commit()
    }

    fun clearBiometricMaterial(markInvalidated: Boolean) {
        prefs.edit()
            .remove(KEY_BIO_WRAPPED_DEK)
            .putBoolean(KEY_BIO_ENABLED, false)
            .putBoolean(KEY_BIO_INVALIDATED, markInvalidated)
            .commit()
    }

    fun resetPinFailures() {
        prefs.edit()
            .putInt(KEY_FAILED_PIN_ATTEMPTS, 0)
            .putLong(KEY_PIN_LOCKOUT_UNTIL, 0L)
            .putLong(KEY_PIN_LOCKOUT_SET_AT, 0L)
            .commit()
    }

    fun recordPinFailure(attempts: Int, lockoutUntilMs: Long, setAtMs: Long) {
        prefs.edit()
            .putInt(KEY_FAILED_PIN_ATTEMPTS, attempts)
            .putLong(KEY_PIN_LOCKOUT_UNTIL, lockoutUntilMs)
            .putLong(KEY_PIN_LOCKOUT_SET_AT, setAtMs)
            .commit()
    }

    fun clearAllPreservingAppearance() {
        val lang = language
        val theme = themeMode
        prefs.edit().clear().commit()
        language = lang
        themeMode = theme
    }

    private fun getBytes(key: String): ByteArray? {
        val encoded = prefs.getString(key, null) ?: return null
        return runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull()
    }

    private fun putBytes(key: String, value: ByteArray?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key)
        else editor.putString(key, Base64.encodeToString(value, Base64.NO_WRAP))
        editor.commit()
    }

    companion object {
        private const val PREFS_NAME = "card_rakho_prefs"
        private const val KEY_SETUP_COMPLETE = "setup_complete"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_AUTO_LOCK_MS = "auto_lock_ms"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_WRAPPED_DEK = "pin_wrapped_dek"
        private const val KEY_BIO_WRAPPED_DEK = "bio_wrapped_dek"
        private const val KEY_BIO_ENABLED = "bio_enabled"
        private const val KEY_BIO_INVALIDATED = "bio_invalidated"
        private const val KEY_FAILED_PIN_ATTEMPTS = "failed_pin_attempts"
        private const val KEY_PIN_LOCKOUT_UNTIL = "pin_lockout_until"
        private const val KEY_PIN_LOCKOUT_SET_AT = "pin_lockout_set_at"
    }
}
