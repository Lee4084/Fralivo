package com.example.myanzhuo

import org.junit.Assert.*
import org.junit.Test

class VideoWorkflowTest {
    @Test fun splitCaptionUsesCursorWithoutMarkingTimingReviewed() {
        val line = Cue(start = 1000, end = 3000, text = "The light felt soft as the city woke up.", review = Review.REVIEWED)
        val (first, second) = requireNotNull(line.splitText(line.text.indexOf(" as")))
        assertEquals("The light felt soft", first.text)
        assertEquals("as the city woke up.", second.text)
        assertEquals(first.end, second.start)
        assertEquals(Review.NEEDS_REVIEW, first.review)
        assertEquals(Review.NEEDS_REVIEW, second.review)
        assertNotEquals(first.id, second.id)
        assertNull(line.splitText(0))
    }

    @Test fun trimRetainsOriginalForUndoAndFlagsClippedCaption() {
        val asset = Asset("one", "Morning walk", duration = 30000)
        val line = Cue(start = 1000, end = 4500, text = "It was a quiet morning.", review = Review.REVIEWED)
        val trimmed = Clip(asset = asset, start = 2000, cues = listOf(line))
        assertEquals(1000L, trimmed.cues.single().start)
        assertEquals(2000L, trimmed.visible.single().start)
        assertEquals(Review.NEEDS_REVIEW, trimmed.visible.single().review)
        assertEquals(line, trimmed.copy(start = 0).visible.single())
    }

    @Test fun newCaptionDoesNotOverlapNextCueOrCrossClipEnd() {
        val clip = Clip(asset = Asset("one", "Video", duration = 4000),
            cues = listOf(Cue(start = 2200, end = 3400, text = "Words")))
        assertEquals(1000L..2200L, clip.openCaptionRange(1000))
        assertNull(clip.openCaptionRange(2160))
        assertNull(clip.openCaptionRange(2400))
        assertEquals(3500L..4000L, clip.openCaptionRange(3500))
    }

    @Test fun exportNamingKeepsTheCorrectExtensionAndRejectsPaths() {
        assertEquals("Morning walk.mp4", videoFileName(" Morning walk.MP4 "))
        assertNull(videoFileName("../Morning walk"))
    }
}
