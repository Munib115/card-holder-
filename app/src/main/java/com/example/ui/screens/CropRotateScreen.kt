package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.util.ImageProcessor
import kotlin.math.hypot
import kotlin.math.min

private enum class DragTarget { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE }

@Composable
fun CropRotateScreen(
    sourceBitmap: Bitmap,
    onApply: (Bitmap) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)

    var workingBitmap by remember(sourceBitmap) { mutableStateOf(sourceBitmap) }
    var cropLeft by remember { mutableStateOf(0.05f) }
    var cropTop by remember { mutableStateOf(0.08f) }
    var cropRight by remember { mutableStateOf(0.95f) }
    var cropBottom by remember { mutableStateOf(0.92f) }

    val handleHitRadiusPx = with(LocalDensity.current) { 36.dp.toPx() }
    val minCropSpan = 0.15f

    fun resetCrop() {
        cropLeft = 0.05f
        cropTop = 0.08f
        cropRight = 0.95f
        cropBottom = 0.92f
    }

    fun rotate(degrees: Float) {
        val next = ImageProcessor.rotateBitmap(workingBitmap, degrees)
        workingBitmap = next
        resetCrop()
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
                        onClick = onCancel,
                        modifier = Modifier.testTag("crop_cancel_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_cancel),
                        )
                    }
                    Text(
                        text = stringResource(R.string.crop_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Button(
                        onClick = {
                            val rect = RectF(cropLeft, cropTop, cropRight, cropBottom)
                            val cropped = ImageProcessor.cropNormalized(workingBitmap, rect)
                            onApply(cropped)
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("crop_apply_button"),
                    ) {
                        Text(stringResource(R.string.crop_apply))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    ),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.crop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { rotate(-90f) },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("crop_rotate_left_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.RotateLeft,
                            contentDescription = stringResource(R.string.crop_rotate_left),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = { rotate(90f) },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("crop_rotate_right_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.RotateRight,
                            contentDescription = stringResource(R.string.crop_rotate_right),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = { resetCrop() },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("crop_reset_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = stringResource(R.string.crop_reset),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF0C0D0C))
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (workingBitmap.isRecycled || !constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
                return@BoxWithConstraints
            }
            val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val bmpW = workingBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = workingBitmap.height.toFloat().coerceAtLeast(1f)
            val scale = min(containerW / bmpW, containerH / bmpH)
            val drawnW = (bmpW * scale).takeIf { it.isFinite() && it > 0f } ?: containerW
            val drawnH = (bmpH * scale).takeIf { it.isFinite() && it > 0f } ?: containerH
            val density = LocalDensity.current

            val imageBitmap = remember(workingBitmap) { workingBitmap.asImageBitmap() }

            Box(
                modifier = Modifier
                    .size(
                        width = with(density) { drawnW.toDp() },
                        height = with(density) { drawnH.toDp() },
                    ),
            ) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )

                val accent = MaterialTheme.colorScheme.primary
                var activeTarget by remember { mutableStateOf(DragTarget.NONE) }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(drawnW, drawnH) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val lx = cropLeft * drawnW
                                    val ty = cropTop * drawnH
                                    val rx = cropRight * drawnW
                                    val by = cropBottom * drawnH
                                    activeTarget = when {
                                        hypot(start.x - lx, start.y - ty) <= handleHitRadiusPx -> DragTarget.TOP_LEFT
                                        hypot(start.x - rx, start.y - ty) <= handleHitRadiusPx -> DragTarget.TOP_RIGHT
                                        hypot(start.x - lx, start.y - by) <= handleHitRadiusPx -> DragTarget.BOTTOM_LEFT
                                        hypot(start.x - rx, start.y - by) <= handleHitRadiusPx -> DragTarget.BOTTOM_RIGHT
                                        start.x in lx..rx && start.y in ty..by -> DragTarget.MOVE
                                        else -> DragTarget.NONE
                                    }
                                },
                                onDragEnd = { activeTarget = DragTarget.NONE },
                                onDragCancel = { activeTarget = DragTarget.NONE },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val dx = drag.x / drawnW
                                    val dy = drag.y / drawnH
                                    when (activeTarget) {
                                        DragTarget.TOP_LEFT -> {
                                            cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minCropSpan)
                                            cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minCropSpan)
                                        }
                                        DragTarget.TOP_RIGHT -> {
                                            cropRight = (cropRight + dx).coerceIn(cropLeft + minCropSpan, 1f)
                                            cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minCropSpan)
                                        }
                                        DragTarget.BOTTOM_LEFT -> {
                                            cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minCropSpan)
                                            cropBottom = (cropBottom + dy).coerceIn(cropTop + minCropSpan, 1f)
                                        }
                                        DragTarget.BOTTOM_RIGHT -> {
                                            cropRight = (cropRight + dx).coerceIn(cropLeft + minCropSpan, 1f)
                                            cropBottom = (cropBottom + dy).coerceIn(cropTop + minCropSpan, 1f)
                                        }
                                        DragTarget.MOVE -> {
                                            val w = cropRight - cropLeft
                                            val h = cropBottom - cropTop
                                            val nl = (cropLeft + dx).coerceIn(0f, 1f - w)
                                            val nt = (cropTop + dy).coerceIn(0f, 1f - h)
                                            cropLeft = nl
                                            cropRight = nl + w
                                            cropTop = nt
                                            cropBottom = nt + h
                                        }
                                        DragTarget.NONE -> Unit
                                    }
                                },
                            )
                        },
                ) {
                    val l = cropLeft * size.width
                    val t = cropTop * size.height
                    val r = cropRight * size.width
                    val b = cropBottom * size.height
                    val shade = Color.Black.copy(alpha = 0.55f)

                    // Outside dim bands
                    drawRect(shade, Offset.Zero, Size(size.width, t))
                    drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                    drawRect(shade, Offset(0f, t), Size(l, b - t))
                    drawRect(shade, Offset(r, t), Size(size.width - r, b - t))

                    // Crop outline
                    drawRect(
                        color = Color.White,
                        topLeft = Offset(l, t),
                        size = Size(r - l, b - t),
                        style = Stroke(width = 3f),
                    )

                    // Corner handles (crisp L-brackets)
                    val arm = 28f
                    val thick = 7f
                    val handleColor = accent
                    // Top-left
                    drawLine(handleColor, Offset(l, t), Offset(l + arm, t), strokeWidth = thick)
                    drawLine(handleColor, Offset(l, t), Offset(l, t + arm), strokeWidth = thick)
                    // Top-right
                    drawLine(handleColor, Offset(r, t), Offset(r - arm, t), strokeWidth = thick)
                    drawLine(handleColor, Offset(r, t), Offset(r, t + arm), strokeWidth = thick)
                    // Bottom-left
                    drawLine(handleColor, Offset(l, b), Offset(l + arm, b), strokeWidth = thick)
                    drawLine(handleColor, Offset(l, b), Offset(l, b - arm), strokeWidth = thick)
                    // Bottom-right
                    drawLine(handleColor, Offset(r, b), Offset(r - arm, b), strokeWidth = thick)
                    drawLine(handleColor, Offset(r, b), Offset(r, b - arm), strokeWidth = thick)
                }
            }
        }
    }
}
