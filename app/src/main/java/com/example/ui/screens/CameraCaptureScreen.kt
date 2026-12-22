package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.util.ImageProcessor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures card images directly in memory using CameraX OnImageCapturedCallback.
 * No plain image is ever written to cache, gallery, or external storage.
 */
@Composable
fun CameraCaptureScreen(
    isBackSide: Boolean,
    onCaptured: (Bitmap) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val lifecycleOwner = LocalLifecycleOwner.current

    var flashEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var cameraUnavailable by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val isDisposed = remember { AtomicBoolean(false) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    // TextureView (COMPATIBLE) avoids SurfaceView crashes/black-screen under Compose overlays and FLAG_SECURE.
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(Unit) {
        isDisposed.set(false)
        onDispose {
            isDisposed.set(true)
            runCatching { captureExecutor.shutdown() }
        }
    }

    DisposableEffect(lifecycleOwner) {
        var boundProvider: ProcessCameraProvider? = null
        val future = runCatching { ProcessCameraProvider.getInstance(appContext) }.getOrNull()
        if (future == null) {
            cameraUnavailable = true
        } else {
            future.addListener({
                if (isDisposed.get() ||
                    lifecycleOwner.lifecycle.currentState == Lifecycle.State.DESTROYED
                ) {
                    return@addListener
                }
                try {
                    val provider = future.get()
                    boundProvider = provider
                    val selector = when {
                        provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                            CameraSelector.DEFAULT_BACK_CAMERA
                        provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> {
                            cameraUnavailable = true
                            return@addListener
                        }
                    }
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                    boundCamera = cam
                    hasFlashUnit = cam.cameraInfo.hasFlashUnit()
                } catch (_: Throwable) {
                    cameraUnavailable = true
                }
            }, ContextCompat.getMainExecutor(appContext))
        }

        onDispose {
            boundCamera = null
            runCatching { boundProvider?.unbindAll() }
        }
    }

    val captureFailedLabel = stringResource(R.string.camera_capture_failed)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (!cameraUnavailable) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )

            // Flat ID-card framing guide overlay (ID-1 ratio ~1.586:1)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
            ) {
                drawRect(color = Color.Black.copy(alpha = 0.5f))
                val maxW = size.width * 0.86f
                val maxH = size.height * 0.55f
                val ratio = 1.586f
                var frameW = maxW
                var frameH = frameW / ratio
                if (frameH > maxH) {
                    frameH = maxH
                    frameW = frameH * ratio
                }
                val left = (size.width - frameW) / 2f
                val top = (size.height - frameH) / 2f
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = CornerRadius(16f, 16f),
                    blendMode = BlendMode.Clear,
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(left, top),
                    size = Size(frameW, frameH),
                    cornerRadius = CornerRadius(16f, 16f),
                    style = Stroke(width = 4f),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.card_camera_unavailable),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("camera_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = Color.White,
                    )
                }
                Text(
                    text = stringResource(
                        if (isBackSide) R.string.camera_title_back else R.string.camera_title_front
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                IconButton(
                    onClick = {
                        if (!hasFlashUnit) return@IconButton
                        val next = !flashEnabled
                        val ok = runCatching {
                            imageCapture.flashMode = if (next) {
                                ImageCapture.FLASH_MODE_ON
                            } else {
                                ImageCapture.FLASH_MODE_OFF
                            }
                            true
                        }.getOrDefault(false)
                        if (ok) flashEnabled = next
                    },
                    enabled = !cameraUnavailable && hasFlashUnit && boundCamera != null,
                    modifier = Modifier.testTag("camera_flash_button"),
                ) {
                    Icon(
                        imageVector = if (flashEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                        contentDescription = stringResource(R.string.camera_flash_toggle),
                        tint = if (hasFlashUnit) Color.White else Color.White.copy(alpha = 0.35f),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        color = Color(0xFFFFB4AB),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                } else if (!cameraUnavailable) {
                    Text(
                        text = stringResource(R.string.camera_hint),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (!cameraUnavailable) {
                    Surface(
                        onClick = {
                            if (isCapturing || isDisposed.get() || captureExecutor.isShutdown) return@Surface
                            isCapturing = true
                            errorText = null
                            try {
                                imageCapture.takePicture(
                                    captureExecutor,
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val bitmap = try {
                                                decodeImageProxy(image)
                                            } finally {
                                                runCatching { image.close() }
                                            }
                                            runCatching {
                                                ContextCompat.getMainExecutor(appContext).execute {
                                                    if (isDisposed.get()) return@execute
                                                    isCapturing = false
                                                    if (bitmap != null) {
                                                        onCaptured(bitmap)
                                                    } else {
                                                        errorText = captureFailedLabel
                                                    }
                                                }
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            runCatching {
                                                ContextCompat.getMainExecutor(appContext).execute {
                                                    if (isDisposed.get()) return@execute
                                                    isCapturing = false
                                                    errorText = captureFailedLabel
                                                }
                                            }
                                        }
                                    },
                                )
                            } catch (_: Throwable) {
                                isCapturing = false
                                errorText = captureFailedLabel
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White,
                        modifier = Modifier
                            .size(width = 76.dp, height = 56.dp)
                            .testTag("camera_shutter_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isCapturing) {
                                CircularProgressIndicator(
                                    color = Color(0xFF1B4D3E),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(24.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.CameraAlt,
                                    contentDescription = stringResource(R.string.camera_shutter),
                                    tint = Color(0xFF1B4D3E),
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun decodeImageProxy(image: ImageProxy): Bitmap? {
    return try {
        val rotation = image.imageInfo.rotationDegrees.toFloat()
        val raw = run {
            val plane = image.planes.firstOrNull()
            val decodedFromPlane = if (plane != null) {
                val buffer = plane.buffer
                buffer.rewind()
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                try {
                    ImageProcessor.decodeFromBytes(bytes)
                } finally {
                    bytes.fill(0)
                }
            } else {
                null
            }
            decodedFromPlane ?: runCatching { image.toBitmap() }.getOrNull()
        } ?: return null

        if (rotation != 0f && !raw.isRecycled) {
            val rotated = ImageProcessor.rotateBitmap(raw, rotation)
            if (rotated !== raw) raw.recycle()
            rotated
        } else {
            raw
        }
    } catch (_: Throwable) {
        null
    }
}
