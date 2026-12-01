package com.example.myanzhuo

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun VideoExportSettings(vm: DeskViewModel, draft: Draft, save: (Draft) -> Unit, onStorage: () -> Unit) {
    val focus = LocalFocusManager.current
    val options = vm.options
    val supported by produceState<Map<Int, Boolean>?>(null, draft.ratio) {
        value = withContext(Dispatchers.Default) { Limits.resolutions.associateWith { canEncode(draft.ratio, it) } }
    }
    val canSave = supported?.get(options.resolution) == true
    val enoughSpace by produceState<Boolean?>(null) {
        value = withContext(Dispatchers.IO) { vm.storage.root.usableSpace >= Limits.RESERVE_BYTES }
    }
    val errors = remember(draft, options.resolution) { captionProblems(draft, options.resolution) }
    val notReviewed = draft.clips.sumOf { it.visible.count { cue -> cue.review == Review.NOT_REVIEWED } }
    val name = options.fileBase ?: draft.name
    val validName = videoFileName(name) != null
    val (w, h) = draft.ratio.size(options.resolution)
    Paper {
        draft.clips.firstOrNull()?.let {
            VideoStill(rememberVideoFrame(it.asset, it.start), it.look, 155.dp, "Export video preview")
        }
        OutlinedTextField(name, { vm.options = options.copy(fileBase = it) }, label = { Text("File name") },
            modifier = Modifier.fillMaxWidth(), singleLine = true, isError = !validName,
            supportingText = if (validName) null else { { Text("Enter 1–60 characters without slashes.") } })
        Section("Resolution")
        Choices(Limits.resolutions.map { "${it}p" }, "${options.resolution}p", onSelect = { label ->
            vm.options = options.copy(resolution = label.removeSuffix("p").toInt())
        }, enabled = { supported?.get(it.removeSuffix("p").toInt()) == true })
        if (supported == null) Text("Checking encoder support…")
        supported?.filterValues { !it }?.keys?.forEach { Muted("${it}p is unavailable on this device at ${draft.ratio.label}.") }
        Text("MP4 · $w × $h · ${draft.ratio.label} · ${time(draft.duration)}")
        SwitchLine("Include captions", options.captions && draft.hasCaptions, draft.hasCaptions) {
            vm.options = options.copy(captions = it)
        }
        SwitchLine("Include original audio", options.audio && draft.hasOutputAudio, draft.hasOutputAudio) {
            vm.options = options.copy(audio = it)
        }
        if (!draft.hasCaptions) Muted("This draft has no captions.")
        if (!draft.hasOutputAudio) Muted("This draft's audio is muted or unavailable.")
        if (draft.hasCaptions && options.captions && errors.isNotEmpty()) {
            Status("Fix ${errors.size} caption issues before exporting with captions.", error = true)
            Action("Review issues") { vm.panel = Panel("ET-Q12", "block") }
        } else if (draft.hasCaptions && !options.captions) {
            Muted("Captions are off for this export. They’ll stay in your draft.")
        } else if (notReviewed > 0) {
            Muted("$notReviewed captions are marked Not reviewed.")
        }
        if (enoughSpace == false) {
            Status("Not enough storage. Free some space and try again.", error = true)
            Action("Open storage settings", onClick = onStorage)
        }
        Action("Export video", primary = true, enabled = canSave && validName && enoughSpace != false &&
            draft.clips.isNotEmpty() && (!options.captions || errors.isEmpty())) {
            focus.clearFocus()
            when {
                draft.hasCaptions && !options.captions -> vm.panel = Panel("ET-Q12", "off")
                options.captions && notReviewed > 0 -> vm.panel = Panel("ET-Q12", "unreviewed")
                else -> save(draft)
            }
        }
        Muted("Files are saved to your device. Duplicate names receive a suffix.")
    }
}

@Composable
private fun SwitchLine(label: String, value: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    val active = enabled && !DeskBusy.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        Switch(value, change, enabled = active,
            modifier = Modifier.semantics { contentDescription = label })
    }
}
