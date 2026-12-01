package com.example.myanzhuo

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteOrder
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.math.roundToLong

internal class CaptionEngine(private val context: Context, private val storage: LocalMedia) {
    private val modelName = "vosk-model-small-en-us-0.15"
    private val unpacked = File(storage.root, modelName)
    val prepared get() = File(unpacked, "am/final.mdl").isFile

    suspend fun prepare(): Model {
        if (!prepared) {
            storage.requireSpace(88L * 1024 * 1024)
            val temp = File(storage.work, "model").apply { deleteRecursively(); mkdirs() }
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                DigestInputStream(context.assets.open("$modelName.zip").buffered(), digest).use { checked ->
                    ZipInputStream(checked).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            currentCoroutineContext().ensureActive()
                            val target = File(temp, entry.name).canonicalFile
                            if (!target.path.startsWith(temp.canonicalPath + File.separator))
                                throw MediaProblem("The caption model archive is invalid.")
                            if (entry.isDirectory) target.mkdirs() else {
                                target.parentFile?.mkdirs()
                                target.outputStream().use { out ->
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val n = zip.read(buffer)
                                        if (n < 0) break
                                        out.write(buffer, 0, n)
                                    }
                                }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                        while (checked.read(buffer) >= 0) currentCoroutineContext().ensureActive()
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (hash != "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498")
                    throw MediaProblem("The caption model could not be verified.")
                unpacked.deleteRecursively()
                if (!File(temp, modelName).renameTo(unpacked)) throw MediaProblem("Couldn't prepare the caption model.")
            } finally {
                temp.deleteRecursively()
            }
        }
        return Model(unpacked.absolutePath)
    }

    suspend fun recognize(model: Model, clip: Clip): List<Cue> {
        val rate = 16000
        val words = mutableListOf<Word>()
        Recognizer(model, rate.toFloat()).use { recognizer ->
            recognizer.setWords(true)
            val pcm = ShortArray(1600)
            var length = 0
            var phase = 0
            var samples = 0
            var sum = 0
            fun feed(sample: Int) {
                pcm[length++] = sample.toShort()
                if (length == pcm.size) {
                    if (recognizer.acceptWaveForm(pcm, length)) words += words(recognizer.result)
                    length = 0
                }
            }
            decode(clip) { sample, inputRate ->
                samples++
                sum += sample
                phase += rate
                if (phase >= inputRate) {
                    val value = sum / samples
                    while (phase >= inputRate) {
                        phase -= inputRate
                        feed(value)
                    }
                    sum = 0
                    samples = 0
                }
            }
            if (length > 0 && recognizer.acceptWaveForm(pcm, length)) words += words(recognizer.result)
            words += words(recognizer.finalResult)
        }
        val result = mutableListOf<Cue>()
        val line = mutableListOf<Word>()
        fun finishLine() {
            if (line.isEmpty()) return
            val start = (clip.start + line.first().start).coerceIn(clip.start, clip.end)
                .coerceAtLeast(result.lastOrNull()?.end ?: clip.start)
            val end = (clip.start + line.last().end).coerceIn(clip.start, clip.end)
            if (end - start >= Limits.CUE_MIN) {
                result += Cue(start = start, end = end, text = line.joinToString(" ") { it.text })
            }
            line.clear()
        }
        for (word in words.sortedBy { it.start }) {
            if (line.isNotEmpty() && (word.start - line.last().end >= 650 || word.end - line.first().start > 5500 || line.size >= 12))
                finishLine()
            line += word
        }
        finishLine()
        return result
    }

    private data class Word(val text: String, val start: Long, val end: Long)

    private fun words(json: String): List<Word> {
        val array = JSONObject(json).optJSONArray("result") ?: return emptyList()
        return List(array.length()) {
            val obj = array.getJSONObject(it)
            Word(obj.getString("word"), (obj.getDouble("start") * 1000).roundToLong(), (obj.getDouble("end") * 1000).roundToLong())
        }.filter { it.text.isNotBlank() }
    }

    private suspend fun decode(clip: Clip, accept: (Int, Int) -> Unit) {
        val source = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            source.setDataSource(clip.asset.path)
            val track = (0 until source.trackCount).firstOrNull {
                source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw MediaProblem("No audio track")
            source.selectTrack(track)
            val format = source.getTrackFormat(track)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val start = clip.start * 1000
            val end = clip.end * 1000
            source.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var inputEnd = false
            var outputEnd = false
            var lastOutput = System.nanoTime()
            var emitted = 0L
            val info = MediaCodec.BufferInfo()
            while (!outputEnd) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() - lastOutput > 15_000_000_000L) throw MediaProblem("Couldn't decode the audio track.")
                if (!inputEnd) {
                    val slot = decoder.dequeueInputBuffer(10_000)
                    if (slot >= 0) {
                        val buffer = decoder.getInputBuffer(slot)!!
                        val pts = source.sampleTime
                        val n = if (pts < 0 || pts >= end) -1 else source.readSampleData(buffer, 0)
                        inputEnd = n < 0
                        decoder.queueInputBuffer(slot, 0, n.coerceAtLeast(0), pts.coerceAtLeast(0),
                            if (inputEnd) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!inputEnd) source.advance()
                    }
                }
                val output = decoder.dequeueOutputBuffer(info, 10_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val decoded = decoder.outputFormat
                    sampleRate = decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    encoding = if (decoded.containsKey(MediaFormat.KEY_PCM_ENCODING)) decoded.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        else AudioFormat.ENCODING_PCM_16BIT
                } else if (output >= 0) {
                    lastOutput = System.nanoTime()
                    try {
                        val bytes = decoder.getOutputBuffer(output)?.order(ByteOrder.nativeOrder())
                        if (bytes != null && info.size > 0) {
                            val sampleBytes = when (encoding) {
                                AudioFormat.ENCODING_PCM_16BIT -> 2
                                AudioFormat.ENCODING_PCM_FLOAT -> 4
                                else -> throw MediaProblem("The decoded audio format is unsupported.")
                            }
                            bytes.position(info.offset)
                            bytes.limit(info.offset + info.size)
                            for (frame in 0 until info.size / (channels * sampleBytes)) {
                                var mixed = 0
                                repeat(channels) {
                                    mixed += if (sampleBytes == 2) bytes.short.toInt()
                                    else (bytes.float.coerceIn(-1f, 1f) * 32767).toInt()
                                }
                                val pts = info.presentationTimeUs + frame * 1_000_000L / sampleRate
                                if (pts !in start until end) continue
                                val expected = ((pts - start) * sampleRate + 500_000) / 1_000_000
                                while (emitted < expected) {
                                    if (emitted % 4096 == 0L) currentCoroutineContext().ensureActive()
                                    accept(0, sampleRate)
                                    emitted++
                                }
                                if (expected >= emitted) {
                                    accept(mixed / channels, sampleRate)
                                    emitted++
                                }
                            }
                        }
                    } finally {
                        decoder.releaseOutputBuffer(output, false)
                    }
                    outputEnd = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                }
            }
        } finally {
            try { codec?.release() } finally { source.release() }
        }
    }
}
