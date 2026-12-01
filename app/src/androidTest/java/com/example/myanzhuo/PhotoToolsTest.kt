package com.example.myanzhuo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class PhotoToolsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun cancellingNativePhotoPickerReturnsToTools() {
        waitFor("Photo Tools")
        ui.onNodeWithText("Photo Tools").performScrollTo().performClick()
        ui.onNodeWithText("Choose photo").performClick()
        cancelSystemSurface { it.contains("providers.media") || it.contains("documentsui") }
        waitFor("Photo Tools")
        ui.onNodeWithText("Edit photo").assertDoesNotExist()
    }

    @Test fun cropSoftSaveAndDeleteDraftWithoutDeletingExport() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val resolver = ui.activity.contentResolver
        val fixture = File.createTempFile("movia-photo-", ".jpg", ui.activity.cacheDir)
        lateinit var vm: DeskViewModel
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[DeskViewModel::class.java] }
        var output: Uri? = null
        try {
            fixture.outputStream().use { stream ->
                Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888).also { image ->
                    try {
                        image.eraseColor(Color.rgb(190, 133, 54))
                        check(image.compress(Bitmap.CompressFormat.JPEG, 90, stream))
                    } finally { image.recycle() }
                }
            }
            waitFor("Photo Tools")
            ui.onNodeWithText("Photo Tools").performScrollTo().performClick()
            waitFor("Choose photo")
            // The system picker delivers a content URI. This test supplies a controlled URI here.
            ui.runOnIdle { vm.import(listOf(Uri.fromFile(fixture))) }
            waitFor("Edit photo")
            ui.onNodeWithText("Rename").performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("Afternoon light")
            ui.onNodeWithText("Save").performScrollTo().performClick()
            waitFor("Afternoon light")
            ui.onNodeWithText("Crop").performScrollTo().performClick()
            ui.onNodeWithText("4:5").performClick()
            ui.onNodeWithText("Apply crop").performClick()
            waitFor("2400 × 3000")
            ui.onNodeWithText("Filters").performScrollTo().performClick()
            ui.onNodeWithText("Soft").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Intensity").performSemanticsAction(SemanticsActions.SetProgress) { it(30f) }
            ui.onNodeWithText("Apply").performScrollTo().performClick()
            waitFor("Soft · 30")
            ui.onNodeWithText("Export").performClick()
            waitFor("864 × 1080")
            ui.onNodeWithText("Save photo").performScrollTo().performClick()
            waitFor("Export complete")
            ui.runOnIdle { output = Uri.parse(requireNotNull(vm.output).uri) }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(requireNotNull(output)).use { BitmapFactory.decodeStream(it, null, bounds) }
            assertEquals("image/jpeg", bounds.outMimeType)
            assertEquals(864, bounds.outWidth)
            assertEquals(1080, bounds.outHeight)
            waitFor("Saved to your device")
            ui.onNodeWithText("Share").performScrollTo().performClick()
            cancelSystemSurface { it == "android" || it.contains("intentresolver") }
            waitFor("Export complete")

            ui.onNodeWithText("Back to projects").performScrollTo().performClick()
            ui.onNodeWithText("Drafts").performClick()
            ui.onNodeWithContentDescription("Actions for Afternoon light").performClick()
            ui.onNodeWithText("Delete draft").performClick()
            waitFor("Delete this draft?")
            ui.onNodeWithText("Delete").performClick()
            waitFor("No drafts yet")
            assertNotNull(resolver.openInputStream(requireNotNull(output))?.use { it.read() })
            assertTrue(fixture.length() > 0)
        } finally {
            output?.let { runCatching { resolver.delete(it, null, null) } }
            fixture.delete()
        }
    }

    private fun cancelSystemSurface(isExpected: (String) -> Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        fun awaitWindow(matches: (String) -> Boolean): Boolean {
            val deadline = SystemClock.uptimeMillis() + 30_000
            while (SystemClock.uptimeMillis() < deadline) {
                val owner = automation.rootInActiveWindow?.packageName?.toString()
                if (owner != null && matches(owner)) return true
                SystemClock.sleep(150)
            }
            return false
        }
        assertTrue("Expected a system-owned picker or chooser window", awaitWindow(isExpected))
        automation.waitForIdle(350, 10_000)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input keyevent 4")).use {
            it.readBytes()
        }
        assertTrue("Expected Movia to regain focus", awaitWindow { it == instrumentation.targetContext.packageName })
    }

    private fun waitFor(text: String) {
        ui.waitUntil(40_000) {
            runCatching { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
        }
    }
}
