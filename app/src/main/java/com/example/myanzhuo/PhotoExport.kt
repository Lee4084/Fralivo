package com.example.myanzhuo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun photoFileName(input: String, png: Boolean): String? =
    mediaFileName(input, if (png) "png" else "jpg", listOf("jpg", "jpeg", "png"))

internal fun videoFileName(input: String): String? = mediaFileName(input, "mp4", listOf("mp4"))

private fun mediaFileName(input: String, extension: String, allowed: List<String>): String? {
    val text = input.trim()
    val dot = text.lastIndexOf('.')
    val base = if (dot >= 0 && text.substring(dot + 1).lowercase() in allowed)
        text.substring(0, dot).trim() else text
    if (base.isEmpty() || base == "." || base == ".." || base.codePointCount(0, base.length) > 60 ||
        base.any { it == '/' || it == '\\' || it.isISOControl() }) return null
    return "$base.$extension"
}

@Composable
internal fun PhotoExportSettings(
    vm: DeskViewModel, draft: Draft, save: (Draft) -> Unit, onStorage: () -> Unit
) {
    val photo = requireNotNull(draft.photo)
    val options = vm.options
    val focus = LocalFocusManager.current
    val (w, h) = photo.crop.pixels(photo.width, photo.height)
    val (outW, outH) = photoSize(w, h, options.edge)
    val name = options.fileBase ?: draft.name
    val nameValid = photoFileName(name, options.png) != null
    val enoughSpace by produceState<Boolean?>(null) {
        value = withContext(Dispatchers.IO) { vm.storage.root.usableSpace >= Limits.RESERVE_BYTES }
    }
    Paper {
        PhotoPreview(photo, height = 170.dp, white = !options.png, description = "Export preview")
        OutlinedTextField(name, { vm.options = options.copy(fileBase = it) }, label = { Text("File name") },
            singleLine = true, modifier = Modifier.fillMaxWidth(), isError = !nameValid,
            supportingText = if (!nameValid) { { Text("Enter a file name of 1–60 characters without slashes.") } } else null)
        Section("Format")
        Choices(listOf("JPG", "PNG"), if (options.png) "PNG" else "JPG", onSelect = { vm.options = options.copy(png = it == "PNG") })
        if (photo.asset.alpha && !options.png) Status("Transparent areas will use a white background in JPG.")
        if (photo.asset.alpha && options.png) Muted("PNG keeps transparent areas.")
        Section("Size")
        val sizes = mapOf("Original" to 0, "Long edge 2048" to 2048, "Long edge 1080" to 1080)
        Choices(sizes.keys.toList(), sizes.entries.first { it.value == options.edge }.key,
            onSelect = { vm.options = options.copy(edge = sizes.getValue(it)) })
        Text("$outW × $outH", style = MaterialTheme.typography.titleMedium)
        Muted(if (options.edge > maxOf(w, h)) "The photo is smaller than this setting. Its current size will be kept."
            else "The photo won't be enlarged.")
        if (enoughSpace == false) {
            Status("Not enough storage. Free some space and try again.", error = true)
            Action("Open storage settings", onClick = onStorage)
        }
        Action("Save photo", primary = true, enabled = nameValid && enoughSpace != false) {
            focus.clearFocus()
            save(draft)
        }
        Muted("Files are saved to your device. Duplicate names receive a suffix.")
    }
}

@Composable
internal fun ExportProcess(vm: DeskViewModel, onStorage: () -> Unit, onSave: (Draft) -> Unit) {
    val task = vm.task
    Paper {
        vm.draft?.let { draft ->
            draft.photo?.let { PhotoPreview(it, height = 170.dp, description = "Photo being exported") }
            draft.clips.firstOrNull()?.let { VideoStill(rememberVideoFrame(it.asset, it.start), it.look, 170.dp) }
        }
        if (task != null) {
            if (task.progress == null) Meter(task.phase) else {
                Section(task.phase)
                LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                Text("${task.progress}%")
            }
            if (task.detail.isNotBlank()) Muted(task.detail)
            if (task.phase != "Cleaning up") {
                Muted("Keep the app open while saving.")
                Action("Cancel export") { vm.panel = Panel("ET-Q04") }
            }
        } else {
            val message = vm.exportError ?: "Export stopped. Your saved edits were kept."
            Status(message, error = true)
            if (message.contains("storage", ignoreCase = true)) Action("Open storage settings", onClick = onStorage)
            Action("Retry", primary = true) { vm.page = Page.EXPORT; vm.notice = null; vm.saveElsewhere = false }
            if (message.startsWith("Couldn't create the output") || message.startsWith("Couldn't publish") ||
                message.startsWith("Couldn't open the output")) vm.draft?.let { draft ->
                Action("Choose a save location") {
                    vm.saveElsewhere = true
                    vm.page = Page.EXPORT
                    onSave(draft)
                }
            }
            Action("Back to editor") { vm.page = vm.editor; vm.notice = null }
        }
    }
}

@Composable
internal fun Complete(vm: DeskViewModel, share: (Output) -> Unit, open: (Output) -> Unit, onProjects: () -> Unit) {
    val item = vm.output ?: return
    val context = LocalContext.current
    val status by produceState<Boolean?>(null, item) {
        value = withContext(Dispatchers.IO) { vm.storage.outputAvailable(item) }
    }
    val original = vm.library.drafts.firstOrNull { it.id == item.draftId }
    Paper {
        if (status == true) {
            if (item.photo) OutputPreview(item) else FileVideoPreview(Uri.parse(item.uri), item.duration, height = 215.dp)
        }
        when (status) {
            null -> Muted("Checking saved file…")
            true -> Status("Saved to your device", success = true)
            false -> {
                Status("File no longer available or has changed. Open the draft to export again, or remove this entry from the list.", error = true)
                Action("File details") { vm.panel = Panel("ET-Q13", if (vm.storage.outputMismatch(item)) "mismatch" else "file") }
            }
        }
        Section(item.name)
        val format = when (item.mime) { "image/png" -> "PNG"; "image/jpeg" -> "JPG"; else -> "MP4" }
        Text("$format · ${item.width} × ${item.height}" + if (item.photo) "" else " · " + time(item.duration))
        Muted(Formatter.formatFileSize(context, item.bytes))
        if (status == true) {
            Action("Share", primary = true) { share(item) }
            Action(if (item.photo) "Open photo" else "Open video") { open(item) }
        }
        if (original != null) {
            Action(if (status == false) "Open draft" else "Edit again") { vm.open(original) }
        } else if (status == true) {
            Muted("The original draft is gone.")
            Action("Import as new") { vm.panel = Panel("ET-Q13", "no-draft") }
        }
        Action("Back to projects", onClick = onProjects)
    }
}

@Composable
private fun OutputPreview(output: Output) {
    val resolver = LocalContext.current.contentResolver
    val uri = remember(output.uri) { Uri.parse(output.uri) }
    val bitmap by produceState<Bitmap?>(null, output.uri) {
        value = withContext(Dispatchers.IO) {
            try {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = Integer.highestOneBit((maxOf(output.width, output.height) / 660).coerceAtLeast(1))
                }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            } catch (_: Exception) { null }
        }
    }
    bitmap?.let {
        Box(Modifier.fillMaxWidth().height(220.dp).clip(PreviewShape).background(Color(0xFF29271F)), contentAlignment = Alignment.Center) {
            Image(it.asImageBitmap(), "Saved photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
