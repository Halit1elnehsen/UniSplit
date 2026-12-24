package com.unisplit.presentation.payment

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

sealed interface PdfReadResult {
    data class Success(val bytes: ByteArray, val fileName: String) : PdfReadResult
    data object InvalidFormat : PdfReadResult
    data object FileTooLarge : PdfReadResult
    data object ReadFailed : PdfReadResult
}

object PaymentReceiptProcessor {
    const val MAX_PDF_BYTES = 5 * 1024 * 1024
    private const val DEFAULT_FILE_NAME = "dekont.pdf"
    private const val MAX_FILE_NAME_LENGTH = 120
    private const val STREAM_BUFFER_SIZE = 16 * 1024
    private const val KILOBYTE = 1024.0
    private const val MEGABYTE = 1024.0 * 1024.0
    private const val PDF_EXTENSION = ".pdf"
    private val PDF_MAGIC = "%PDF-".toByteArray(Charsets.US_ASCII)

    fun isValidPdfBytes(bytes: ByteArray): Boolean {
        if (bytes.size < PDF_MAGIC.size || bytes.size > MAX_PDF_BYTES) return false
        return PDF_MAGIC.indices.all { idx -> bytes[idx] == PDF_MAGIC[idx] }
    }

    @Suppress("ReturnCount")
    fun readAndValidatePdf(contentResolver: ContentResolver, uri: Uri): PdfReadResult {
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull()?.lowercase(Locale.US)
        if (mime != null &&
            mime != "application/pdf" &&
            mime != "application/octet-stream"
        ) {
            return PdfReadResult.InvalidFormat
        }
        val bytes = readBoundedBytes(contentResolver, uri) ?: return PdfReadResult.ReadFailed
        if (bytes.size > MAX_PDF_BYTES) return PdfReadResult.FileTooLarge
        if (!isValidPdfBytes(bytes)) return PdfReadResult.InvalidFormat
        val fileName = resolveSanitizedFileName(contentResolver, uri)
        return PdfReadResult.Success(bytes = bytes, fileName = fileName)
    }

    fun formatFileSize(sizeBytes: Int): String = when {
        sizeBytes >= MEGABYTE -> String.format(Locale.US, "%.1f MB", sizeBytes / MEGABYTE)
        sizeBytes >= KILOBYTE -> String.format(Locale.US, "%.0f KB", sizeBytes / KILOBYTE)
        else -> "$sizeBytes B"
    }

    fun persistDraftPdf(context: Context, bytes: ByteArray): String? = runCatching {
        if (!isValidPdfBytes(bytes)) return null
        val dir = File(context.cacheDir, "payment_pdf_drafts").apply { mkdirs() }
        val file = File.createTempFile("payment_draft_", PDF_EXTENSION, dir)
        file.writeBytes(bytes)
        file.absolutePath
    }.getOrNull()

    fun deleteFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    @Suppress("TooGenericExceptionCaught")
    fun renderPdfPages(
        context: Context,
        pdfBytes: ByteArray,
        maxPages: Int = 5,
        maxWidthPx: Int = 1080
    ): List<Bitmap> {
        if (!isValidPdfBytes(pdfBytes)) return emptyList()
        val tempDir = File(context.cacheDir, "payment_pdf_preview").apply { mkdirs() }
        val tempFile = File.createTempFile("preview_", ".pdf", tempDir)
        return try {
            tempFile.writeBytes(pdfBytes)
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = minOf(renderer.pageCount, maxPages.coerceAtLeast(1))
                    buildList {
                        for (index in 0 until count) {
                            renderer.openPage(index).use { page ->
                                val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1))
                                    .coerceAtMost(2f)
                                val width = (page.width * scale).roundToInt().coerceAtLeast(1)
                                val height = (page.height * scale).roundToInt().coerceAtLeast(1)
                                val bitmap = Bitmap.createBitmap(
                                    width,
                                    height,
                                    Bitmap.Config.ARGB_8888
                                )
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                )
                                add(bitmap)
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun readBoundedBytes(contentResolver: ContentResolver, uri: Uri): ByteArray? =
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_PDF_BYTES) {
                        return@use ByteArray(MAX_PDF_BYTES + 1)
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull()

    private fun resolveSanitizedFileName(contentResolver: ContentResolver, uri: Uri): String {
        val raw = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                }
        }.getOrNull()
        val cleaned = raw
            .orEmpty()
            .trim()
            .replace(Regex("[/\\\\]+"), "_")
            .take(MAX_FILE_NAME_LENGTH)
        if (cleaned.isBlank()) return DEFAULT_FILE_NAME
        return if (cleaned.lowercase(Locale.US).endsWith(PDF_EXTENSION)) {
            cleaned
        } else {
            "${cleaned.take(MAX_FILE_NAME_LENGTH - PDF_EXTENSION.length)}$PDF_EXTENSION"
        }
    }
}
