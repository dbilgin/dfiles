package com.dbilgin.dfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.ui.screens.ImageViewerScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class PhotoZoomTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "zoom").toFile()
    private val viewer get() = compose.onNodeWithTag("viewer")

    @After fun cleanup() { folder.deleteRecursively() }

    // Measure a stripe in the rendered image, so a detector that stops after
    // receiving just the first movement of a pinch cannot pass these tests.
    private fun open(contentUri: Boolean = false) {
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        Canvas(bitmap).drawRect(180f, 0f, 220f, 300f, Paint().apply { color = Color.WHITE })
        val first = File(folder, "first.png")
        first.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val second = first.copyTo(File(folder, "second.png"))
        val uri = if (contentUri) FileProvider.getUriForFile(context, "com.dbilgin.dfiles.provider", first) else null
        compose.setContent {
            Box(Modifier.size(260.dp, 320.dp).testTag("viewer")) {
                ImageViewerScreen(if (uri == null) listOf(first.path, second.path) else listOf(uri.toString()),
                    0, onNavigateBack = {}, externalUri = uri)
            }
        }
        compose.waitUntil(5000) { stripeWidth() in 0.09f..0.11f }
    }

    private fun stripeWidth(): Float {
        val pixels = viewer.captureToImage().toPixelMap()
        return (0 until pixels.width).count { pixels[it, pixels.height / 2].red > .5f } / pixels.width.toFloat()
    }

    private fun pinch(start: Float, end: Float, focusX: Float = .5f) {
        viewer.performTouchInput {
            fun finger(side: Int, radius: Float) = Offset(width * (focusX + side * radius), center.y)
            down(0, finger(-1, start))
            down(1, finger(1, start))
            for (step in 1..16) {
                val radius = start + (end - start) * step / 16f
                updatePointerTo(0, finger(-1, radius))
                updatePointerTo(1, finger(1, radius))
                move()
            }
            up(1)
            up(0)
        }
        compose.waitForIdle()
    }

    @Test fun pinchAtFitPanThenZoomOutAndSwipeToNextPhoto() {
        open()
        pinch(.1f, .3f)
        assertEquals(.3f, stripeWidth(), .015f)
        viewer.performTouchInput { swipeLeft() }
        compose.onNodeWithText("first.png").assertIsDisplayed()
        assertTrue(stripeWidth() < .05f)
        pinch(.4f, .08f)
        assertEquals(.1f, stripeWidth(), .015f)
        viewer.performTouchInput { swipeLeft() }
        compose.onNodeWithText("second.png").assertIsDisplayed()
    }

    @Test fun offCenterPinchKeepsItsFocusAndRespectsLetterboxing() {
        open()
        pinch(.1f, .15f, focusX = .65f)
        // The middle stripe should move left when zooming toward the right.
        // At 1.5x this landscape photo still fits vertically, so it cannot pan up.
        viewer.performTouchInput { swipeUp() }
        val pixels = viewer.captureToImage().toPixelMap()
        val stripe = (0 until pixels.width).filter { pixels[it, pixels.height / 2].red > .5f }
        assertEquals(.425f, stripe.average().toFloat() / pixels.width, .015f)
        assertTrue(pixels[pixels.width / 4, pixels.height * 3 / 4].blue > .9f)
        viewer.performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("first.png").assertDoesNotExist()
    }

    @Test fun pinchAfterDoubleTapContinuesThroughEveryMoveOnContentUri() {
        open(contentUri = true)
        viewer.performTouchInput { doubleClick() }
        assertEquals(.25f, stripeWidth(), .015f)
        pinch(.2f, .32f)
        assertEquals(.4f, stripeWidth(), .015f)
        pinch(.1f, .3f)
        assertEquals(.5f, stripeWidth(), .015f)
        pinch(.3f, .12f)
        assertEquals(.2f, stripeWidth(), .015f)
        viewer.performTouchInput { doubleClick() }
        assertEquals(.1f, stripeWidth(), .015f)
    }
}
