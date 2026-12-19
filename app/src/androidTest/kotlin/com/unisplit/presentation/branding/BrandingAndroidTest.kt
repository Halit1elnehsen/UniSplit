package com.unisplit.presentation.branding

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unisplit.MainActivity
import com.unisplit.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrandingAndroidTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun launcherIconsLoadAsAdaptiveIconsAndRenderBrandColors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val activity = ComponentName(context, MainActivity::class.java)
        val launcherIcon = context.packageManager.getActivityIcon(activity)

        assertTrue(launcherIcon is AdaptiveIconDrawable)
        listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round).forEach { iconId ->
            val icon = context.getDrawable(iconId)
            assertTrue("Icon $iconId must be adaptive", icon is AdaptiveIconDrawable)
            val bitmap = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
            icon!!.setBounds(0, 0, bitmap.width, bitmap.height)
            icon.draw(Canvas(bitmap))
            assertTrue("Icon $iconId must render its amber mark", bitmap.hasAmberPixel())
            assertTrue("Icon $iconId must render the approved background", bitmap.hasCreamPixel())
            val masks = listOf(
                "circle" to Path().apply {
                    addCircle(216f, 216f, 216f, Path.Direction.CW)
                },
                "rounded" to Path().apply {
                    addRoundRect(
                        RectF(0f, 0f, 432f, 432f),
                        116f,
                        116f,
                        Path.Direction.CW
                    )
                }
            )
            masks.forEach { (maskName, mask) ->
                val masked = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(masked)
                canvas.clipPath(mask)
                icon.setBounds(0, 0, masked.width, masked.height)
                icon.draw(canvas)
                assertTrue(
                    "Icon $iconId must survive launcher mask $maskName",
                    masked.hasAmberPixel()
                )
            }
        }
    }

    @Test
    fun splashPiecesMoveTogetherAndSplashEndsWithoutAuthResult() {
        compose.mainClock.autoAdvance = false
        var splashFinished = false
        val splashVisible = mutableStateOf(true)
        compose.setContent {
            if (splashVisible.value) {
                BrandSplashOverlay(onFinished = {
                    splashFinished = true
                    splashVisible.value = false
                })
            }
        }
        compose.mainClock.advanceTimeBy(16)
        compose.onNodeWithTag("branding.splash").assertIsDisplayed()
        // The clickable splash container merges child semantics; inspect the unmerged tree.
        val leftStartBounds = compose.onNodeWithTag(
            "branding.splash.left",
            useUnmergedTree = true
        ).getBoundsInRoot()
        val rightStartBounds = compose.onNodeWithTag(
            "branding.splash.right",
            useUnmergedTree = true
        ).getBoundsInRoot()
        val leftStart = leftStartBounds.left +
            (leftStartBounds.right - leftStartBounds.left) / 2f
        val rightStart = rightStartBounds.left +
            (rightStartBounds.right - rightStartBounds.left) / 2f
        assertTrue(leftStart < rightStart)

        compose.mainClock.advanceTimeBy(400)
        val leftJoinedBounds = compose.onNodeWithTag(
            "branding.splash.left",
            useUnmergedTree = true
        ).getBoundsInRoot()
        val rightJoinedBounds = compose.onNodeWithTag(
            "branding.splash.right",
            useUnmergedTree = true
        ).getBoundsInRoot()
        val leftJoined = leftJoinedBounds.left +
            (leftJoinedBounds.right - leftJoinedBounds.left) / 2f
        val rightJoined = rightJoinedBounds.left +
            (rightJoinedBounds.right - rightJoinedBounds.left) / 2f
        assertTrue((rightJoined - leftJoined) < (rightStart - leftStart))

        compose.mainClock.advanceTimeBy(300)
        compose.onAllNodesWithTag("branding.splash").assertCountEquals(0)
        compose.runOnIdle { assertTrue(splashFinished) }
    }

    private fun Bitmap.hasAmberPixel(): Boolean = (0 until height).any { y ->
        (0 until width).any { x ->
            val color = getPixel(x, y)
            android.graphics.Color.red(color) > 210 &&
                android.graphics.Color.green(color) in 125..190 &&
                android.graphics.Color.blue(color) < 110
        }
    }

    private fun Bitmap.hasCreamPixel(): Boolean = (0 until height).any { y ->
        (0 until width).any { x ->
            val color = getPixel(x, y)
            android.graphics.Color.red(color) > 230 &&
                android.graphics.Color.green(color) > 220 &&
                android.graphics.Color.blue(color) > 190
        }
    }
}
