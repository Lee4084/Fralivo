package com.example.myanzhuo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

@Composable
internal fun GenerateCaptions(vm: DeskViewModel, draft: Draft, onStorage: () -> Unit) {
    val targets = draft.clips.filter { it.id in vm.captionTargets }
    val audioTargets = targets.filter { it.asset.audio }
    val task = vm.task
    val result = vm.generationResult
    Paper {
        targets.firstOrNull()?.let {
            VideoStill(rememberVideoFrame(it.asset, it.start), it.look, description = "Selected video")
        }
        Section("English")
        Text(targets.joinToString(", ") { "Clip ${draft.clips.indexOf(it) + 1}" }.ifEmpty { "No clips selected" })
        Muted("Selected range · " + time(targets.sumOf { it.duration }))
        Text("Movia uses the source audio on this device. It can generate captions from muted clips.")
        if (targets.any { !it.asset.audio }) {
            Muted("${targets.count { !it.asset.audio }} of the selected clips have no audio track.")
        }
        when {
            task != null -> {
                Meter(task.phase)
                if (task.detail.isNotEmpty()) Text(task.detail)
                if (task.phase != "Cleaning up") Action("Cancel processing") { vm.panel = Panel("ET-Q04") }
            }
            result != null -> {
                Status(result, error = vm.failedTargets.isNotEmpty() || vm.modelUnavailable)
                if (result.contains("storage", true)) Action("Open storage settings", onClick = onStorage)
                if (vm.failedTargets.isNotEmpty()) {
                    Text("Try again: " + draft.clips.filter { it.id in vm.failedTargets }
                        .joinToString(", ") { "Clip ${draft.clips.indexOf(it) + 1}" })
                    Action(if (vm.modelUnavailable) "Prepare captions again" else "Retry failed", primary = true) {
                        vm.generate(prepareOnly = vm.needsPreparation)
                    }
                }
                if (draft.hasCaptions) Action("Review captions", primary = true) { vm.reviewCaptions() }
                else Action("Add manually") { vm.reviewCaptions() }
                Action("Back to editor") { vm.page = Page.VIDEO }
            }
            audioTargets.isEmpty() -> {
                Status(if (targets.isEmpty()) "No clips need captions." else "No audio track")
                Action("Add manually", primary = true) { vm.reviewCaptions() }
                Action("Back to editor") { vm.page = Page.VIDEO }
            }
            vm.needsPreparation && !vm.preparedConfirmation ->
                Action("Prepare on device", primary = true) { vm.generate(prepareOnly = true) }
            else -> {
                if (vm.preparedConfirmation) Status("English captions are ready to generate.")
                Action("Generate captions", primary = true) { vm.generate() }
                Action("Back to editor") { vm.page = Page.VIDEO }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReviewCaptions(vm: DeskViewModel, draft: Draft) {
    val issues = remember(draft, vm.options.resolution) { captionProblems(draft, vm.options.resolution) }
    val selected = draft.clips.firstOrNull { it.id == vm.selected } ?: draft.clips.firstOrNull()
    Paper {
        if (draft.clips.isEmpty()) {
            Section("No captions yet")
            Action("Back to editor") { vm.page = Page.VIDEO }
        } else {
            // Caption review always listens to the underlying speech.
            val audible = remember(draft) { draft.copy(mute = false, clips = draft.clips.map { it.copy(muted = false) }) }
            ProjectPreview(audible, vm, pause = vm.panel != null)
            if (selected != null) Text("Clip ${draft.clips.indexOf(selected) + 1} selected")
            Action("Style") { vm.panel = Panel("ET-Q06") }
            if (draft.missing.isNotEmpty()) {
                Action("Generate missing captions (${draft.missing.size})") {
                    vm.beginCaptions(draft.missing.map { it.id }, Page.CAPTIONS)
                }
            }
            if (issues.isNotEmpty()) {
                Status("${issues.size} captions need attention before captioned export.", error = true)
                Action(if (vm.reviewIssuesOnly) "Show all captions" else "Show issues only") { vm.reviewIssuesOnly = !vm.reviewIssuesOnly }
            }
        }
    }
    draft.clips.forEachIndexed { index, clip ->
        val visible = clip.visible
        val shown = if (vm.reviewIssuesOnly && issues.isNotEmpty()) visible.filter { it.id in issues } else visible
        if (!vm.reviewIssuesOnly || issues.isEmpty() || shown.isNotEmpty()) key(clip.id) {
            Paper {
                Section("Clip ${index + 1}")
                Muted(clip.asset.name + " · " + time(clip.duration))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("Select clip ${index + 1}", Modifier.widthIn(min = 100.dp), enabled = clip.id != selected?.id) { vm.jump(clip) }
                    Action(if (visible.isEmpty()) "Add manually" else "Add caption", Modifier.widthIn(min = 96.dp)) {
                        val desired = if (draft.clipAt(vm.position)?.id == clip.id) draft.sourceTime(clip.id, vm.position) else clip.start
                        if (clip.openCaptionRange(desired) == null) {
                            vm.notice = "Move the playhead to an empty part of this clip before adding a caption."
                            if (selected?.id != clip.id) vm.jump(clip)
                        } else {
                            vm.selected = clip.id
                            vm.panel = Panel("ET-Q02", "add", clip.id)
                        }
                    }
                }
                if (visible.isEmpty()) {
                    Muted(if (clip.asset.audio) "No captions yet" else "No audio track. You can add captions manually.")
                    if (clip.asset.audio) Action("Generate for this clip") {
                        vm.beginCaptions(listOf(clip.id), Page.CAPTIONS)
                    }
                } else if (clip.id == selected?.id && clip.asset.audio) {
                    Action("Regenerate this clip") { vm.panel = Panel("ET-Q07", clip = clip.id) }
                }
                shown.forEachIndexed { row, cue ->
                    if (row != 0) HorizontalDivider()
                    CaptionLine(vm, draft, clip, cue, issues[cue.id])
                }
            }
        }
    }
    if (vm.canUndo || vm.canRedo) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action("Undo", Modifier.weight(1f), enabled = vm.canUndo) { vm.history(false) }
        Action("Redo", Modifier.weight(1f), enabled = vm.canRedo) { vm.history(true) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptionLine(vm: DeskViewModel, draft: Draft, clip: Clip, cue: Cue, problem: String?) {
    val current = vm.position in draft.projectTime(clip.id, cue.start) until draft.projectTime(clip.id, cue.end)
    Column(Modifier.fillMaxWidth().clickable(enabled = !DeskBusy.current) { vm.jump(clip, cue.start, cue.end, true) },
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Muted(time(draft.projectTime(clip.id, cue.start)) + " – " + time(draft.projectTime(clip.id, cue.end)))
        Text(cue.text, style = if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
        if (current) Muted("At playhead")
        Status(cue.review.label, error = cue.review == Review.NEEDS_REVIEW, success = cue.review == Review.REVIEWED)
        if (problem != null) Muted(problem)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action("Listen", Modifier.widthIn(min = 70.dp)) { vm.jump(clip, cue.start, cue.end, true) }
        Action("Edit", Modifier.widthIn(min = 58.dp)) {
            vm.jump(clip, cue.start)
            vm.panel = Panel("ET-Q02", "edit", clip.id, cue.id)
        }
        if (cue.review != Review.REVIEWED) Action("Mark reviewed", Modifier.widthIn(min = 98.dp)) {
            val invalid = clip.cueError(cue)
            if (invalid != null || !captionFits(cue.text, draft.style, draft.ratio.size(vm.options.resolution))) {
                vm.notice = invalid ?: "This caption doesn't fit. Shorten it or choose a smaller style."
                vm.panel = Panel("ET-Q02", "edit", clip.id, cue.id)
            } else {
                val next = cue.copy(review = Review.REVIEWED)
                vm.commit(draft.update(clip.copy(cues = clip.cues.map { if (it.id == cue.id) next else it })))
            }
        }
        Action("Delete caption", Modifier.widthIn(min = 102.dp)) { vm.panel = Panel("ET-Q08", "caption", clip.id, cue.id) }
    }
}

@Composable
internal fun EditCaption(vm: DeskViewModel, draft: Draft, clip: Clip, original: Cue?, close: () -> Unit) {
    val at = if (draft.clipAt(vm.position)?.id == clip.id) draft.sourceTime(clip.id, vm.position) else clip.start
    val fresh = remember(clip.id, original?.id) { clip.openCaptionRange(at) }
    val initialStart = original?.start ?: fresh?.first ?: clip.start
    val initialEnd = original?.end ?: fresh?.last ?: minOf(clip.end, clip.start + 2000)
    var text by rememberSaveable(original?.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(original?.text.orEmpty())) }
    var start by rememberSaveable(original?.id) { mutableStateOf(time(draft.projectTime(clip.id, initialStart))) }
    var end by rememberSaveable(original?.id) { mutableStateOf(time(draft.projectTime(clip.id, initialEnd))) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var play by rememberSaveable { mutableStateOf(false) }
    val low = if (start == time(draft.projectTime(clip.id, initialStart))) initialStart
        else parseTime(start)?.let { draft.sourceTime(clip.id, it) }
    val high = if (end == time(draft.projectTime(clip.id, initialEnd))) initialEnd
        else parseTime(end)?.let { draft.sourceTime(clip.id, it) }
    val normalized = normalizeCaption(text.text)
    val changed = normalized != original?.text.orEmpty() || low != initialStart || high != initialEnd
    val back = {
        if (!vm.saving && vm.saveRetry == null) {
            if (changed) confirm = true else close()
        }
    }
    val save: (Boolean) -> Unit = { split ->
        val candidate = Cue(id = original?.id ?: newId(), start = low ?: -1, end = high ?: -1, text = normalized,
            review = Review.REVIEWED, boundary = original?.boundary)
        val bad = clip.cueError(candidate)
        if (bad != null) error = bad
        else {
            val rows = if (split) candidate.splitText(normalizeCaption(text.text.take(text.selection.start)).length)
                ?.let { listOf(it.first, it.second) } else listOf(candidate)
            when {
                rows == null -> error = "Place the text cursor between words with enough time for both captions."
                rows.any { !captionFits(it.text, draft.style, draft.ratio.size(vm.options.resolution)) } ->
                    error = "This caption doesn't fit. Shorten it, split it, or choose a smaller style."
                else -> {
                    val next = clip.copy(cues = (clip.cues.filterNot { it.id == candidate.id } + rows).sortedBy { it.start })
                    vm.commit(draft.update(next)) { vm.jump(next, candidate.start); close() }
                }
            }
        }
    }
    DeskDialog(if (original == null) "Add caption" else "Edit caption", back) {
        Muted("Use project time in mm:ss. Keep these times inside this clip.")
        if (play && low != null && high != null && low >= clip.start && high > low && high <= clip.end) {
            FileVideoPreview(clip.fileUri(), clip.asset.duration, low, high, height = 112.dp, autoPlay = true)
            Action("Stop listening") { play = false }
        } else Action("Listen to caption", enabled = low != null && high != null && low >= clip.start && high > low && high <= clip.end) {
            play = true
        }
        OutlinedTextField(text, { text = it; error = null }, label = { Text("Caption text") },
            modifier = Modifier.fillMaxWidth(), minLines = 2)
        TimeFields(start, end, { start = it; play = false; error = null }, { end = it; play = false; error = null })
        error?.let { Status(it, error = true) }
        SaveRecovery(vm)
        Action("Save caption", primary = true) { save(false) }
        if (original != null) Action("Split caption") { save(true) }
        Action("Cancel", onClick = back)
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = { confirm = false; save(false) })
}

private fun normalizeCaption(value: String) = value.trim().replace(Regex("\\s+"), " ")

@Composable
internal fun CaptionStylePanel(vm: DeskViewModel, draft: Draft, close: () -> Unit) {
    var treatment by rememberSaveable { mutableStateOf(draft.style.treatment) }
    var size by rememberSaveable { mutableStateOf(draft.style.size) }
    var position by rememberSaveable { mutableStateOf(draft.style.position) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val style = CaptionStyle(treatment, size, position)
    val back = { if (!vm.saving && vm.saveRetry == null) { if (style != draft.style) confirm = true else close() } }
    val apply = { vm.commit(draft.copy(style = style), close) }
    DeskDialog("Caption style", back) {
        val clip = draft.clips.firstOrNull { it.id == vm.selected } ?: draft.clips.firstOrNull()
        if (clip != null) {
            val at = draft.sourceTime(clip.id, vm.position).coerceIn(clip.start, clip.end - 1)
            val frame = rememberVideoFrame(clip.asset, at)
            val cue = clip.visible.firstOrNull { at in it.start until it.end } ?: clip.visible.firstOrNull()
            Box {
                VideoStill(frame, clip.look, height = 140.dp)
                val alignment = when (position) {
                    "Top" -> Alignment.TopCenter
                    "Center" -> Alignment.Center
                    else -> Alignment.BottomCenter
                }
                if (cue != null) Surface(Modifier.align(alignment).padding(8.dp), shape = PreviewShape,
                    color = androidx.compose.ui.graphics.Color.Black.copy(alpha = if (treatment == "Box") .85f else .57f),
                    contentColor = androidx.compose.ui.graphics.Color.White) {
                    Text(cue.text, Modifier.padding(6.dp), maxLines = 3, style = when (size) {
                        "Small" -> MaterialTheme.typography.bodySmall
                        "Large" -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.bodyMedium
                    })
                }
            }
        }
        Section("Treatment")
        Choices(listOf("Basic", "Outline", "Box"), treatment, onSelect = { treatment = it })
        Section("Size")
        Choices(listOf("Small", "Medium", "Large"), size, onSelect = { size = it })
        Section("Position")
        Choices(listOf("Top", "Center", "Bottom"), position, onSelect = { position = it })
        SaveRecovery(vm)
        Action("Apply style", primary = true, onClick = apply)
        Action("Cancel", onClick = back)
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = { confirm = false; apply() })
}
