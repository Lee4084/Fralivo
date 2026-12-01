package com.example.myanzhuo

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.exifinterface.media.ExifInterface
import com.google.gson.Gson
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import kotlin.math.roundToInt

internal class MediaProblem(message: String) : IOException(message)
internal class NoSpace : IOException("Not enough storage. Free some space and try again.")
internal data class JobRecord(
    val kind: String, val draftId: String, val clips: List<String> = emptyList(), val replace: Boolean = false
)
internal data class Library(
    val drafts: List<Draft> = emptyList(), val outputs: List<Output> = emptyList(),
    val running: JobRecord? = null, val pending: Output? = null, val interrupted: JobRecord? = null
)

internal class LocalMedia(private val context: Context) {
    private val resolver = context.contentResolver
    val root = File(context.noBackupFilesDir, "desk").apply { mkdirs() }
    val sources = File(root, "sources").apply { mkdirs() }
    val work = File(root, "work").apply { mkdirs() }
    private val index = AtomicFile(File(root, "library.json"))
    private val gson = Gson()

    fun read(): Library = if (!index.baseFile.exists() && !File(root, "library.json.bak").exists()) Library()
        else index.openRead().bufferedReader().use { gson.fromJson(it, Library::class.java) }

    fun write(value: Library) {
        val stream = index.startWrite()
        try {
            stream.write(gson.toJson(value).toByteArray(UTF_8))
            stream.fd.sync()
            index.finishWrite(stream)
        } catch (error: Exception) {
            index.failWrite(stream)
            throw error
        }
    }

    fun clearUnused(drafts: List<Draft>) {
        val keep = drafts.flatMap { it.assets }.mapTo(hashSetOf()) { it.path }
        sources.listFiles().orEmpty().filter { it.absolutePath !in keep }.forEach { it.delete() }
    }

    fun storage() = listOf(sources.walkTopDown().filter { it.isFile }.sumOf { it.length() },
        work.walkTopDown().filter { it.isFile }.sumOf { it.length() }, root.usableSpace)

    fun clearWork() = work.listFiles().orEmpty().forEach { it.deleteRecursively() }

    fun requireSpace(bytes: Long = Limits.RESERVE_BYTES) {
        if (root.usableSpace < bytes) throw NoSpace()
    }

    suspend fun import(uri: Uri, photo: Boolean): Asset {
        val cap = if (photo) Limits.PHOTO_BYTES else Limits.VIDEO_BYTES
        val (label, size) = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) to if (it.isNull(1)) 0L else it.getLong(1) else null }
            ?: (null to 0L)
        if (size > cap) throw MediaProblem("This file is too large. Choose a smaller file.")
        requireSpace(size + Limits.RESERVE_BYTES)
        val file = File(sources, newId())
        var kept = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = resolver.openInputStream(uri) ?: throw MediaProblem("This media is unavailable. Choose another file.")
            input.use { source ->
                file.outputStream().use { target ->
                    val buffer = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > cap) throw MediaProblem("This file is too large. Choose a smaller file.")
                        requireSpace()
                        digest.update(buffer, 0, count)
                        target.write(buffer, 0, count)
                    }
                }
            }
            val name = label?.substringBeforeLast('.')?.take(60)?.trim()?.ifBlank { null } ?: if (photo) "Photo" else "Video"
            val asset = if (photo) probePhoto(file, name) else probeVideo(file, name)
            kept = true
            return asset.copy(digest = digest.digest().joinToString("") { "%02x".format(it) })
        } catch (error: IOException) {
            if (error.message.orEmpty().contains("ENOSPC")) throw NoSpace()
            throw error
        } finally {
            if (!kept) file.delete()
        }
    }

    fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    fun outputAvailable(output: Output): Boolean = runCatching {
        resolver.openAssetFileDescriptor(Uri.parse(output.uri), "r")?.use { it.length < 0 || it.length == output.bytes } == true
    }.getOrDefault(false)

    fun outputMismatch(output: Output): Boolean = runCatching {
        resolver.openAssetFileDescriptor(Uri.parse(output.uri), "r")?.use { it.length >= 0 && it.length != output.bytes } == true
    }.getOrDefault(false)

    fun isPublished(output: Output): Boolean {
        if (!outputAvailable(output)) return false
        if (Build.VERSION.SDK_INT < 29 || Uri.parse(output.uri).authority != "media") return true
        return runCatching {
            resolver.query(Uri.parse(output.uri), arrayOf(MediaStore.MediaColumns.IS_PENDING), null, null, null)
                ?.use { it.moveToFirst() && it.getInt(0) == 0 } == true
        }.getOrDefault(false)
    }

    fun createOutput(name: String, mime: String): Uri {
        check(Build.VERSION.SDK_INT >= 29)
        val images = mime.startsWith("image/")
        val collection = if (images) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        return resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (images) "Pictures/Tools" else "Movies/Tools")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw MediaProblem("Couldn't create the output file.")
    }

    fun publish(file: File, uri: Uri, mediaStore: Boolean, checkActive: () -> Unit) {
        val stream = resolver.openOutputStream(uri, "w") ?: throw MediaProblem("Couldn't open the output file.")
        stream.use { sink ->
            file.inputStream().use { source ->
                val bytes = ByteArray(128 * 1024)
                while (true) {
                    checkActive()
                    val count = source.read(bytes)
                    if (count < 0) break
                    sink.write(bytes, 0, count)
                }
            }
        }
        checkActive()
        if (mediaStore && Build.VERSION.SDK_INT >= 29) {
            if (resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) != 1)
                throw MediaProblem("Couldn't publish the output file.")
        }
    }

    fun removeOutput(uri: Uri) { runCatching { resolver.delete(uri, null, null) } }
}

