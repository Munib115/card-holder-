package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.security.CryptoEngine
import com.example.security.PinUnlockResult
import com.example.ui.components.formatWaitDuration

private enum class ChangePinStep { CURRENT, NEW, CONFIRM }

@Composable
fun ChangePinScreen(
    onChangePin: (currentPin: CharArray, newPin: CharArray, onResult: (PinUnlockResult) -> Unit) -> Unit,
    onSuccess: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var step by remember { mutableStateOf(ChangePinStep.CURRENT) }
    var currentPin by remember { mutableStateOf<CharArray?>(null) }
    var newPin by remember { mutableStateOf<CharArray?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val mismatchText = stringResource(R.string.pin_mismatch_error)
    val wrongPinText = stringResource(R.string.lock_wrong_pin)
    val failedText = stringResource(R.string.change_pin_failed)
    val lockedOutTemplate = stringResource(R.string.lock_wait_seconds, "%s")

    when (step) {
        ChangePinStep.CURRENT -> {
            PinEntryScreen(
                title = stringResource(R.string.change_pin_current_title),
                subtitle = stringResource(R.string.change_pin_current_subtitle),
                errorMessage = errorMessage,
                onBack = onBack,
                onPinComplete = { entered ->
                    CryptoEngine.wipe(currentPin)
                    currentPin = entered
                    errorMessage = null
                    step = ChangePinStep.NEW
                },
            )
        }
        ChangePinStep.NEW -> {
            PinEntryScreen(
                title = stringResource(R.string.change_pin_new_title),
                subtitle = stringResource(R.string.change_pin_new_subtitle),
                errorMessage = errorMessage,
                onBack = {
                    CryptoEngine.wipe(currentPin)
                    currentPin = null
                    step = ChangePinStep.CURRENT
                },
                onPinComplete = { entered ->
                    CryptoEngine.wipe(newPin)
                    newPin = entered
                    errorMessage = null
                    step = ChangePinStep.CONFIRM
                },
            )
        }
        ChangePinStep.CONFIRM -> {
            PinEntryScreen(
                title = stringResource(R.string.pin_confirm_title),
                subtitle = stringResource(R.string.pin_confirm_subtitle),
                errorMessage = errorMessage,
                onBack = {
                    CryptoEngine.wipe(newPin)
                    newPin = null
                    step = ChangePinStep.NEW
                },
                onPinComplete = { confirmed ->
                    val cur = currentPin
                    val fresh = newPin
                    if (cur == null || fresh == null || !fresh.contentEquals(confirmed)) {
                        CryptoEngine.wipe(confirmed)
                        CryptoEngine.wipe(newPin)
                        newPin = null
                        errorMessage = mismatchText
                        step = ChangePinStep.NEW
                        return@PinEntryScreen
                    }
                    CryptoEngine.wipe(confirmed)
                    onChangePin(cur.copyOf(), fresh.copyOf()) { result ->
                        CryptoEngine.wipe(currentPin)
                        currentPin = null
                        CryptoEngine.wipe(newPin)
                        newPin = null
                        when (result) {
                            is PinUnlockResult.Success -> {
                                CryptoEngine.wipe(result.dek)
                                onSuccess()
                            }
                            is PinUnlockResult.WrongPin -> {
                                errorMessage = if (result.remainingWaitMs > 0L) {
                                    lockedOutTemplate.format(
                                        formatWaitDuration((result.remainingWaitMs + 999L) / 1000L)
                                    )
                                } else wrongPinText
                                step = ChangePinStep.CURRENT
                            }
                            is PinUnlockResult.LockedOut -> {
                                errorMessage = lockedOutTemplate.format(
                                    formatWaitDuration((result.remainingWaitMs + 999L) / 1000L)
                                )
                                step = ChangePinStep.CURRENT
                            }
                            PinUnlockResult.NotConfigured -> {
                                errorMessage = failedText
                                step = ChangePinStep.CURRENT
                            }
                        }
                    }
                },
            )
        }
    }
}
