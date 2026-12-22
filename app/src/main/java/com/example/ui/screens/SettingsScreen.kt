package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.BuildConfig
import com.example.R
import com.example.data.AppLanguage
import com.example.data.AppThemeMode
import com.example.data.AutoLockTimeout
import com.example.security.BiometricAvailability
import com.example.security.BiometricCipherResult
import com.example.security.BiometricHelper
import com.example.security.CryptoEngine
import com.example.ui.theme.LocalStatusColors
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import javax.crypto.Cipher

@Composable
fun SettingsScreen(
    biometricEnabled: Boolean,
    autoLockTimeout: AutoLockTimeout,
    language: AppLanguage,
    themeMode: AppThemeMode,
    prepareBiometricCipher: () -> BiometricCipherResult,
    onEnableBiometric: (Cipher) -> Boolean,
    onDisableBiometric: () -> Unit,
    onChangePin: () -> Unit,
    onSetAutoLock: (AutoLockTimeout) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onLockNow: () -> Unit,
    onBeginExternalFlow: () -> Unit,
    onEndExternalFlow: () -> Unit,
    onExportBackup: suspend (OutputStream, CharArray) -> Result<Int>,
    onImportBackup: suspend (InputStream, CharArray, Boolean) -> Result<Int>,
    onEraseAll: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val bioAvailability = remember { BiometricHelper.checkAvailability(context) }

    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showEraseDialog by remember { mutableStateOf(false) }

    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var pendingExportPassword by remember { mutableStateOf<CharArray?>(null) }

    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var showImportPasswordDialog by remember { mutableStateOf(false) }
    var isBackupWorking by remember { mutableStateOf(false) }

    val bioSetupFailedMsg = stringResource(R.string.fingerprint_setup_failed)
    val exportSuccessTemplate = stringResource(R.string.backup_export_success)
    val exportFailedMsg = stringResource(R.string.backup_export_failed)
    val importSuccessTemplate = stringResource(R.string.backup_import_success)
    val importFailedMsg = stringResource(R.string.backup_import_wrong_password)

    val exportDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        onEndExternalFlow()
        val password = pendingExportPassword
        pendingExportPassword = null
        if (uri == null || password == null) {
            CryptoEngine.wipe(password)
            return@rememberLauncherForActivityResult
        }
        isBackupWorking = true
        scope.launch {
            val result = runCatching {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: error("Cannot open output stream")
                out.use { stream ->
                    onExportBackup(stream, password).getOrThrow()
                }
            }
            isBackupWorking = false
            result.onSuccess { count ->
                snackbarHostState.showSnackbar(String.format(exportSuccessTemplate, count))
            }.onFailure {
                snackbarHostState.showSnackbar(exportFailedMsg)
            }
        }
    }

    val importDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        onEndExternalFlow()
        if (uri != null) {
            pendingImportUri = uri
            showImportPasswordDialog = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        )
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                if (isBackupWorking) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.backup_working),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                // Security
                SettingsSectionHeader(stringResource(R.string.settings_section_security))
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    SettingsRow(
                        icon = Icons.Outlined.Pin,
                        title = stringResource(R.string.settings_change_pin),
                        onClick = onChangePin,
                        testTag = "settings_change_pin_row",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_fingerprint),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = when {
                                    bioAvailability != BiometricAvailability.AVAILABLE ->
                                        stringResource(R.string.settings_fingerprint_not_available)
                                    biometricEnabled ->
                                        stringResource(R.string.settings_fingerprint_enabled)
                                    else ->
                                        stringResource(R.string.settings_fingerprint_disabled)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = biometricEnabled,
                            enabled = bioAvailability == BiometricAvailability.AVAILABLE || biometricEnabled,
                            onCheckedChange = { enable ->
                                if (!enable) {
                                    onDisableBiometric()
                                } else {
                                    val activity = context as? FragmentActivity ?: return@Switch
                                    when (val prep = prepareBiometricCipher()) {
                                        is BiometricCipherResult.Ready -> {
                                            BiometricHelper.authenticate(
                                                activity = activity,
                                                cipher = prep.cipher,
                                                subtitleRes = R.string.fingerprint_prompt_setup_subtitle,
                                                onSuccess = { cipher ->
                                                    if (!onEnableBiometric(cipher)) {
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar(bioSetupFailedMsg)
                                                        }
                                                    }
                                                },
                                                onCancelledOrPin = { /* leave off */ },
                                                onError = { _, msg ->
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar(msg ?: bioSetupFailedMsg)
                                                    }
                                                },
                                            )
                                        }
                                        else -> scope.launch {
                                            snackbarHostState.showSnackbar(bioSetupFailedMsg)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("settings_fingerprint_switch"),
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingsRow(
                        icon = Icons.Outlined.Timer,
                        title = stringResource(R.string.settings_auto_lock),
                        subtitle = autoLockLabel(autoLockTimeout),
                        onClick = { showAutoLockDialog = true },
                        testTag = "settings_auto_lock_row",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingsRow(
                        icon = Icons.Outlined.Lock,
                        title = stringResource(R.string.settings_lock_now),
                        onClick = onLockNow,
                        testTag = "settings_lock_now_row",
                    )
                }

                // Display
                SettingsSectionHeader(stringResource(R.string.settings_section_appearance))
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    SettingsRow(
                        icon = Icons.Outlined.Language,
                        title = stringResource(R.string.settings_language),
                        subtitle = languageLabel(language),
                        onClick = { showLanguageDialog = true },
                        testTag = "settings_language_row",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingsRow(
                        icon = Icons.Outlined.BrightnessMedium,
                        title = stringResource(R.string.settings_theme),
                        subtitle = themeLabel(themeMode),
                        onClick = { showThemeDialog = true },
                        testTag = "settings_theme_row",
                    )
                }

                // Backup
                SettingsSectionHeader(stringResource(R.string.settings_section_backup))
                val statusColors = LocalStatusColors.current
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    Text(
                        text = stringResource(R.string.settings_backup_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColors.onWarningContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(statusColors.warningContainer)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingsRow(
                        icon = Icons.Outlined.FileUpload,
                        title = stringResource(R.string.settings_export_backup),
                        enabled = !isBackupWorking,
                        onClick = { showExportPasswordDialog = true },
                        testTag = "settings_export_backup_row",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingsRow(
                        icon = Icons.Outlined.FileDownload,
                        title = stringResource(R.string.settings_import_backup),
                        enabled = !isBackupWorking,
                        onClick = {
                            onBeginExternalFlow()
                            try {
                                importDocLauncher.launch(arrayOf("*/*"))
                            } catch (_: Exception) {
                                onEndExternalFlow()
                                scope.launch { snackbarHostState.showSnackbar(importFailedMsg) }
                            }
                        },
                        testTag = "settings_import_backup_row",
                    )
                }

                // Data
                SettingsSectionHeader(stringResource(R.string.settings_section_data))
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    SettingsRow(
                        icon = Icons.Outlined.DeleteForever,
                        title = stringResource(R.string.settings_erase_all),
                        isDestructive = true,
                        onClick = { showEraseDialog = true },
                        testTag = "settings_erase_all_row",
                    )
                }

                // About
                SettingsSectionHeader(stringResource(R.string.settings_section_about))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_offline_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showAutoLockDialog) {
        RadioPickerDialog(
            title = stringResource(R.string.settings_auto_lock),
            options = AutoLockTimeout.entries.map { it to autoLockLabel(it) },
            selected = autoLockTimeout,
            onSelect = {
                onSetAutoLock(it)
                showAutoLockDialog = false
            },
            onDismiss = { showAutoLockDialog = false },
        )
    }

    if (showLanguageDialog) {
        RadioPickerDialog(
            title = stringResource(R.string.settings_language),
            options = AppLanguage.entries.map { it to languageLabel(it) },
            selected = language,
            onSelect = {
                showLanguageDialog = false
                if (it != language) {
                    onSetLanguage(it)
                }
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showThemeDialog) {
        RadioPickerDialog(
            title = stringResource(R.string.settings_theme),
            options = AppThemeMode.entries.map { it to themeLabel(it) },
            selected = themeMode,
            onSelect = {
                onSetThemeMode(it)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false },
        )
    }

    if (showExportPasswordDialog) {
        ExportPasswordDialog(
            onConfirm = { password ->
                showExportPasswordDialog = false
                CryptoEngine.wipe(pendingExportPassword)
                pendingExportPassword = password
                val filename = "card-rakho-backup-${LocalDate.now()}.crbk"
                onBeginExternalFlow()
                try {
                    exportDocLauncher.launch(filename)
                } catch (_: Exception) {
                    CryptoEngine.wipe(pendingExportPassword)
                    pendingExportPassword = null
                    onEndExternalFlow()
                    scope.launch { snackbarHostState.showSnackbar(exportFailedMsg) }
                }
            },
            onDismiss = { showExportPasswordDialog = false },
        )
    }

    if (showImportPasswordDialog && pendingImportUri != null) {
        ImportPasswordDialog(
            onConfirm = { password, replaceExisting ->
                val uri = pendingImportUri
                pendingImportUri = null
                showImportPasswordDialog = false
                if (uri == null) {
                    CryptoEngine.wipe(password)
                    return@ImportPasswordDialog
                }
                isBackupWorking = true
                scope.launch {
                    val result = runCatching {
                        val input = context.contentResolver.openInputStream(uri)
                            ?: error("Cannot open input stream")
                        input.use { stream ->
                            onImportBackup(stream, password, replaceExisting).getOrThrow()
                        }
                    }
                    isBackupWorking = false
                    result.onSuccess { count ->
                        snackbarHostState.showSnackbar(String.format(importSuccessTemplate, count))
                    }.onFailure {
                        snackbarHostState.showSnackbar(importFailedMsg)
                    }
                }
            },
            onDismiss = {
                pendingImportUri = null
                showImportPasswordDialog = false
            },
        )
    }

    if (showEraseDialog) {
        AlertDialog(
            onDismissRequest = { showEraseDialog = false },
            shape = RoundedCornerShape(8.dp),
            title = { Text(stringResource(R.string.erase_confirm_title)) },
            text = { Text(stringResource(R.string.erase_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEraseDialog = false
                        onEraseAll()
                    },
                    modifier = Modifier.testTag("erase_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.erase_confirm_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showEraseDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsSectionHeader(text: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        isDestructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isDestructive) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun <T> RadioPickerDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(8.dp),
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(value) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun ExportPasswordDialog(
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val shortErr = stringResource(R.string.backup_password_short)
    val mismatchErr = stringResource(R.string.backup_password_mismatch)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(8.dp),
        title = { Text(stringResource(R.string.backup_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.backup_export_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    placeholder = { Text(stringResource(R.string.backup_password_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("backup_export_password_input"),
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = {
                        confirm = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.backup_password_confirm_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("backup_export_confirm_input"),
                )
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when {
                        password.length < 8 -> error = shortErr
                        password != confirm -> error = mismatchErr
                        else -> {
                            val chars = password.toCharArray()
                            password = ""
                            confirm = ""
                            onConfirm(chars)
                        }
                    }
                },
                modifier = Modifier.testTag("backup_export_confirm_button"),
            ) {
                Text(stringResource(R.string.action_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ImportPasswordDialog(
    onConfirm: (CharArray, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(8.dp),
        title = { Text(stringResource(R.string.backup_import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.backup_import_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("backup_import_password_input"),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { replaceExisting = !replaceExisting },
                ) {
                    Checkbox(
                        checked = replaceExisting,
                        onCheckedChange = { replaceExisting = it },
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.backup_import_replace_label),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val chars = password.toCharArray()
                    password = ""
                    onConfirm(chars, replaceExisting)
                },
                enabled = password.isNotEmpty(),
                modifier = Modifier.testTag("backup_import_confirm_button"),
            ) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun autoLockLabel(timeout: AutoLockTimeout): String = when (timeout) {
    AutoLockTimeout.IMMEDIATE -> stringResource(R.string.lock_timeout_immediate)
    AutoLockTimeout.SECONDS_30 -> stringResource(R.string.lock_timeout_30s)
    AutoLockTimeout.MINUTE_1 -> stringResource(R.string.lock_timeout_1m)
    AutoLockTimeout.MINUTES_5 -> stringResource(R.string.lock_timeout_5m)
}

@Composable
private fun languageLabel(language: AppLanguage): String = when (language) {
    AppLanguage.SYSTEM -> stringResource(R.string.lang_system)
    AppLanguage.ENGLISH -> stringResource(R.string.lang_english)
    AppLanguage.URDU -> stringResource(R.string.lang_urdu)
}

@Composable
private fun themeLabel(mode: AppThemeMode): String = when (mode) {
    AppThemeMode.SYSTEM -> stringResource(R.string.theme_system)
    AppThemeMode.LIGHT -> stringResource(R.string.theme_light)
    AppThemeMode.DARK -> stringResource(R.string.theme_dark)
}
