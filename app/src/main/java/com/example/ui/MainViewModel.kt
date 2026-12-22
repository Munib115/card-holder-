package com.example.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.CardRakhoApp
import com.example.data.AppLanguage
import com.example.data.AppPreferences
import com.example.data.AppThemeMode
import com.example.data.AutoLockTimeout
import com.example.data.BackupManager
import com.example.data.CardRecord
import com.example.data.CardRepository
import com.example.data.CardSaveRequest
import com.example.security.BiometricCipherResult
import com.example.security.CryptoEngine
import com.example.security.PinUnlockResult
import com.example.security.VaultKeyManager
import com.example.security.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher

enum class AuthPhase {
    ONBOARDING_INFO,
    ONBOARDING_PIN_CREATE,
    ONBOARDING_PIN_CONFIRM,
    ONBOARDING_FINGERPRINT,
    LOCKED,
    UNLOCKED,
}

sealed interface AppDestination {
    data object Home : AppDestination
    data class CardView(val cardId: String) : AppDestination
    data class AddOrEditCard(val editCardId: String? = null) : AppDestination
    data object Settings : AppDestination
    data object ChangePin : AppDestination
}

data class LockUiState(
    val remainingWaitSeconds: Long = 0L,
    val wrongAttempts: Int = 0,
    val showPinPad: Boolean = false,
    val biometricInvalidatedNotice: Boolean = false,
    val biometricErrorMessage: String? = null,
    val isBusy: Boolean = false,
)

