package com.example.myanzhuo

import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

internal object Limits {
    const val CLIPS = 5
    const val DURATION = 180_000L
    const val CLIP_MIN = 500L
    const val CUE_MIN = 100L
    const val VIDEO_BYTES = 500L * 1024 * 1024
    const val PHOTO_BYTES = 25L * 1024 * 1024
    const val PHOTO_PIXELS = 20_000_000L
    const val RESERVE_BYTES = 16L * 1024 * 1024
    const val FPS = 30
    val resolutions = listOf(720, 1080)
}

internal object ReleaseInfo {
    const val privacyUrl = ""
    const val termsUrl = ""
    const val privacyAsset = ""
    const val termsAsset = ""
    const val supportChannel = ""
    const val legalEntity = ""
}

internal fun newId() = UUID.randomUUID().toString()
internal enum class Review(val label: String) {
    NOT_REVIEWED("Not reviewed"), REVIEWED("Reviewed"), NEEDS_REVIEW("Needs review")
}
internal enum class Preset(val label: String) {
    ORIGINAL("Original"), WARM("Warm"), COOL("Cool"), MONO("Mono"), SOFT("Soft")
}
internal enum class CanvasRatio(val label: String, val x: Int, val y: Int) {
    PORTRAIT("9:16", 9, 16), LANDSCAPE("16:9", 16, 9), SQUARE("1:1", 1, 1);
    fun size(resolution: Int) = when (this) {
        PORTRAIT -> resolution to (resolution * 16 / 9)
        LANDSCAPE -> (resolution * 16 / 9) to resolution
        SQUARE -> resolution to resolution
    }

    companion object {
        fun match(w: Int, h: Int) = entries.minBy { kotlin.math.abs(kotlin.math.ln((w.toDouble() / h) / (it.x.toDouble() / it.y))) }
    }
}

internal data class Look(
    val preset: Preset = Preset.ORIGINAL, val intensity: Int = 100,
    val brightness: Int = 0, val contrast: Int = 0, val saturation: Int = 0
)
internal data class CaptionStyle(val treatment: String = "Basic", val size: String = "Medium", val position: String = "Bottom")
internal data class Asset(
    val path: String, val name: String, val duration: Long = 0, val width: Int = 0,
    val height: Int = 0, val audio: Boolean = true, val alpha: Boolean = false, val bytes: Long = 0,
    val digest: String? = null
)
internal data class Cue(
    val id: String = newId(), val start: Long, val end: Long, val text: String,
    val review: Review = Review.NOT_REVIEWED, val boundary: String? = null
)
internal data class Clip(
    val id: String = newId(), val asset: Asset, val start: Long = 0, val end: Long = asset.duration,
    val look: Look = Look(), val cues: List<Cue> = emptyList(), val muted: Boolean = false
) {
    val duration get() = end - start
    val visible get() = cues.mapNotNull { cue ->
        val from = maxOf(cue.start, start)
        val to = minOf(cue.end, end)
        if (to <= from) null else if (from != cue.start || to != cue.end)
            cue.copy(start = from, end = to, review = Review.NEEDS_REVIEW)
        else cue
    }.sortedBy { it.start }

    fun cueError(cue: Cue): String? = when {
        cue.text.isBlank() -> "Enter caption text."
        cue.text.codePointCount(0, cue.text.length) > 240 -> "Use 240 characters or fewer."
        cue.start < start || cue.end > end || cue.end - cue.start < Limits.CUE_MIN ->
            "Keep the caption inside this clip and at least 0.100 seconds long."
        visible.any { it.id != cue.id && it.start < cue.end && cue.start < it.end } ->
            "This caption overlaps another caption."
        else -> null
    }
}


internal fun Cue.splitText(at: Int): Pair<Cue, Cue>? {
    if (at !in 1 until text.length || (text[at].isLowSurrogate() && text[at - 1].isHighSurrogate())) return null
    val first = text.substring(0, at).trim()
    val second = text.substring(at).trim()
    if (first.isEmpty() || second.isEmpty() || end - start < 2 * Limits.CUE_MIN) return null
    val cut = (start + (end - start) * at / text.length).coerceIn(start + Limits.CUE_MIN, end - Limits.CUE_MIN)
    return copy(end = cut, text = first, review = Review.NEEDS_REVIEW) to
        copy(id = newId(), start = cut, text = second, review = Review.NEEDS_REVIEW)
}

internal fun Clip.openCaptionRange(at: Long): LongRange? {
    if (at !in start until end || visible.any { at in it.start until it.end }) return null
    val next = minOf(end, visible.firstOrNull { at < it.start }?.start ?: end, at + 2000)
    return if (next - at >= Limits.CUE_MIN) at..next else null
}