internal fun probeVideo(file: File, name: String): Asset {
    val extractor = MediaExtractor()
    val meta = MediaMetadataRetriever()
    try {
        // Probe the ISO BMFF signature as well as Android's actual elementary stream formats.
        val header = ByteArray(12)
        file.inputStream().use { if (it.read(header) != header.size) throw MediaProblem("This video is unreadable.") }
        if (!header.copyOfRange(4, 8).contentEquals("ftyp".toByteArray())) throw MediaProblem("Choose an MP4 video.")
        if (String(header, 8, 4, UTF_8) in setOf("qt  ", "3gp4", "3gp5", "3g2a")) throw MediaProblem("Choose an MP4 video.")
        extractor.setDataSource(file.absolutePath)
        val tracks = (0 until extractor.trackCount).map(extractor::getTrackFormat)
        val video = tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        val audio = tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        if (video?.getString(MediaFormat.KEY_MIME) != "video/avc" ||
            audio != null && audio.getString(MediaFormat.KEY_MIME) != "audio/mp4a-latm")
            throw MediaProblem("Choose an SDR MP4 with H.264 video and AAC audio or no audio track.")
        if (video.containsKey(MediaFormat.KEY_COLOR_TRANSFER) &&
            video.getInteger(MediaFormat.KEY_COLOR_TRANSFER) in setOf(MediaFormat.COLOR_TRANSFER_HLG, MediaFormat.COLOR_TRANSFER_ST2084))
            throw MediaProblem("HDR video is unsupported. Choose an SDR MP4.")
        meta.setDataSource(file.absolutePath)
        val duration = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        val w = video.getInteger(MediaFormat.KEY_WIDTH)
        val h = video.getInteger(MediaFormat.KEY_HEIGHT)
        val rotated = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() in listOf(90, 270)
        if (duration < Limits.CLIP_MIN || w <= 0 || h <= 0) throw MediaProblem("This video is too short or unreadable.")
        return Asset(file.absolutePath, name, duration, if (rotated) h else w, if (rotated) w else h, audio != null, bytes = file.length())
    } catch (error: RuntimeException) {
        throw MediaProblem("Couldn't read this video. Choose another file.")
    } finally {
        extractor.release()
        meta.release()
    }
}

