package com.unisplit.presentation.expense

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReceiptImageProcessorTest {

    @Test
    fun compressReceiptUriDecodesAndCompressesRealPhotoAndDownscalesLargeBitmap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tempFile = File.createTempFile("receipt_src_", ".png", context.cacheDir)
        try {
            val source = Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.rgb(220, 140, 80))
            FileOutputStream(tempFile).use { out ->
                source.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            source.recycle()

            val compressed = ReceiptImageProcessor.compressReceiptUri(
                context.contentResolver,
                Uri.fromFile(tempFile)
            )
            assertNotNull("Expected non-null JPEG bytes from real photo", compressed)
            val bytes = compressed!!
            assertTrue(bytes.size > 3)
            assertTrue(
                "Output must start with JPEG SOI header",
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
            )
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertNotNull(decoded)
            assertTrue(maxOf(decoded.width, decoded.height) <= 1600)
            decoded.recycle()
        } finally {
            tempFile.delete()
        }
    }
}
