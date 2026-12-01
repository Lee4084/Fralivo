@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.myanzhuo

import android.content.Context
import android.graphics.*
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.abs
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun canEncode(ratio: CanvasRatio, res: Int): Boolean {
    val (w, h) = ratio.size(res)
    return runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && runCatching {
                val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities ?: return@runCatching false
                caps.areSizeAndRateSupported(w, h, Limits.FPS.toDouble()) ||
                    caps.areSizeAndRateSupported(h, w, Limits.FPS.toDouble())
            }.getOrDefault(false)
        }
    }.getOrDefault(false)
}

internal fun videoComposition(
    draft: Draft, size: Pair<Int, Int>, includeCues: Boolean, sound: Boolean
): Composition {
    val (w, h) = size
    val items = draft.clips.map { clip ->
        val media = MediaItem.Builder().setUri(Uri.fromFile(File(clip.asset.path)))
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.start).setEndPositionMs(clip.end).build()).build()
        val matrix = videoColorMatrix(clip.look)
        val effects = listOf(
            RgbMatrix { _, _ -> matrix },
            Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
        )
        EditedMediaItem.Builder(media).setDurationUs(clip.asset.duration * 1000)
            .setRemoveAudio(!sound || clip.muted).setEffects(Effects(emptyList(), effects)).build()
    }
    val sequence = if (sound && draft.hasOutputAudio)
        EditedMediaItemSequence.withAudioAndVideoFrom(items) else EditedMediaItemSequence.withVideoFrom(items)
    val builder = Composition.Builder(sequence)
    if (includeCues && draft.clips.any { it.visible.isNotEmpty() }) {
        var offset = 0L
        val cues = draft.clips.flatMap { clip ->
            val entries = clip.visible.map { it.copy(start = offset + it.start - clip.start, end = offset + it.end - clip.start) }
            offset += clip.duration
            entries
        }
        builder.setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(CueOverlay(cues, draft.style, w, h))))))
    }
    return builder.build()
}

private fun captionLayout(text: String, style: CaptionStyle, w: Int, h: Int): StaticLayout {
    val factor = when (style.size) { "Small" -> .044f; "Large" -> .076f; else -> .058f }
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = minOf(w, h) * factor
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        if (style.treatment != "Box") setShadowLayer(textSize * .10f, 0f, textSize * .04f, Color.BLACK)
    }
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, (w * .86f).toInt())
        .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(true).build()
}

internal fun captionFits(text: String, style: CaptionStyle, size: Pair<Int, Int>): Boolean {
    val (w, h) = size
    val layout = captionLayout(text, style, w, h)
    return layout.height <= h * .29f && (0 until layout.lineCount).all { layout.getLineWidth(it) <= layout.width }
}

private class CueOverlay(
    private val cues: List<Cue>, private val style: CaptionStyle, private val w: Int, private val h: Int
) : BitmapOverlay() {
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var current: String? = null
    private var bitmap = blank

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val t = presentationTimeUs / 1000
        val cue = cues.firstOrNull { t >= it.start && t < it.end }
        if (current == cue?.id) return bitmap
        current = cue?.id
        bitmap = if (cue == null) blank else draw(cue.text)
        return bitmap
    }

    private fun draw(text: String): Bitmap {
        val layout = captionLayout(text, style, w, h)
        val padding = w * .02f
        val x = (w - layout.width) / 2f
        val center = when (style.position) { "Top" -> h * .22f; "Center" -> h * .5f; else -> h * .78f }
        val y = (center - layout.height / 2f).coerceAtLeast(h * .05f)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            if (style.treatment == "Box") {
                canvas.drawRoundRect(x - padding, y - padding, w - x + padding, y + layout.height + padding,
                    padding, padding, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCF171816.toInt() })
            }
            canvas.translate(x, y)
            if (style.treatment == "Outline") {
                layout.paint.style = Paint.Style.STROKE
                layout.paint.strokeWidth = layout.paint.textSize * .105f
                layout.paint.color = Color.BLACK
                layout.draw(canvas)
                layout.paint.style = Paint.Style.FILL
                layout.paint.color = Color.WHITE
            }
            layout.draw(canvas)
        }
    }
}

internal suspend fun encodeVideo(
    context: Context, draft: Draft, options: ExportOptions, file: File, progress: (Int?) -> Unit
) = coroutineScope {
    try {
        encodeAttempt(context, draft, options, file, false, progress)
    } catch (failure: ExportException) {
        if (failure.errorCode !in setOf(ExportException.ERROR_CODE_DECODER_INIT_FAILED,
                ExportException.ERROR_CODE_DECODING_FAILED, ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)) throw failure
        ensureActive()
        if (file.exists() && !file.delete()) throw failure
        progress(null)
        encodeAttempt(context, draft, options, file, true, progress)
    }
}

private suspend fun encodeAttempt(
    context: Context, draft: Draft, options: ExportOptions, file: File, preferSoftware: Boolean,
    progress: (Int?) -> Unit
) = coroutineScope {
    val (w, h) = draft.ratio.size(options.resolution)
    val composition = videoComposition(draft, w to h, options.captions, options.audio && !draft.mute)
    val complete = CompletableDeferred<Unit>()
    val decoder = DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true).apply {
        if (preferSoftware) setMediaCodecSelector(MediaCodecSelector.PREFER_SOFTWARE)
    }.build()
    val transformer = Transformer.Builder(context)
        .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoder, Clock.DEFAULT, null))
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .setEncoderFactory(DefaultEncoderFactory.Builder(context).setEnableFallback(false).build())
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                complete.complete(Unit)
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                complete.completeExceptionally(exportException)
            }
        }).build()
    transformer.start(composition, file.absolutePath)
    val status = launch {
        val holder = ProgressHolder()
        while (isActive) {
            progress(if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else null)
            delay(300)
        }
    }
    try {
        complete.await()
    } finally {
        status.cancel()
        if (!complete.isCompleted) transformer.cancel()
    }
}

internal fun verifyVideo(file: File, draft: Draft, options: ExportOptions): Asset {
    val asset = probeVideo(file, draft.name)
    val (w, h) = draft.ratio.size(options.resolution)
    if (asset.width != w || asset.height != h || abs(asset.duration - draft.duration) > 350 ||
        asset.audio != (options.audio && draft.hasOutputAudio))
        throw MediaProblem("The output didn't match the requested size, duration or audio settings.")
    return asset
}

internal fun captionProblems(draft: Draft, resolution: Int): Map<String, String> =
    draft.clips.flatMap { clip ->
        clip.visible.mapNotNull { cue ->
            val problem = clip.cueError(cue)
                ?: if (!captionFits(cue.text, draft.style, draft.ratio.size(resolution)))
                    "This caption doesn't fit. Shorten it, split it, or choose a smaller style."
                else if (cue.review == Review.NEEDS_REVIEW) "Needs review after a cut or split."
                else null
            problem?.let { cue.id to it }
        }
    }.toMap()