class MainViewModel(
    private val prefs: AppPreferences,
    private val keyManager: VaultKeyManager,
    private val session: VaultSession,
    private val repository: CardRepository,
    val backupManager: BackupManager,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _authPhase = MutableStateFlow(
        if (keyManager.isSetupComplete()) AuthPhase.LOCKED else AuthPhase.ONBOARDING_INFO
    )
    val authPhase: StateFlow<AuthPhase> = _authPhase.asStateFlow()

    private val _destination = MutableStateFlow<AppDestination>(restoreDestination())
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _language = MutableStateFlow(prefs.language)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _themeMode = MutableStateFlow(prefs.themeMode)
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _autoLockTimeout = MutableStateFlow(prefs.autoLockTimeout)
    val autoLockTimeout: StateFlow<AutoLockTimeout> = _autoLockTimeout.asStateFlow()

    private val _biometricEnabled = MutableStateFlow(prefs.biometricEnabled)
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled.asStateFlow()

    private val _lockUi = MutableStateFlow(
        LockUiState(
            remainingWaitSeconds = ceilSeconds(keyManager.getRemainingLockoutMs()),
            wrongAttempts = prefs.failedPinAttempts,
            showPinPad = !prefs.biometricEnabled,
            biometricInvalidatedNotice = prefs.biometricInvalidatedNotice,
        )
    )
    val lockUi: StateFlow<LockUiState> = _lockUi.asStateFlow()

    private val _showReEnableFingerprintDialog = MutableStateFlow(false)
    val showReEnableFingerprintDialog: StateFlow<Boolean> = _showReEnableFingerprintDialog.asStateFlow()

    private var pendingFirstPin: CharArray? = null
    private var countdownJob: Job? = null

    // In-memory draft photos surviving rotation without touching unencrypted disk storage.
    var draftFrontBitmap: android.graphics.Bitmap? = null
    var draftBackBitmap: android.graphics.Bitmap? = null
    var draftFrontModified: Boolean = false
    var draftBackModified: Boolean = false
    var draftCardKey: String? = null

    fun resetCardDraft(key: String) {
        if (draftCardKey != key) {
            clearCardDraft()
            draftCardKey = key
        }
    }

    fun clearCardDraft() {
        draftFrontBitmap = null
        draftBackBitmap = null
        draftFrontModified = false
        draftBackModified = false
        draftCardKey = null
    }

    // Tracks whether a valid biometric prompt attempt already fired during the current lock episode
    private val _biometricAutoPromptedThisLock = MutableStateFlow(false)
    val biometricAutoPromptedThisLock: StateFlow<Boolean> = _biometricAutoPromptedThisLock.asStateFlow()

    val cards: StateFlow<List<CardRecord>> = repository.observeCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        if (_authPhase.value == AuthPhase.LOCKED) {
            refreshLockoutCountdown()
        }
    }

    fun startPinCreation() {
        clearPendingPin()
        _authPhase.value = AuthPhase.ONBOARDING_PIN_CREATE
    }

    fun backToOnboardingInfo() {
        clearPendingPin()
        _authPhase.value = AuthPhase.ONBOARDING_INFO
    }

    fun backToPinCreate() {
        clearPendingPin()
        _authPhase.value = AuthPhase.ONBOARDING_PIN_CREATE
    }

    fun submitFirstPin(pin: CharArray) {
        clearPendingPin()
        pendingFirstPin = pin.copyOf()
        CryptoEngine.wipe(pin)
        _authPhase.value = AuthPhase.ONBOARDING_PIN_CONFIRM
    }

    fun confirmOnboardingPin(pin: CharArray, onResult: (Boolean) -> Unit) {
        val first = pendingFirstPin
        if (first == null || !first.contentEquals(pin)) {
            CryptoEngine.wipe(pin)
            clearPendingPin()
            _authPhase.value = AuthPhase.ONBOARDING_PIN_CREATE
            onResult(false)
            return
        }
        viewModelScope.launch {
            val dek = withContext(Dispatchers.Default) {
                try {
                    keyManager.setupWithPin(pin)
                } finally {
                    CryptoEngine.wipe(pin)
                    clearPendingPin()
                }
            }
            session.unlock(dek)
            _biometricEnabled.value = prefs.biometricEnabled
            _authPhase.value = AuthPhase.ONBOARDING_FINGERPRINT
            onResult(true)
        }
    }

    fun finishOnboardingWithoutFingerprint() {
        navigateRoot(AppDestination.Home)
        _authPhase.value = AuthPhase.UNLOCKED
    }

    fun prepareBiometricSetupCipher(): BiometricCipherResult =
        keyManager.prepareBiometricEncryptCipher()

    fun finishBiometricSetup(cipher: Cipher, finishOnboarding: Boolean): Boolean {
        val dek = session.getDekOrNull() ?: return false
        return try {
            val ok = keyManager.finishEnableBiometric(cipher, dek)
            _biometricEnabled.value = prefs.biometricEnabled
            if (ok && finishOnboarding) {
                navigateRoot(AppDestination.Home)
                _authPhase.value = AuthPhase.UNLOCKED
            }
            ok
        } finally {
            CryptoEngine.wipe(dek)
        }
    }

    fun disableBiometric() {
        keyManager.disableBiometric()
        _biometricEnabled.value = false
    }

    fun dismissReEnableFingerprintDialog() {
        _showReEnableFingerprintDialog.value = false
    }

    fun markBiometricAutoPrompted() {
        _biometricAutoPromptedThisLock.value = true
    }

    fun showPinPadOnLock() {
        _lockUi.update { it.copy(showPinPad = true, biometricErrorMessage = null) }
    }

    fun prepareBiometricUnlockCipher(): BiometricCipherResult {
        val res = keyManager.prepareBiometricDecryptCipher()
        if (res is BiometricCipherResult.Invalidated) {
            _biometricEnabled.value = false
            _lockUi.update {
                it.copy(
                    showPinPad = true,
                    biometricInvalidatedNotice = true,
                    biometricErrorMessage = null,
                )
            }
        } else if (res is BiometricCipherResult.Unavailable) {
            _lockUi.update { it.copy(showPinPad = true) }
        }
        return res
    }

    fun finishBiometricUnlock(cipher: Cipher): Boolean {
        val dek = keyManager.finishUnlockWithBiometric(cipher)
        if (dek == null) {
            val invalidated = prefs.biometricInvalidatedNotice
            _biometricEnabled.value = prefs.biometricEnabled
            _lockUi.update {
                it.copy(
                    showPinPad = true,
                    biometricInvalidatedNotice = invalidated,
                )
            }
            return false
        }
        session.unlock(dek)
        _lockUi.update {
            it.copy(
                remainingWaitSeconds = 0L,
                wrongAttempts = 0,
                biometricErrorMessage = null,
                biometricInvalidatedNotice = false,
            )
        }
        countdownJob?.cancel()
        _authPhase.value = AuthPhase.UNLOCKED
        return true
    }

    fun onBiometricError(message: String?) {
        _lockUi.update {
            it.copy(
                showPinPad = true,
                biometricErrorMessage = message,
            )
        }
    }

    fun unlockWithPin(pin: CharArray, onResult: (PinUnlockResult) -> Unit) {
        if (_lockUi.value.isBusy) {
            CryptoEngine.wipe(pin)
            return
        }
        _lockUi.update { it.copy(isBusy = true, biometricErrorMessage = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    keyManager.unlockWithPin(pin)
                } finally {
                    CryptoEngine.wipe(pin)
                }
            }
            when (result) {
                is PinUnlockResult.Success -> {
                    session.unlock(result.dek)
                    val invalidated = keyManager.consumeBiometricInvalidatedNotice()
                    _lockUi.update {
                        it.copy(
                            isBusy = false,
                            remainingWaitSeconds = 0L,
                            wrongAttempts = 0,
                            biometricInvalidatedNotice = false,
                        )
                    }
                    countdownJob?.cancel()
                    _authPhase.value = AuthPhase.UNLOCKED
                    if (invalidated) {
                        _showReEnableFingerprintDialog.value = true
                    }
                }
                is PinUnlockResult.WrongPin -> {
                    _lockUi.update {
                        it.copy(
                            isBusy = false,
                            wrongAttempts = result.attempts,
                            remainingWaitSeconds = ceilSeconds(result.remainingWaitMs),
                        )
                    }
                    startCountdownIfNeeded()
                }
                is PinUnlockResult.LockedOut -> {
                    _lockUi.update {
                        it.copy(
                            isBusy = false,
                            remainingWaitSeconds = ceilSeconds(result.remainingWaitMs),
                        )
                    }
                    startCountdownIfNeeded()
                }
                PinUnlockResult.NotConfigured -> {
                    _lockUi.update { it.copy(isBusy = false) }
                    _authPhase.value = AuthPhase.ONBOARDING_INFO
                }
            }
            onResult(result)
        }
    }

    fun changePin(
        currentPin: CharArray,
        newPin: CharArray,
        onResult: (PinUnlockResult) -> Unit,
    ) {
        val dek = session.getDekOrNull()
        if (dek == null) {
            CryptoEngine.wipe(currentPin)
            CryptoEngine.wipe(newPin)
            onResult(PinUnlockResult.NotConfigured)
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    keyManager.changePin(currentPin, newPin, dek)
                } finally {
                    CryptoEngine.wipe(currentPin)
                    CryptoEngine.wipe(newPin)
                    CryptoEngine.wipe(dek)
                }
            }
            if (result is PinUnlockResult.Success) {
                CryptoEngine.wipe(result.dek)
            }
            onResult(result)
        }
    }

    fun lockNow() {
        if (!keyManager.isSetupComplete()) return
        clearCardDraft()
        session.lock()
        _biometricAutoPromptedThisLock.value = false
        _lockUi.value = LockUiState(
            remainingWaitSeconds = ceilSeconds(keyManager.getRemainingLockoutMs()),
            wrongAttempts = prefs.failedPinAttempts,
            showPinPad = !prefs.biometricEnabled,
            biometricInvalidatedNotice = prefs.biometricInvalidatedNotice,
        )
        _authPhase.value = AuthPhase.LOCKED
        startCountdownIfNeeded()
    }

    fun onAppBackgrounded() {
        session.onAppBackgrounded()
    }

    fun onAppForegrounded() {
        if (session.onAppForegrounded()) {
            clearCardDraft()
            _biometricAutoPromptedThisLock.value = false
            _lockUi.value = LockUiState(
                remainingWaitSeconds = ceilSeconds(keyManager.getRemainingLockoutMs()),
                wrongAttempts = prefs.failedPinAttempts,
                showPinPad = !prefs.biometricEnabled,
                biometricInvalidatedNotice = prefs.biometricInvalidatedNotice,
            )
            _authPhase.value = AuthPhase.LOCKED
            startCountdownIfNeeded()
        } else if (_authPhase.value == AuthPhase.LOCKED) {
            refreshLockoutCountdown()
        }
    }

    fun beginExternalFlow() = session.beginExternalFlow()
    fun endExternalFlow() = session.endExternalFlow()

    fun setLanguage(language: AppLanguage) {
        prefs.language = language
        _language.value = language
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.themeMode = mode
        _themeMode.value = mode
    }

    fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        prefs.autoLockTimeout = timeout
        _autoLockTimeout.value = timeout
    }

    fun navigateTo(dest: AppDestination) {
        _destination.value = dest
        saveDestination(dest)
    }

    fun navigateRoot(dest: AppDestination) {
        _destination.value = dest
        saveDestination(dest)
    }

    fun navigateBack() {
        val current = _destination.value
        val next = when (current) {
            AppDestination.ChangePin -> AppDestination.Settings
            is AppDestination.AddOrEditCard -> {
                if (current.editCardId != null) AppDestination.CardView(current.editCardId)
                else AppDestination.Home
            }
            is AppDestination.CardView -> AppDestination.Home
            AppDestination.Settings -> AppDestination.Home
            AppDestination.Home -> AppDestination.Home
        }
        _destination.value = next
        saveDestination(next)
    }

    suspend fun getCardById(id: String): CardRecord? = repository.getCardById(id)

    suspend fun saveCard(request: CardSaveRequest): Result<CardRecord> =
        repository.saveCard(request)

    suspend fun readDecryptedImage(fileName: String?): ByteArray? =
        repository.readDecryptedImage(fileName)

    fun togglePinCard(cardId: String, pinned: Boolean) {
        viewModelScope.launch {
            repository.setPinned(cardId, pinned)
        }
    }

    fun deleteCard(cardId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.deleteCard(cardId)
            navigateRoot(AppDestination.Home)
            onDone()
        }
    }

    suspend fun exportBackup(outputStream: OutputStream, password: CharArray): Result<Int> =
        backupManager.exportToStream(outputStream, password)

    suspend fun importBackup(
        inputStream: InputStream,
        password: CharArray,
        replaceExisting: Boolean,
    ): Result<Int> = backupManager.importFromStream(inputStream, password, replaceExisting)

    fun eraseAllData(onComplete: () -> Unit) {
        viewModelScope.launch {
            clearCardDraft()
            repository.eraseAllCards()
            keyManager.eraseAllKeys()
            session.lock()
            _biometricEnabled.value = false
            _autoLockTimeout.value = prefs.autoLockTimeout
            _lockUi.value = LockUiState()
            navigateRoot(AppDestination.Home)
            _authPhase.value = AuthPhase.ONBOARDING_INFO
            onComplete()
        }
    }

    private fun refreshLockoutCountdown() {
        val waitMs = keyManager.getRemainingLockoutMs()
        _lockUi.update { it.copy(remainingWaitSeconds = ceilSeconds(waitMs)) }
        startCountdownIfNeeded()
    }

    private fun startCountdownIfNeeded() {
        countdownJob?.cancel()
        if (keyManager.getRemainingLockoutMs() <= 0L) return
        countdownJob = viewModelScope.launch {
            while (true) {
                val remaining = keyManager.getRemainingLockoutMs()
                val secs = ceilSeconds(remaining)
                _lockUi.update { it.copy(remainingWaitSeconds = secs) }
                if (remaining <= 0L) break
                delay(500L)
            }
        }
    }

    private fun clearPendingPin() {
        CryptoEngine.wipe(pendingFirstPin)
        pendingFirstPin = null
    }

    private fun ceilSeconds(ms: Long): Long = if (ms <= 0L) 0L else (ms + 999L) / 1000L

    private fun saveDestination(dest: AppDestination) {
        when (dest) {
            AppDestination.Home -> {
                savedStateHandle[KEY_DEST] = "home"
                savedStateHandle[KEY_DEST_ID] = null
            }
            is AppDestination.CardView -> {
                savedStateHandle[KEY_DEST] = "card_view"
                savedStateHandle[KEY_DEST_ID] = dest.cardId
            }
            is AppDestination.AddOrEditCard -> {
                savedStateHandle[KEY_DEST] = "add_edit"
                savedStateHandle[KEY_DEST_ID] = dest.editCardId
            }
            AppDestination.Settings -> {
                savedStateHandle[KEY_DEST] = "settings"
                savedStateHandle[KEY_DEST_ID] = null
            }
            AppDestination.ChangePin -> {
                savedStateHandle[KEY_DEST] = "change_pin"
                savedStateHandle[KEY_DEST_ID] = null
            }
        }
    }

    private fun restoreDestination(): AppDestination {
        val id = savedStateHandle.get<String>(KEY_DEST_ID)
        return when (savedStateHandle.get<String>(KEY_DEST)) {
            "card_view" -> if (!id.isNullOrBlank()) AppDestination.CardView(id) else AppDestination.Home
            "add_edit" -> AppDestination.AddOrEditCard(id)
            "settings" -> AppDestination.Settings
            "change_pin" -> AppDestination.ChangePin
            else -> AppDestination.Home
        }
    }

    override fun onCleared() {
        clearPendingPin()
        countdownJob?.cancel()
        super.onCleared()
    }

    class Factory(
        private val app: CardRakhoApp,
        private val savedStateHandle: SavedStateHandle,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MainViewModel(
                prefs = app.preferences,
                keyManager = app.keyManager,
                session = app.session,
                repository = app.repository,
                backupManager = app.backupManager,
                savedStateHandle = savedStateHandle,
            ) as T
    }

    companion object {
        private const val KEY_DEST = "nav_dest"
        private const val KEY_DEST_ID = "nav_dest_id"
    }
}
