package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.security.BiometricAvailability
import com.example.security.BiometricCipherResult
import com.example.security.BiometricHelper
import com.example.security.PinUnlockResult
import com.example.security.VaultKeyManager
import com.example.ui.LockUiState
import com.example.ui.components.NumericPinPad
import com.example.ui.components.PinDotsRow
import com.example.ui.components.formatWaitDuration
import javax.crypto.Cipher

@Composable
fun LockScreen(
    uiState: LockUiState,
    biometricEnabled: Boolean,
    autoPrompted: Boolean,
    onMarkAutoPrompted: () -> Unit,
    onShowPinPad: () -> Unit,
    prepareBiometricCipher: () -> BiometricCipherResult,
    onBiometricSuccess: (Cipher) -> Boolean,
    onBiometricError: (String?) -> Unit,
    onSubmitPin: (CharArray, (PinUnlockResult) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val bioAvailable = remember { BiometricHelper.checkAvailability(context) == BiometricAvailability.AVAILABLE }
    val canUseBiometric = biometricEnabled && bioAvailable && activity != null

    var pin by remember { mutableStateOf("") }
    var wrongPinText by remember { mutableStateOf<String?>(null) }

    val wrongPinLabel = stringResource(R.string.lock_wrong_pin)
    val bioFailedLabel = stringResource(R.string.lock_biometric_failed)

    fun launchBiometricPrompt() {
        val act = activity ?: return
        when (val prep = prepareBiometricCipher()) {
            is BiometricCipherResult.Ready -> {
                BiometricHelper.authenticate(
                    activity = act,
                    cipher = prep.cipher,
                    subtitleRes = R.string.fingerprint_prompt_unlock_subtitle,
                    onSuccess = { cipher ->
                        val ok = onBiometricSuccess(cipher)
                        if (!ok) {
                            onBiometricError(bioFailedLabel)
                        }
                    },
                    onCancelledOrPin = {
                        onShowPinPad()
                    },
                    onError = { _, msg ->
                        onBiometricError(msg)
                    },
                )
            }
            BiometricCipherResult.Invalidated -> {
                onShowPinPad()
            }
            BiometricCipherResult.Unavailable -> {
                onShowPinPad()
            }
        }
    }

    // Automatically open the fingerprint prompt when the lock screen appears.
    LaunchedEffect(canUseBiometric, autoPrompted) {
        if (canUseBiometric && !autoPrompted) {
            onMarkAutoPrompted()
            launchBiometricPrompt()
        }
    }

    val isLockedOut = uiState.remainingWaitSeconds > 0L

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (!uiState.showPinPad && canUseBiometric) {
                            Icons.Outlined.Fingerprint
                        } else {
                            Icons.Outlined.Lock
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )

                Spacer(modifier = Modifier.height(8.dp))

                if (uiState.biometricInvalidatedNotice) {
                    Text(
                        text = stringResource(R.string.fingerprint_invalidated),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                } else {
                    Text(
                        text = if (uiState.showPinPad || !canUseBiometric) {
                            stringResource(R.string.lock_enter_pin)
                        } else {
                            stringResource(R.string.fingerprint_prompt_unlock_subtitle)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }

                if (!uiState.showPinPad && canUseBiometric) {
                    Spacer(modifier = Modifier.height(32.dp))
                    Button(
                        onClick = { launchBiometricPrompt() },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("lock_fingerprint_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.lock_use_fingerprint))
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onShowPinPad,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("lock_use_pin_button"),
                    ) {
                        Text(stringResource(R.string.lock_use_pin))
                    }
                } else {
                    Spacer(modifier = Modifier.height(24.dp))
                    PinDotsRow(enteredCount = pin.length)
                    Spacer(modifier = Modifier.height(12.dp))

                    val statusMessage = when {
                        isLockedOut -> stringResource(
                            R.string.lock_wait_seconds,
                            formatWaitDuration(uiState.remainingWaitSeconds),
                        )
                        !uiState.biometricErrorMessage.isNullOrBlank() -> uiState.biometricErrorMessage
                        !wrongPinText.isNullOrBlank() -> wrongPinText
                        else -> null
                    }

                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("lock_status_message"),
                        )
                    } else {
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    NumericPinPad(
                        enabled = !isLockedOut && !uiState.isBusy,
                        onDigit = { digit ->
                            wrongPinText = null
                            if (pin.length < VaultKeyManager.PIN_LENGTH) {
                                val next = pin + digit
                                pin = next
                                if (next.length == VaultKeyManager.PIN_LENGTH) {
                                    val chars = next.toCharArray()
                                    pin = ""
                                    onSubmitPin(chars) { res ->
                                        if (res is PinUnlockResult.WrongPin) {
                                            wrongPinText = wrongPinLabel
                                        }
                                    }
                                }
                            }
                        },
                        onBackspace = {
                            if (pin.isNotEmpty()) pin = pin.dropLast(1)
                        },
                        leadingSlot = if (canUseBiometric) {
                            {
                                IconButton(
                                    onClick = { launchBiometricPrompt() },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lock_keypad_fingerprint_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Fingerprint,
                                        contentDescription = stringResource(R.string.lock_use_fingerprint),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        } else null,
                    )

                    if (canUseBiometric) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            onClick = { launchBiometricPrompt() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.lock_use_fingerprint))
                        }
                    }
                }
            }
        }
    }
}
