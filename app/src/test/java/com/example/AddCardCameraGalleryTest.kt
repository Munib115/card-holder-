package com.example

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.AddEditCardScreen
import com.example.ui.screens.CropRotateScreen
import com.example.ui.theme.CardRakhoTheme
import com.example.util.ImageProcessor
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AddCardCameraGalleryTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private fun setAddEditContent() {
        composeTestRule.setContent {
            CardRakhoTheme {
                AddEditCardScreen(
                    editCardId = null,
                    loadCard = { null },
                    loadImage = { null },
                    saveCard = { Result.failure(IllegalStateException("unused")) },
                    onBeginExternalFlow = {},
                    onEndExternalFlow = {},
                    onSaved = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `tapping gallery button launches picker without crashing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setAddEditContent()

        composeTestRule.onNodeWithTag("front_gallery_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val started: Intent? = shadowOf(app).nextStartedActivity
        val hasError = composeTestRule.onAllNodes(hasTestTag("add_card_error_text"))
            .fetchSemanticsNodes().isNotEmpty()
        assertTrue("Expected gallery picker intent or handled error message", started != null || hasError)
    }

    @Test
    fun `tapping back gallery button also launches picker without crashing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setAddEditContent()

        composeTestRule.onNodeWithTag("back_gallery_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val started: Intent? = shadowOf(app).nextStartedActivity
        val hasError = composeTestRule.onAllNodes(hasTestTag("add_card_error_text"))
            .fetchSemanticsNodes().isNotEmpty()
        assertTrue("Expected gallery picker intent or handled error message", started != null || hasError)
    }

    @Test
    fun `tapping camera button without permission requests permission without crashing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        setAddEditContent()

        composeTestRule.onNodeWithTag("front_camera_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun `tapping camera button with permission granted opens camera screen and closes cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        setAddEditContent()

        composeTestRule.onNodeWithTag("front_camera_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("camera_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("front_gallery_button").assertIsDisplayed()
    }

    @Test
    fun `crop and rotate screen applies and returns bitmap without crashing`() {
        val source = Bitmap.createBitmap(400, 250, Bitmap.Config.ARGB_8888)
        var applied: Bitmap? = null
        composeTestRule.setContent {
            CardRakhoTheme {
                CropRotateScreen(
                    sourceBitmap = source,
                    onApply = { applied = it },
                    onCancel = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("crop_rotate_right_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("crop_apply_button").performClick()
        composeTestRule.waitForIdle()

        assertNotNull("Cropped rotated bitmap should be returned", applied)
    }

    @Test
    fun `image processor handles invalid uri, empty bytes, and corrupt bytes without crashing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertNull(ImageProcessor.decodeFromUri(app, Uri.parse("content://nonexistent.provider/item/1")))
        assertNull(ImageProcessor.decodeFromBytes(ByteArray(0)))
        // Should not throw on corrupt bytes (Robolectric's shadow BitmapFactory may return a stub bitmap).
        runCatching { ImageProcessor.decodeFromBytes(byteArrayOf(0x01, 0x02, 0x03)) }
            .onFailure { throw AssertionError("Corrupt bytes must not throw", it) }
    }

    @Test
    fun `image processor decodes and compresses valid bitmap safely`() {
        val source = Bitmap.createBitmap(320, 200, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        source.compress(Bitmap.CompressFormat.JPEG, 90, out)
        val decoded = ImageProcessor.decodeFromBytes(out.toByteArray())
        assertNotNull("Valid JPEG should decode cleanly", decoded)
        val rotated = ImageProcessor.rotateBitmap(decoded!!, 90f)
        assertNotNull(rotated)
        assertTrue(ImageProcessor.compressCardJpeg(rotated).isNotEmpty())
        assertTrue(ImageProcessor.compressThumbnailJpeg(rotated).isNotEmpty())
    }
}
