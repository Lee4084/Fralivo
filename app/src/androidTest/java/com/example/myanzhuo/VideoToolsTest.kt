package com.example.myanzhuo

import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class VideoToolsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun personalCenterProvidesBothLegalEntries() {
        await("Tools")
        ui.onNodeWithContentDescription("Personal center").performClick()
        await("App agreement")
        ui.onNodeWithText("Privacy policy").performClick()
        ui.onNodeWithText("Close").performScrollTo().performClick()
        ui.onNodeWithText("App agreement").performClick()
        ui.onNodeWithText("Close").performScrollTo().performClick()
        ui.onNodeWithText("Personal center").assertExists()
    }

    @Test fun cancelledBatchKeepsFinishedCaptionsAndOffersOnlyMissingClips() {
        val fixture = File(ui.activity.cacheDir, "movia-speech-video.mp4")
        assumeTrue("Place the 30-second H.264/AAC speech fixture in the app cache.", fixture.isFile)
        lateinit var vm: DeskViewModel
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[DeskViewModel::class.java] }
        await("Auto Captions")
        ui.onNodeWithText("Auto Captions").performScrollTo().performClick()
        await("Browse files")
        ui.runOnIdle { vm.import(List(3) { Uri.fromFile(fixture) }) }
        await("Prepare clips")
        ui.onNodeWithText("Continue").performScrollTo().performClick()
        await("English")
        if (vm.needsPreparation) {
            ui.onNodeWithText("Prepare on device").performScrollTo().performClick()
            ui.waitUntil(120_000) { vm.task == null && (vm.preparedConfirmation || vm.generationResult != null) }
            assertTrue(vm.generationResult, vm.preparedConfirmation)
        }
        ui.onAllNodesWithText("Generate captions").filterToOne(hasClickAction()).performScrollTo().performClick()
        ui.waitUntil(120_000) { vm.draft?.clips?.firstOrNull()?.cues?.isNotEmpty() == true && vm.task != null }
        val first = requireNotNull(vm.draft).clips.first()
        ui.onNodeWithText("Cancel processing").performScrollTo().performClick()
        await("Cancel processing?")
        ui.onAllNodesWithText("Cancel processing").onLast().performClick()
        ui.waitUntil(60_000) { vm.task == null && vm.page == Page.CAPTIONS }
        val partial = requireNotNull(vm.draft)
        assertEquals(first.cues, partial.clips.first().cues)
        assertTrue(partial.missing.isNotEmpty())
        ui.runOnIdle { vm.open(partial) }
        await("Edit video")
        ui.onNodeWithText("Captions").performScrollTo().performClick()
        ui.onNodeWithText("Generate missing captions (${partial.missing.size})").performScrollTo().performClick()
        ui.waitUntil(30_000) { vm.page == Page.GENERATE }
        assertEquals(partial.missing.map { it.id }, vm.captionTargets)
        ui.onAllNodesWithText("Generate captions").filterToOne(hasClickAction()).performScrollTo().performClick()
        ui.waitUntil(180_000) { vm.task == null && vm.generationResult != null }
        val completed = requireNotNull(vm.draft)
        assertTrue(vm.generationResult, completed.missing.isEmpty())
        assertEquals(first.cues, completed.clips.first().cues)
        ui.runOnIdle { vm.deleteDraft(completed.id) }
        ui.waitUntil(30_000) { vm.library.drafts.none { it.id == completed.id } }
    }

    @Test fun recognizesAndExportsThreeClipsWithResolvedSplitBoundary() {
        val fixture = File(ui.activity.cacheDir, "movia-speech-video.mp4")
        assumeTrue("Place the 30-second H.264/AAC speech fixture in the app cache.", fixture.isFile)
        lateinit var vm: DeskViewModel
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[DeskViewModel::class.java] }
        val resolver = ui.activity.contentResolver
        var outputUri: Uri? = null
        try {
            await("Auto Captions")
            ui.onNodeWithText("Auto Captions").performScrollTo().performClick()
            await("Browse files")
            ui.runOnIdle { vm.import(List(3) { Uri.fromFile(fixture) }) }
            await("Prepare clips")
            ui.onNodeWithText("Continue", substring = false).performScrollTo().performClick()
            await("English")
            if (vm.needsPreparation) {
                ui.onNodeWithText("Prepare on device").performScrollTo().performClick()
                ui.waitUntil(120_000) { vm.task == null && (vm.preparedConfirmation || vm.generationResult != null) }
                assertTrue(vm.generationResult, vm.preparedConfirmation)
            }
            ui.onAllNodesWithText("Generate captions").filterToOne(hasClickAction()).performScrollTo().performClick()
            ui.waitUntil(180_000) { vm.task == null && vm.generationResult != null }
            val transcribed = requireNotNull(vm.draft)
            assertTrue(vm.generationResult, transcribed.clips.all { it.cues.isNotEmpty() })
            assertTrue(transcribed.clips.flatMap { it.cues }.all { it.review == Review.NOT_REVIEWED })
            assertTrue(transcribed.clips.flatMap { it.cues }.any { "morning" in it.text })

            // Keep this separate from ASR accuracy: a deterministic fixture for the split and correction.
            val first = transcribed.clips.first()
            val typo = Cue(start = 1000, end = 4500, text = "It was a quite morning.")
            val crossing = Cue(start = 18000, end = 24000, text = "The light felt soft as the city woke up.")
            ui.runOnIdle { vm.commit(transcribed.update(first.copy(cues = listOf(typo, crossing)))) }
            ui.waitUntil(30_000) { vm.draft?.clips?.firstOrNull()?.cues?.any { it.id == typo.id } == true && !vm.saving }
            ui.onNodeWithText("Review captions").performScrollTo().performClick()
            await("It was a quite morning.")
            ui.runOnIdle { vm.panel = Panel("ET-Q02", "edit", first.id, typo.id) }
            ui.onNodeWithText("Caption text").performTextReplacement("It was a quiet morning.")
            ui.onNodeWithText("Save caption").performScrollTo().performClick()
            ui.waitUntil(30_000) { vm.draft?.clips?.firstOrNull()?.cues?.any { it.id == typo.id && it.review == Review.REVIEWED } == true }
            ui.onNodeWithText("Continue").performClick()
            await("Edit video")
            ui.runOnIdle { vm.jump(first, 21000); vm.panel = Panel("split", clip = first.id) }
            await("Split clip")
            ui.onAllNodesWithText("Split").onLast().performClick()
            ui.waitUntil(30_000) { vm.draft?.clips?.size == 4 }
            val split = requireNotNull(vm.draft)
            assertEquals(90000L, split.duration)
            assertEquals(listOf(21000L, 9000L, 30000L, 30000L), split.clips.map { it.duration })
            assertEquals(2, split.clips.flatMap { it.visible }.count { it.review == Review.NEEDS_REVIEW })
            ui.onNodeWithText("Export", substring = false).performClick()
            await("Export settings")
            ui.onNodeWithText("Export video").assertIsNotEnabled()

            ui.runOnIdle {
                val resolved = split.copy(clips = split.clips.mapIndexed { index, clip ->
                    clip.copy(cues = clip.cues.map {
                        if (it.boundary != null) it.copy(review = Review.REVIEWED,
                            text = if (index == 0) "The light felt soft" else "as the city woke up.") else it
                    }, muted = index == 3)
                })
                vm.commit(resolved)
            }
            ui.waitUntil(30_000) { !vm.saving && vm.draft?.clips?.flatMap { it.visible }?.none { it.review == Review.NEEDS_REVIEW } == true }
            ui.onNodeWithText("Export video").performScrollTo().performClick()
            await("Export anyway")
            ui.onNodeWithText("Export anyway").performScrollTo().performClick()
            ui.waitUntil(240_000) { vm.page == Page.COMPLETE || vm.exportError != null }
            assertNull(vm.exportError)
            val record = requireNotNull(vm.output)
            outputUri = Uri.parse(record.uri)
            assertEquals(720, record.width)
            assertEquals(1280, record.height)
            assertTrue(record.captions)
            assertTrue(record.bytes > 0)
            assertTrue(record.duration in 89700..90300)
            val meta = MediaMetadataRetriever()
            try {
                meta.setDataSource(ui.activity, outputUri)
                val frame = requireNotNull(meta.getFrameAtTime(2_300_000, MediaMetadataRetriever.OPTION_CLOSEST))
                try {
                    var white = 0
                    for (y in frame.height / 2 until frame.height step 3) {
                        for (x in 0 until frame.width step 3) {
                            val color = frame.getPixel(x, y)
                            if (Color.red(color) > 210 && Color.green(color) > 210 && Color.blue(color) > 210) white++
                        }
                    }
                    assertTrue("Corrected subtitle should be rendered on the encoded picture.", white > 10)
                } finally { frame.recycle() }
            } finally { meta.release() }
        } finally {
            outputUri?.let { runCatching { resolver.delete(it, null, null) } }
        }
    }

    private fun await(text: String) {
        ui.waitUntil(40_000) {
            runCatching { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
        }
    }
}