internal fun probePhoto(file: File, name: String): Asset {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, options)
    if (options.outMimeType !in listOf("image/jpeg", "image/png") || options.outWidth <= 0 || options.outHeight <= 0)
        throw MediaProblem("Choose a single JPEG or PNG image.")
    if (options.outWidth.toLong() * options.outHeight > Limits.PHOTO_PIXELS)
        throw MediaProblem("This image is too large. Choose a smaller image.")
    if (options.outMimeType == "image/png" && animatedPng(file)) throw MediaProblem("Choose a still image.")
    val orientation = orientation(file.absolutePath)
    val swapped = orientation in 5..8
    val alpha = if (options.outMimeType == "image/png") {
        val sample = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })
            ?: throw MediaProblem("Couldn't decode this photo.")
        sample.hasAlpha().also { sample.recycle() }
    } else false
    return Asset(file.absolutePath, name, width = if (swapped) options.outHeight else options.outWidth,
        height = if (swapped) options.outWidth else options.outHeight, audio = false, alpha = alpha, bytes = file.length())
}

private fun animatedPng(file: File): Boolean = java.io.DataInputStream(file.inputStream().buffered()).use { data ->
    data.readLong()
    while (data.available() >= 12) {
        val length = data.readInt()
        val type = data.readInt()
        if (type == 0x6163544c) return@use true // acTL
        if (type == 0x49444154 || length < 0 || length > data.available() - 4) break // IDAT
        data.skipBytes(length + 4)
    }
    false
}

private fun orientation(path: String) =
    ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

private fun lookMatrix(look: Look): ColorMatrix {
    val k = look.intensity / 100f
    val saturation = (1 + look.saturation / 100f) * when (look.preset) {
        Preset.MONO -> 1 - k
        Preset.SOFT -> 1 - .25f * k
        else -> 1f
    }
    val gain = (1 + look.contrast / 100f) * (if (look.preset == Preset.SOFT) 1 - .18f * k else 1f)
    val bias = 128 * (1 - gain) + look.brightness * 1.28f
    val (r, b) = when (look.preset) {
        Preset.WARM -> 18 * k to -14 * k
        Preset.COOL -> -12 * k to 18 * k
        else -> 0f to 0f
    }
    return ColorMatrix().apply {
        setSaturation(saturation)
        postConcat(ColorMatrix(floatArrayOf(gain,0f,0f,0f,bias+r, 0f,gain,0f,0f,bias,
            0f,0f,gain,0f,bias+b, 0f,0f,0f,1f,0f)))
    }
}

internal fun lookColorValues(look: Look): FloatArray = lookMatrix(look).array

internal fun videoColorMatrix(look: Look): FloatArray {
    val a = lookMatrix(look).array
    return FloatArray(16) { idx ->
        val row = idx % 4
        val col = idx / 4
        if (row == 3) if (col == 3) 1f else 0f else if (col == 3) a[row * 5 + 4] / 255f else a[row * 5 + col]
    }
}

internal fun renderPhoto(photo: Photo, edge: Int, white: Boolean = false): Bitmap {
    val (width, height) = photo.crop.pixels(photo.width, photo.height)
    if (width <= 0 || height <= 0) throw MediaProblem("Choose a larger crop area.")
    val (outW, outH) = photoSize(width, height, edge)
    var sample = 1
    while (width / (sample * 2) >= outW && height / (sample * 2) >= outH) sample *= 2
    val source = BitmapFactory.decodeFile(photo.asset.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw MediaProblem("Couldn't load this photo. The source may be missing.")
    var oriented: Bitmap? = null
    try {
        val matrix = Matrix().apply {
            when (orientation(photo.asset.path)) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
            postRotate(photo.rotation.toFloat())
        }
        oriented = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        val (l, t, r, b) = photo.crop.bounds(oriented.width, oriented.height)
        val rect = Rect(l, t, maxOf(l + 1, r).coerceAtMost(oriented.width), maxOf(t + 1, b).coerceAtMost(oriented.height))
        return Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            if (white) canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(oriented, rect, Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(lookMatrix(photo.look))
            })
        }
    } finally {
        if (oriented !== source) oriented?.recycle()
        source.recycle()
    }
}
