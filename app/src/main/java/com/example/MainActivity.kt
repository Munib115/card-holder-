package com.example

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.graphics.Color as AndroidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.AppLanguage
import com.example.data.AppPreferences
import com.example.data.AppThemeMode
import com.example.security.BiometricAvailability
import com.example.security.BiometricCipherResult
import com.example.security.BiometricHelper
import com.example.ui.AppDestination
import com.example.ui.AuthPhase
import com.example.ui.MainViewModel
import com.example.ui.screens.AddEditCardScreen
import com.example.ui.screens.CardViewScreen
import com.example.ui.screens.ChangePinScreen
import com.example.ui.screens.FingerprintSetupScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LockScreen
import com.example.ui.screens.OnboardingInfoScreen
import com.example.ui.screens.PinEntryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CardRakhoTheme
import com.example.util.LocaleHelper

class MainActivity : FragmentActivity() {

    private lateinit var viewModel: MainViewModel

    override fun attachBaseContext(newBase: Context) {
        val prefs = AppPreferences(newBase)
        super.attachBaseContext(LocaleHelper.wrapContext(newBase, prefs.language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Block screenshots, screen recording, and recents previews on every screen.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as CardRakhoApp
        val factory = viewModelFactory {
            initializer {
                MainViewModel(
                    prefs = app.preferences,
                    keyManager = app.keyManager,
                    session = app.session,
                    repository = app.repository,
                    backupManager = app.backupManager,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
        viewModel = ViewModelProvider(this, factory)[MainViewModel::class.java]

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                if (!isChangingConfigurations) {
                    viewModel.onAppBackgrounded()
                }
            }

            override fun onStart(owner: LifecycleOwner) {
                viewModel.onAppForegrounded()
            }
        })

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            SideEffect {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            CardRakhoTheme(darkTheme = darkTheme) {
                CardRakhoRoot(
                    activity = this,
                    viewModel = viewModel,
                    onLanguageChanged = { lang ->
                        viewModel.setLanguage(lang)
                        recreate()
                    },
                )
            }
        }
    }
}

@Composable
private fun CardRakhoRoot(
    activity: FragmentActivity,
    viewModel: MainViewModel,
    onLanguageChanged: (AppLanguage) -> Unit,
) {
    val authPhase by viewModel.authPhase.collectAsStateWithLifecycle()
    val destination by viewModel.destination.collectAsStateWithLifecycle()
    val cards by viewModel.cards.collectAsStateWithLifecycle()
    val lockUi by viewModel.lockUi.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricEnabled.collectAsStateWithLifecycle()
    val autoPrompted by viewModel.biometricAutoPromptedThisLock.collectAsStateWithLifecycle()
    val autoLockTimeout by viewModel.autoLockTimeout.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val showReEnableDialog by viewModel.showReEnableFingerprintDialog.collectAsStateWithLifecycle()

    var pinConfirmMismatch by remember { mutableStateOf(false) }

    when (authPhase) {
        AuthPhase.ONBOARDING_INFO -> {
            OnboardingInfoScreen(onGetStarted = { viewModel.startPinCreation() })
        }
        AuthPhase.ONBOARDING_PIN_CREATE -> {
            PinEntryScreen(
                title = stringResource(R.string.pin_create_title),
                subtitle = stringResource(R.string.pin_create_subtitle),
                errorMessage = if (pinConfirmMismatch) stringResource(R.string.pin_mismatch_error) else null,
                onBack = {
                    pinConfirmMismatch = false
                    viewModel.backToOnboardingInfo()
                },
                onPinComplete = { pin ->
                    pinConfirmMismatch = false
                    viewModel.submitFirstPin(pin)
                },
            )
        }
        AuthPhase.ONBOARDING_PIN_CONFIRM -> {
            PinEntryScreen(
                title = stringResource(R.string.pin_confirm_title),
                subtitle = stringResource(R.string.pin_confirm_subtitle),
                errorMessage = null,
                onBack = { viewModel.backToPinCreate() },
                onPinComplete = { pin ->
                    viewModel.confirmOnboardingPin(pin) { matched ->
                        pinConfirmMismatch = !matched
                    }
                },
            )
        }
        AuthPhase.ONBOARDING_FINGERPRINT -> {
            FingerprintSetupScreen(
                prepareCipher = { viewModel.prepareBiometricSetupCipher() },
                onEnabled = { cipher -> viewModel.finishBiometricSetup(cipher, finishOnboarding = true) },
                onSkip = { viewModel.finishOnboardingWithoutFingerprint() },
            )
        }
        AuthPhase.LOCKED -> {
            LockScreen(
                uiState = lockUi,
                biometricEnabled = biometricEnabled,
                autoPrompted = autoPrompted,
                onMarkAutoPrompted = { viewModel.markBiometricAutoPrompted() },
                onShowPinPad = { viewModel.showPinPadOnLock() },
                prepareBiometricCipher = { viewModel.prepareBiometricUnlockCipher() },
                onBiometricSuccess = { cipher -> viewModel.finishBiometricUnlock(cipher) },
                onBiometricError = { msg -> viewModel.onBiometricError(msg) },
                onSubmitPin = { pin, onResult -> viewModel.unlockWithPin(pin, onResult) },
            )
        }
        AuthPhase.UNLOCKED -> {
            when (val dest = destination) {
                AppDestination.Home -> {
                    HomeScreen(
                        cards = cards,
                        loadThumbnailBytes = { file -> viewModel.readDecryptedImage(file) },
                        onOpenCard = { id -> viewModel.navigateTo(AppDestination.CardView(id)) },
                        onAddCard = { viewModel.navigateTo(AppDestination.AddOrEditCard(null)) },
                        onOpenSettings = { viewModel.navigateTo(AppDestination.Settings) },
                        onTogglePin = { id, pinned -> viewModel.togglePinCard(id, pinned) },
                    )
                }
                is AppDestination.AddOrEditCard -> {
                    val draftKey = dest.editCardId ?: "__new__"
                    remember(draftKey) {
                        viewModel.resetCardDraft(draftKey)
                        true
                    }
                    AddEditCardScreen(
                        editCardId = dest.editCardId,
                        loadCard = { id -> viewModel.getCardById(id) },
                        loadImage = { file -> viewModel.readDecryptedImage(file) },
                        saveCard = { req -> viewModel.saveCard(req) },
                        onBeginExternalFlow = { viewModel.beginExternalFlow() },
                        onEndExternalFlow = { viewModel.endExternalFlow() },
                        onSaved = { saved ->
                            viewModel.clearCardDraft()
                            viewModel.navigateRoot(AppDestination.CardView(saved.id))
                        },
                        onBack = {
                            viewModel.clearCardDraft()
                            viewModel.navigateBack()
                        },
                        initialDraftFront = viewModel.draftFrontBitmap,
                        initialDraftBack = viewModel.draftBackBitmap,
                        initialFrontModified = viewModel.draftFrontModified,
                        initialBackModified = viewModel.draftBackModified,
                        onUpdateDraft = { f, b, fMod, bMod ->
                            viewModel.draftFrontBitmap = f
                            viewModel.draftBackBitmap = b
                            viewModel.draftFrontModified = fMod
                            viewModel.draftBackModified = bMod
                        },
                    )
                }
                is AppDestination.CardView -> {
                    CardViewScreen(
                        cardId = dest.cardId,
                        loadCard = { id -> viewModel.getCardById(id) },
                        loadImage = { file -> viewModel.readDecryptedImage(file) },
                        onEdit = { id -> viewModel.navigateTo(AppDestination.AddOrEditCard(id)) },
                        onTogglePin = { id, pinned -> viewModel.togglePinCard(id, pinned) },
                        onDelete = { id -> viewModel.deleteCard(id) {} },
                        onBack = { viewModel.navigateBack() },
                    )
                }
                AppDestination.Settings -> {
                    SettingsScreen(
                        biometricEnabled = biometricEnabled,
                        autoLockTimeout = autoLockTimeout,
                        language = language,
                        themeMode = themeMode,
                        prepareBiometricCipher = { viewModel.prepareBiometricSetupCipher() },
                        onEnableBiometric = { cipher ->
                            viewModel.finishBiometricSetup(cipher, finishOnboarding = false)
                        },
                        onDisableBiometric = { viewModel.disableBiometric() },
                        onChangePin = { viewModel.navigateTo(AppDestination.ChangePin) },
                        onSetAutoLock = { viewModel.setAutoLockTimeout(it) },
                        onSetLanguage = onLanguageChanged,
                        onSetThemeMode = { viewModel.setThemeMode(it) },
                        onLockNow = { viewModel.lockNow() },
                        onBeginExternalFlow = { viewModel.beginExternalFlow() },
                        onEndExternalFlow = { viewModel.endExternalFlow() },
                        onExportBackup = { out, pwd -> viewModel.exportBackup(out, pwd) },
                        onImportBackup = { input, pwd, replace ->
                            viewModel.importBackup(input, pwd, replace)
                        },
                        onEraseAll = { viewModel.eraseAllData {} },
                        onBack = { viewModel.navigateBack() },
                    )
                }
                AppDestination.ChangePin -> {
                    ChangePinScreen(
                        onChangePin = { cur, next, cb -> viewModel.changePin(cur, next, cb) },
                        onSuccess = { viewModel.navigateBack() },
                        onBack = { viewModel.navigateBack() },
                    )
                }
            }

            if (showReEnableDialog) {
                val canBio = BiometricHelper.checkAvailability(activity) == BiometricAvailability.AVAILABLE
                AlertDialog(
                    onDismissRequest = { viewModel.dismissReEnableFingerprintDialog() },
                    shape = RoundedCornerShape(8.dp),
                    title = { Text(stringResource(R.string.fingerprint_setup_title)) },
                    text = { Text(stringResource(R.string.fingerprint_re_enable_prompt)) },
                    confirmButton = {
                        if (canBio) {
                            TextButton(
                                onClick = {
                                    viewModel.dismissReEnableFingerprintDialog()
                                    val prep = viewModel.prepareBiometricSetupCipher()
                                    if (prep is BiometricCipherResult.Ready) {
                                        BiometricHelper.authenticate(
                                            activity = activity,
                                            cipher = prep.cipher,
                                            subtitleRes = R.string.fingerprint_prompt_setup_subtitle,
                                            onSuccess = { cipher ->
                                                viewModel.finishBiometricSetup(
                                                    cipher,
                                                    finishOnboarding = false,
                                                )
                                            },
                                            onCancelledOrPin = {},
                                            onError = { _, _ -> },
                                        )
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.fingerprint_enable_button))
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.dismissReEnableFingerprintDialog() }) {
                            Text(stringResource(R.string.action_skip))
                        }
                    },
                )
            }
        }
    }
}