internal data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    fun bounds(w: Int, h: Int) = listOf((left * w).roundToInt(), (top * h).roundToInt(), (right * w).roundToInt(), (bottom * h).roundToInt())
    fun pixels(w: Int, h: Int): Pair<Int, Int> {
        val (l, t, r, b) = bounds(w, h)
        return (r - l) to (b - t)
    }

    fun rotate() = Crop(1 - bottom, left, 1 - top, right)

    companion object {
        fun forRatio(w: Int, h: Int, ratio: Float): Crop {
            val width = minOf(1f, h * ratio / w)
            val height = minOf(1f, w / (ratio * h))
            return Crop((1 - width) / 2, (1 - height) / 2, (1 + width) / 2, (1 + height) / 2)
        }
    }
}

internal data class Photo(val asset: Asset, val rotation: Int = 0, val crop: Crop = Crop(), val look: Look = Look()) {
    val width get() = if (rotation % 180 == 0) asset.width else asset.height
    val height get() = if (rotation % 180 == 0) asset.height else asset.width
}
internal data class Draft(
    val id: String = newId(), val name: String = "Video", val clips: List<Clip> = emptyList(),
    val photo: Photo? = null, val ratio: CanvasRatio = CanvasRatio.PORTRAIT, val mute: Boolean = false,
    val style: CaptionStyle = CaptionStyle(), val revision: Long = 0, val updated: Long = System.currentTimeMillis()
) {
    val duration get() = clips.sumOf { it.duration }
    val isPhoto get() = photo != null
    val assets get() = photo?.let { listOf(it.asset) } ?: clips.map { it.asset }.distinctBy { it.path }
    val missing get() = clips.filter { it.asset.audio && it.visible.isEmpty() }
    val hasCaptions get() = clips.any { it.visible.isNotEmpty() }
    val hasOutputAudio get() = !mute && clips.any { it.asset.audio && !it.muted }

    fun clipAt(projectMs: Long) = clips.firstOrNull { projectMs < offset(it.id) + it.duration } ?: clips.lastOrNull()

    fun update(clip: Clip) = copy(clips = clips.map { if (it.id == clip.id) clip else it })
    fun offset(id: String) = clips.takeWhile { it.id != id }.sumOf { it.duration }
    fun projectTime(id: String, source: Long) = offset(id) + source - clips.first { it.id == id }.start
    fun sourceTime(id: String, project: Long) = project - offset(id) + clips.first { it.id == id }.start
    fun move(id: String, delta: Int): Draft {
        val idx = clips.indexOfFirst { it.id == id }
        if (idx < 0 || idx + delta !in clips.indices) return this
        return copy(clips = clips.toMutableList().apply { add(idx + delta, removeAt(idx)) })
    }

    fun split(id: String, at: Long): Draft {
        val index = clips.indexOfFirst { it.id == id }
        val clip = clips.getOrNull(index) ?: return this
        if (clips.size >= Limits.CLIPS || at !in (clip.start + Limits.CLIP_MIN)..(clip.end - Limits.CLIP_MIN)) return this
        val groups = clip.cues.filter { it.start < at && it.end > at }.associate { it.id to (it.boundary ?: newId()) }
        val left = clip.copy(end = at, cues = clip.cues.filter { it.start < at }.map {
            if (it.id in groups) it.copy(end = at, review = Review.NEEDS_REVIEW, boundary = groups[it.id]) else it
        })
        val right = clip.copy(id = newId(), start = at, cues = clip.cues.filter { it.end > at }.map {
            if (it.id in groups) it.copy(id = newId(), start = at, review = Review.NEEDS_REVIEW, boundary = groups[it.id]) else it
        })
        return copy(clips = clips.take(index) + left + right + clips.drop(index + 1))
    }
}

internal fun photoSize(width: Int, height: Int, edge: Int): Pair<Int, Int> {
    val longest = maxOf(width, height)
    if (edge == 0 || edge >= longest) return width to height
    val scale = edge.toDouble() / longest
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}

internal fun time(ms: Long, precise: Boolean = false): String {
    val main = String.format(Locale.US, "%02d:%02d", ms / 60000, ms / 1000 % 60)
    return if (precise) main + String.format(Locale.US, ".%03d", ms % 1000) else main
}

internal fun parseTime(text: String): Long? {
    val match = Regex("""(\d{1,4}):([0-5]\d)(?:\.(\d{1,3}))?""").matchEntire(text.trim()) ?: return null
    return match.groupValues[1].toLong() * 60000 + match.groupValues[2].toLong() * 1000 +
        match.groupValues[3].padEnd(3, '0').toLong()
}

internal data class Output(
    val id: String = newId(), val draftId: String, val uri: String, val name: String,
    val mime: String, val width: Int, val height: Int, val duration: Long, val bytes: Long,
    val captions: Boolean
) {
    val photo get() = mime.startsWith("image/")
}

internal data class ExportOptions(
    val resolution: Int = 720, val edge: Int = 1080, val png: Boolean = false,
    val captions: Boolean = true, val audio: Boolean = true, val fileBase: String? = null
)
