package com.unisplit.presentation.expense

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Safely decodes, downscales, and JPEG-compresses receipt photos from Gallery or Camera.
 * Re-encoding to JPEG also strips EXIF metadata (such as GPS coordinates) before upload.
 */
object ReceiptImageProcessor {
    private const val MAX_DIMENSION_PX = 1600
    private const val JPEG_QUALITY = 82
    private const val MIN_JPEG_QUALITY = 40
    private const val JPEG_QUALITY_STEP = 15
    private const val MAX_OUTPUT_BYTES = 1_500_000

    fun createCameraCaptureUri(context: Context): Uri {
        val dir = File(context.cacheDir, "receipt_captures").apply { mkdirs() }
        val file = File(dir, "receipt_${UUID.randomUUID()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun persistDraftReceipt(context: Context, bytes: ByteArray): String? = runCatching {
        val dir = File(context.cacheDir, "receipt_drafts").apply { mkdirs() }
        val file = File(dir, "draft_${UUID.randomUUID()}.jpg")
        file.writeBytes(bytes)
        file.absolutePath
    }.getOrNull()

    fun deleteFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    fun deleteCaptureUriQuietly(context: Context, uri: Uri?) {
        if (uri == null) return
        runCatching {
            context.contentResolver.delete(uri, null, null)
        }
    }

    fun clearAllTemporaryReceipts(context: Context) {
        runCatching {
            File(context.cacheDir, "receipt_drafts").listFiles()?.forEach { it.delete() }
            File(context.cacheDir, "receipt_captures").listFiles()?.forEach { it.delete() }
        }
    }

    @Suppress("ReturnCount")
    fun compressReceiptUri(contentResolver: ContentResolver, uri: Uri): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val openedBounds = contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
            true
        } ?: false
        if (!openedBounds || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        try {
            val scaled = scaleIfNeeded(decoded)
            try {
                encodeJpegWithinLimit(scaled)
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }.getOrNull()

    private fun computeInSampleSize(width: Int, height: Int): Int {
        var sample = 1
        var halfW = width / 2
        var halfH = height / 2
        while (halfW / sample >= MAX_DIMENSION_PX && halfH / sample >= MAX_DIMENSION_PX) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun scaleIfNeeded(bitmap: Bitmap): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= MAX_DIMENSION_PX) return bitmap
        val ratio = MAX_DIMENSION_PX.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun encodeJpegWithinLimit(bitmap: Bitmap): ByteArray? {
        var quality = JPEG_QUALITY
        while (quality >= MIN_JPEG_QUALITY) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= MAX_OUTPUT_BYTES) return bytes
            quality -= JPEG_QUALITY_STEP
        }
        return null
    }
}
