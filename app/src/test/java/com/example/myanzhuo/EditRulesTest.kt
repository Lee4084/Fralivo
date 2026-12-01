package com.example.myanzhuo

import org.junit.Assert.*
import org.junit.Test

class EditRulesTest {
    private val first = Clip(asset = Asset(path = "one", name = "Morning walk", duration = 30000), end = 30000)
    private val second = first.copy(id = "two", start = 10000, end = 40000, asset = first.asset.copy(duration = 40000))
    private val third = first.copy(id = "three", start = 5000, end = 35000, asset = first.asset.copy(duration = 35000))
    private val cue = Cue(start = 18000, end = 24000, text = "The light felt soft as the city woke up.")

    @Test fun splitPreservesProjectTimeAndFlagsBothCandidates() {
        val p = Draft(clips = listOf(first.copy(cues = listOf(cue)), second, third))
        val split = p.split(first.id, 21000)
        assertEquals(listOf(21000L, 9000L, 30000L, 30000L), split.clips.map { it.duration })
        assertEquals(90000L, split.duration)
        val left = split.clips[0].cues.single()
        val right = split.clips[1].cues.single()
        assertEquals(Review.NEEDS_REVIEW, left.review)
        assertEquals(Review.NEEDS_REVIEW, right.review)
        assertNotEquals(left.id, right.id)
        assertNotNull(left.boundary)
        assertEquals(left.boundary, right.boundary)
        assertEquals(21000L, right.start)
    }

    @Test fun reorderRetainsSourceTimesAndUpdatesProjectOffset() {
        val p = Draft(clips = listOf(first, second.copy(cues = listOf(cue)), third))
        val moved = p.move(second.id, -1)
        assertEquals(cue, moved.clips.first().cues.single())
        assertEquals(8000L, moved.projectTime(second.id, cue.start))
        assertEquals(cue.start, moved.sourceTime(second.id, 8000L))
    }

    @Test fun onlyAudioClipsWithoutCaptionsArePending() {
        val p = Draft(clips = listOf(first.copy(cues = listOf(cue)), second, third.copy(asset = third.asset.copy(audio = false))))
        assertEquals(listOf(second.id), p.missing.map { it.id })
    }

    @Test fun correctedRecognitionIsReviewedAndOverlapsAreRejected() {
        val guess = Cue(start = 1000, end = 4500, text = "It was a quite morning.")
        assertEquals(Review.NOT_REVIEWED, guess.review)
        val corrected = guess.copy(text = "It was a quiet morning.", review = Review.REVIEWED)
        assertNull(first.cueError(corrected))
        assertNotNull(first.copy(cues = listOf(corrected)).cueError(Cue(start = 4000, end = 5000, text = "Hello.")))
    }

    @Test fun photoCropAndExportDoNotUpscale() {
        val crop = Crop.forRatio(4000, 3000, 4f / 5)
        assertEquals(2400 to 3000, crop.pixels(4000, 3000))
        assertEquals(864 to 1080, photoSize(2400, 3000, 1080))
        assertEquals(240 to 300, photoSize(240, 300, 1080))
    }
}
