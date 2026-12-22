package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Memory-safe image decoder/encoder for low-RAM (2GB) devices.
 * Always downsamples using inJustDecodeBounds + inSampleSize, handles EXIF orientation,
 * supports HEIC/WEBP/PNG via ImageDecoder fallback (software allocator),
 * supports crop and 90-degree rotation, and never crashes on bad URIs or OOM.
 */
object ImageProcessor {
    const val MAX_CARD_DIMENSION_PX = 1600
    const val MAX_THUMB_DIMENSION_PX = 360
    const val CARD_JPEG_QUALITY = 85
    const val THUMB_JPEG_QUALITY = 72
    private const val MAX_INPUT_BYTES = 25 * 1024 * 1024 // 25 MB safety cap

    fun decodeFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = MAX_CARD_DIMENSION_PX,
    ): Bitmap? {
        return try {
            val resolver = context.applicationContext.contentResolver
            val rawBytes = resolver.openInputStream(uri)?.use { stream ->
                readBounded(stream, MAX_INPUT_BYTES)
            } ?: return null

            try {
                decodeFromBytes(rawBytes, maxDimension)
            } finally {
                rawBytes.fill(0)
            }
        } catch (_: SecurityException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun decodeFromBytes(bytes: ByteArray, maxDimension: Int = MAX_CARD_DIMENSION_PX): Bitmap? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val decoded = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } else {
                null
            }

            if (decoded != null) {
                val oriented = applyExifOrientation(bytes, decoded)
                scaleDownIfNeeded(oriented, maxDimension)
            } else {
                decodeWithImageDecoderFallback(bytes, maxDimension)
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeWithImageDecoderFallback(bytes: ByteArray, maxDimension: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                // Must use software allocator so crop/rotate/compress never crash on HARDWARE bitmaps.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val largest = max(w, h)
                if (largest > maxDimension && largest > 0) {
                    val ratio = maxDimension.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (w * ratio).roundToInt().coerceAtLeast(1),
                        (h * ratio).roundToInt().coerceAtLeast(1),
                    )
                }
            }
            scaleDownIfNeeded(decoded, maxDimension)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun decodeThumbnailFromJpeg(bytes: ByteArray): Bitmap? =
        decodeFromBytes(bytes, MAX_THUMB_DIMENSION_PX)

    fun compressCardJpeg(bitmap: Bitmap): ByteArray {
        if (bitmap.isRecycled) return ByteArray(0)
        val scaled = scaleDownIfNeeded(bitmap, MAX_CARD_DIMENSION_PX)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, CARD_JPEG_QUALITY, out)
        if (scaled !== bitmap) scaled.recycle()
        return out.toByteArray()
    }

    fun compressThumbnailJpeg(bitmap: Bitmap): ByteArray {
        if (bitmap.isRecycled) return ByteArray(0)
        val scaled = scaleDownIfNeeded(bitmap, MAX_THUMB_DIMENSION_PX)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, out)
        if (scaled !== bitmap) scaled.recycle()
        return out.toByteArray()
    }

    fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        if (bitmap.isRecycled) return bitmap
        val normalized = ((degrees % 360f) + 360f) % 360f
        if (normalized == 0f) return bitmap
        return try {
            val matrix = Matrix().apply { postRotate(normalized) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: OutOfMemoryError) {
            bitmap
        } catch (_: Exception) {
            bitmap
        }
    }

    /**
     * Crops a bitmap using normalized [0f..1f] rectangle coordinates.
     */
    fun cropNormalized(bitmap: Bitmap, rect: RectF): Bitmap {
        if (bitmap.isRecycled || bitmap.width <= 1 || bitmap.height <= 1) return bitmap
        return try {
            val left = (rect.left.coerceIn(0f, 1f) * bitmap.width).roundToInt()
                .coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
            val top = (rect.top.coerceIn(0f, 1f) * bitmap.height).roundToInt()
                .coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
            val right = (rect.right.coerceIn(0f, 1f) * bitmap.width).roundToInt()
                .coerceIn(left + 1, bitmap.width)
            val bottom = (rect.bottom.coerceIn(0f, 1f) * bitmap.height).roundToInt()
                .coerceIn(top + 1, bitmap.height)
            val w = (right - left).coerceAtLeast(1)
            val h = (bottom - top).coerceAtLeast(1)
            if (left == 0 && top == 0 && w == bitmap.width && h == bitmap.height) return bitmap
            Bitmap.createBitmap(bitmap, left, top, w, h)
        } catch (_: OutOfMemoryError) {
            bitmap
        } catch (_: Exception) {
            bitmap
        }
    }

    fun calculateInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        var curW = width
        var curH = height
        while (max(curW, curH) > maxDimension * 2) {
            sample *= 2
            curW /= 2
            curH /= 2
        }
        return sample
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        if (bitmap.isRecycled) return bitmap
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDimension) return bitmap
        return try {
            val ratio = maxDimension.toFloat() / largest.toFloat()
            val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
            val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } catch (_: OutOfMemoryError) {
            bitmap
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun applyExifOrientation(bytes: ByteArray, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return try {
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (transformed !== bitmap) bitmap.recycle()
            transformed
        } catch (_: OutOfMemoryError) {
            bitmap
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val buffer = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
