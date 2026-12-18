package com.unisplit

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream

internal fun SemanticsNodeInteraction.saveCiScreenshot(name: String) {
    require(name.matches(Regex("[a-z0-9-]+\\.png")))
    val directory =
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "ci-screenshots")
    check(directory.mkdirs() || directory.isDirectory)
    val bitmap = captureToImage().asAndroidBitmap()
    FileOutputStream(File(directory, name)).use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
    }
    bitmap.recycle()
}
