package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CropRotate
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.CardRecord
import com.example.data.CardSaveRequest
import com.example.data.CardType
import com.example.util.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private enum class CardSide { FRONT, BACK }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditCardScreen(
    editCardId: String?,
    loadCard: suspend (String) -> CardRecord?,
    loadImage: suspend (String?) -> ByteArray?,
    saveCard: suspend (CardSaveRequest) -> Result<CardRecord>,
    onBeginExternalFlow: () -> Unit,
    onEndExternalFlow: () -> Unit,
    onSaved: (CardRecord) -> Unit,
    onBack: () -> Unit,
    initialDraftFront: Bitmap? = null,
    initialDraftBack: Bitmap? = null,
    initialFrontModified: Boolean = false,
    initialBackModified: Boolean = false,
    onUpdateDraft: (front: Bitmap?, back: Bitmap?, frontMod: Boolean, backMod: Boolean) -> Unit = { _, _, _, _ -> },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasCamera = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    var isLoadingExisting by remember { mutableStateOf(editCardId != null) }
    var isSaving by remember { mutableStateOf(false) }

    var selectedTypeCode by rememberSaveable(editCardId) { mutableStateOf(CardType.CNIC.code) }
    val selectedType = CardType.fromCode(selectedTypeCode)
    var customTypeName by rememberSaveable(editCardId) { mutableStateOf("") }
    var title by rememberSaveable(editCardId) { mutableStateOf("") }
    var holderName by rememberSaveable(editCardId) { mutableStateOf("") }
    var cardNumber by rememberSaveable(editCardId) { mutableStateOf("") }
    var expiryIso by rememberSaveable(editCardId) { mutableStateOf("") }
    var isPinned by rememberSaveable(editCardId) { mutableStateOf(false) }

    var existingFrontLoaded by remember { mutableStateOf(false) }
    var existingBackLoaded by remember { mutableStateOf(false) }
    var removeBackFlag by rememberSaveable(editCardId) { mutableStateOf(false) }

    // Draft bitmaps held in memory only; never written unencrypted to disk
    var frontPreview by remember { mutableStateOf<Bitmap?>(initialDraftFront?.takeIf { !it.isRecycled }) }
    var backPreview by remember { mutableStateOf<Bitmap?>(initialDraftBack?.takeIf { !it.isRecycled }) }
    var frontModified by remember { mutableStateOf(initialFrontModified) }
    var backModified by remember { mutableStateOf(initialBackModified) }

    LaunchedEffect(frontPreview, backPreview, frontModified, backModified) {
        onUpdateDraft(frontPreview, backPreview, frontModified, backModified)
    }

    var activeCameraSide by remember { mutableStateOf<CardSide?>(null) }
    var activeCropSide by remember { mutableStateOf<CardSide?>(null) }
    var pendingCropBitmap by remember { mutableStateOf<Bitmap?>(null) }
    // Persist target side across Activity recreation during Gallery/Camera permission dialogs.
    var pickerTargetSideName by rememberSaveable { mutableStateOf(CardSide.FRONT.name) }
    var pendingPermissionSideName by rememberSaveable { mutableStateOf<String?>(null) }

    var typeMenuExpanded by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val errTitleRequired = stringResource(R.string.card_error_title_required)
    val errCustomTypeRequired = stringResource(R.string.card_error_custom_type_required)
    val errFrontRequired = stringResource(R.string.card_error_front_required)
    val errSaveFailed = stringResource(R.string.card_error_save_failed)
    val errLoadImage = stringResource(R.string.card_error_load_image)
    val errCameraPerm = stringResource(R.string.card_camera_permission_needed)
    val errCameraUnavailable = stringResource(R.string.card_camera_unavailable)

    fun handlePickedUri(uri: Uri?) {
        onEndExternalFlow()
        if (uri == null) return
        val side = runCatching { CardSide.valueOf(pickerTargetSideName) }.getOrDefault(CardSide.FRONT)
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                ImageProcessor.decodeFromUri(context, uri)
            }
            if (bmp == null || bmp.isRecycled) {
                errorMessage = errLoadImage
            } else {
                errorMessage = null
                pendingCropBitmap = bmp
                activeCropSide = side
            }
        }
    }

    LaunchedEffect(editCardId) {
        if (editCardId == null) return@LaunchedEffect
        val existing = loadCard(editCardId)
        if (existing != null) {
            selectedTypeCode = existing.type.code
            customTypeName = existing.customTypeName
            title = existing.title
            holderName = existing.holderName
            cardNumber = existing.cardNumber
            expiryIso = existing.expiryDateIso.orEmpty()
            isPinned = existing.isPinned
            val fBytes = if (frontPreview == null) loadImage(existing.frontImageFile) else null
            if (fBytes != null) {
                frontPreview = withContext(Dispatchers.Default) {
                    ImageProcessor.decodeFromBytes(fBytes)
                }
                existingFrontLoaded = frontPreview != null
            } else if (frontPreview != null) {
                existingFrontLoaded = true
            }
            if (existing.hasBackImage && backPreview == null && !removeBackFlag) {
                val bBytes = loadImage(existing.backImageFile)
                if (bBytes != null) {
                    backPreview = withContext(Dispatchers.Default) {
                        ImageProcessor.decodeFromBytes(bBytes)
                    }
                    existingBackLoaded = backPreview != null
                }
            } else if (backPreview != null) {
                existingBackLoaded = true
            }
        }
        isLoadingExisting = false
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = ::handlePickedUri,
    )

    // Fallback launcher for devices/emulators without Photo Picker support.
    val legacyGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = ::handlePickedUri,
    )

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onEndExternalFlow()
        val sideName = pendingPermissionSideName
        pendingPermissionSideName = null
        val side = sideName?.let { runCatching { CardSide.valueOf(it) }.getOrNull() }
        if (granted && side != null) {
            activeCameraSide = side
        } else {
            errorMessage = errCameraPerm
        }
    }

    fun launchCamera(side: CardSide) {
        if (!hasCamera) {
            errorMessage = errCameraUnavailable
            return
        }
        errorMessage = null
        val granted = runCatching {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (granted) {
            activeCameraSide = side
        } else {
            pendingPermissionSideName = side.name
            onBeginExternalFlow()
            try {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            } catch (_: Exception) {
                pendingPermissionSideName = null
                onEndExternalFlow()
                errorMessage = errCameraPerm
            }
        }
    }

    fun launchGallery(side: CardSide) {
        errorMessage = null
        pickerTargetSideName = side.name
        onBeginExternalFlow()
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            try {
                legacyGalleryLauncher.launch("image/*")
            } catch (_: Exception) {
                onEndExternalFlow()
                errorMessage = errLoadImage
            }
        } catch (_: Exception) {
            try {
                legacyGalleryLauncher.launch("image/*")
            } catch (_: Exception) {
                onEndExternalFlow()
                errorMessage = errLoadImage
            }
        }
    }

    // Sub-screen: CameraX capture
    activeCameraSide?.let { side ->
        CameraCaptureScreen(
            isBackSide = side == CardSide.BACK,
            onCaptured = { bitmap ->
                activeCameraSide = null
                if (!bitmap.isRecycled) {
                    pendingCropBitmap = bitmap
                    activeCropSide = side
                } else {
                    errorMessage = errLoadImage
                }
            },
            onClose = { activeCameraSide = null },
        )
        return
    }

    // Sub-screen: Crop and rotate
    val cropSide = activeCropSide
    val cropSource = pendingCropBitmap
    if (cropSide != null && cropSource != null && !cropSource.isRecycled) {
        CropRotateScreen(
            sourceBitmap = cropSource,
            onApply = { result ->
                if (!result.isRecycled) {
                    if (cropSide == CardSide.FRONT) {
                        frontPreview = result
                        frontModified = true
                    } else {
                        backPreview = result
                        backModified = true
                        removeBackFlag = false
                    }
                }
                pendingCropBitmap = null
                activeCropSide = null
            },
            onCancel = {
                pendingCropBitmap = null
                activeCropSide = null
            },
        )
        return
    }

    BackHandler(onBack = onBack)

    fun performSave() {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            errorMessage = errTitleRequired
            return
        }
        if (selectedType == CardType.OTHER && customTypeName.trim().isEmpty()) {
            errorMessage = errCustomTypeRequired
            return
        }
        if (frontPreview == null && !existingFrontLoaded) {
            errorMessage = errFrontRequired
            return
        }

        errorMessage = null
        isSaving = true
        scope.launch {
            val requestResult = runCatching {
                withContext(Dispatchers.Default) {
                    val fJpeg = if (frontModified) frontPreview?.let { ImageProcessor.compressCardJpeg(it) } else null
                    val fThumb = if (frontModified) frontPreview?.let { ImageProcessor.compressThumbnailJpeg(it) } else null
                    val bJpeg = if (backModified && !removeBackFlag) backPreview?.let { ImageProcessor.compressCardJpeg(it) } else null
                    val bThumb = if (backModified && !removeBackFlag) backPreview?.let { ImageProcessor.compressThumbnailJpeg(it) } else null

                    CardSaveRequest(
                        existingId = editCardId,
                        type = selectedType,
                        customTypeName = customTypeName.trim(),
                        title = trimmedTitle,
                        holderName = holderName.trim(),
                        cardNumber = cardNumber.trim(),
                        expiryDateIso = expiryIso.ifBlank { null },
                        isPinned = isPinned,
                        newFrontJpeg = fJpeg?.takeIf { it.isNotEmpty() },
                        newFrontThumbJpeg = fThumb?.takeIf { it.isNotEmpty() },
                        newBackJpeg = bJpeg?.takeIf { it.isNotEmpty() },
                        newBackThumbJpeg = bThumb?.takeIf { it.isNotEmpty() },
                        removeBackImage = removeBackFlag,
                    )
                }
            }
            val request = requestResult.getOrNull()
            if (request == null) {
                isSaving = false
                errorMessage = errSaveFailed
                return@launch
            }
            val result = saveCard(request)
            isSaving = false
            result.onSuccess { onSaved(it) }
                .onFailure { errorMessage = errSaveFailed }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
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
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = onBack,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("add_card_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                    Text(
                        text = stringResource(
                            if (editCardId != null) R.string.edit_card_title else R.string.add_card_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Button(
                        onClick = { performSave() },
                        enabled = !isSaving && !isLoadingExisting,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("add_card_save_button"),
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
    ) { padding ->
        if (isLoadingExisting) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(strokeWidth = 2.5.dp)
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (isSaving) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    RoundedCornerShape(8.dp),
                                )
                                .padding(12.dp),
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.card_saving),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.errorContainer,
                                    RoundedCornerShape(8.dp),
                                )
                                .padding(12.dp)
                                .testTag("add_card_error_text"),
                        )
                    }

                    // Card Type Dropdown (NO bank/payment/ATM/credit/debit cards)
                    ExposedDropdownMenuBox(
                        expanded = typeMenuExpanded,
                        onExpandedChange = { typeMenuExpanded = !typeMenuExpanded },
                    ) {
                        OutlinedTextField(
                            value = stringResource(selectedType.labelRes),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.card_type_label)) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeMenuExpanded)
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .testTag("add_card_type_dropdown"),
                        )
                        ExposedDropdownMenu(
                            expanded = typeMenuExpanded,
                            onDismissRequest = { typeMenuExpanded = false },
                        ) {
                            CardType.entries.forEach { type ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(type.labelRes)) },
                                    onClick = {
                                        selectedTypeCode = type.code
                                        typeMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }

                    if (selectedType == CardType.OTHER) {
                        OutlinedTextField(
                            value = customTypeName,
                            onValueChange = { customTypeName = it },
                            label = { Text(stringResource(R.string.custom_type_label)) },
                            placeholder = { Text(stringResource(R.string.custom_type_hint)) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_card_custom_type_input"),
                        )
                    }

                    // Front and Back Photo Capture/Import sections
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    CardPhotoSection(
                        label = stringResource(R.string.card_front_label),
                        bitmap = frontPreview,
                        hasCamera = hasCamera,
                        onCamera = { launchCamera(CardSide.FRONT) },
                        onGallery = { launchGallery(CardSide.FRONT) },
                        onCropRotate = {
                            frontPreview?.takeIf { !it.isRecycled }?.let {
                                pendingCropBitmap = it
                                activeCropSide = CardSide.FRONT
                            }
                        },
                        onRemove = null,
                        tagPrefix = "front",
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    CardPhotoSection(
                        label = stringResource(R.string.card_back_label),
                        bitmap = backPreview,
                        hasCamera = hasCamera,
                        onCamera = { launchCamera(CardSide.BACK) },
                        onGallery = { launchGallery(CardSide.BACK) },
                        onCropRotate = {
                            backPreview?.takeIf { !it.isRecycled }?.let {
                                pendingCropBitmap = it
                                activeCropSide = CardSide.BACK
                            }
                        },
                        onRemove = if (backPreview != null) {
                            {
                                backPreview = null
                                backModified = false
                                removeBackFlag = true
                            }
                        } else null,
                        tagPrefix = "back",
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Metadata Fields
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(stringResource(R.string.card_title_label)) },
                        placeholder = { Text(stringResource(R.string.card_title_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_card_title_input"),
                    )

                    OutlinedTextField(
                        value = holderName,
                        onValueChange = { holderName = it },
                        label = { Text(stringResource(R.string.card_holder_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_card_holder_input"),
                    )

                    OutlinedTextField(
                        value = cardNumber,
                        onValueChange = { cardNumber = it },
                        label = { Text(stringResource(R.string.card_number_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_card_number_input"),
                    )

                    // Expiry Date Picker row
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.card_expiry_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showDatePicker = true },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("add_card_expiry_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DateRange,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = expiryIso.ifBlank {
                                        stringResource(R.string.card_expiry_pick)
                                    }
                                )
                            }
                            if (expiryIso.isNotBlank()) {
                                TextButton(
                                    onClick = { expiryIso = "" },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(stringResource(R.string.card_expiry_clear))
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Checkbox(
                            checked = isPinned,
                            onCheckedChange = { isPinned = it },
                            modifier = Modifier.testTag("add_card_pin_checkbox"),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.card_pin_checkbox),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = expiryIso.takeIf { it.isNotBlank() }?.let { iso ->
            runCatching {
                LocalDate.parse(iso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val local = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            expiryIso = local.toString()
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardPhotoSection(
    label: String,
    bitmap: Bitmap?,
    hasCamera: Boolean,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onCropRotate: () -> Unit,
    onRemove: (() -> Unit)?,
    tagPrefix: String,
) {
    val safeBitmap = bitmap?.takeIf { !it.isRecycled }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(
                    if (safeBitmap != null) R.string.card_side_added else R.string.card_side_missing
                ),
                style = MaterialTheme.typography.labelMedium,
                color = if (safeBitmap != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        if (safeBitmap != null) {
            val imageBitmap = remember(safeBitmap) { safeBitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = label,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.586f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(8.dp),
                    ),
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasCamera) {
                OutlinedButton(
                    onClick = onCamera,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${tagPrefix}_camera_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.card_capture_photo))
                }
            }
            OutlinedButton(
                onClick = onGallery,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("${tagPrefix}_gallery_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.card_import_photo))
            }
            if (safeBitmap != null) {
                OutlinedButton(
                    onClick = onCropRotate,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${tagPrefix}_crop_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CropRotate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.card_crop_rotate))
                }
            }
            if (onRemove != null) {
                TextButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("${tagPrefix}_remove_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.card_remove_photo),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
