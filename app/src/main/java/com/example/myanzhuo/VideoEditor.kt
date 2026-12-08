package com.example.myanzhuo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
internal fun PrepareClips(vm: DeskViewModel, onStorage: () -> Unit) {
    val clips = vm.trimQueue
    val clip = clips.firstOrNull { it.id == vm.selected } ?: clips.firstOrNull()
    val duration = clips.sumOf { it.duration } + (vm.draft?.duration ?: 0)
    val count = clips.size + (vm.draft?.clips?.size ?: 0)
    if (clip != null) Paper {
        Section(clip.asset.name)
        key(clip.id, clip.start, clip.end) {
            FileVideoPreview(clip.fileUri(), clip.asset.duration, from = clip.start, to = clip.end, pause = vm.panel != null)
        }
        Muted("Source · " + time(clip.asset.duration) + " · ${clip.asset.width} × ${clip.asset.height}")
        Text(time(clip.start) + " – " + time(clip.end))
        Action("Trim selected clip") { vm.panel = Panel("trim", "prepare", clip.id) }
    }
    Paper {
        Section("Selected clips")
        Text("$count of ${Limits.CLIPS} clips · ${time(duration)} / ${time(Limits.DURATION)}")
        clips.forEachIndexed { i, item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Action("Clip ${i + 1} · ${time(item.duration)}", enabled = item.id != clip?.id) { vm.selected = item.id }
                    Muted(item.asset.name)
                }
                Action("Remove", Modifier.widthIn(min = 76.dp)) {
                    vm.removeQueuedClip(item.id)
                }
            }
        }
        if (clips.isEmpty()) Muted("Add a clip to continue.")
        if (duration > Limits.DURATION) Status("Trim your project to ${time(Limits.DURATION)} or less to continue.", error = true)
        if (vm.remainingClips == 0) Muted("This project has reached the ${Limits.CLIPS}-clip limit.")
        if (vm.prepareErrors.isNotEmpty()) {
            Status(vm.prepareErrors.joinToString("\n"), error = true)
            if (vm.failedImports.isNotEmpty() && vm.remainingClips > 0) Action("Retry failed imports", onClick = vm::retryImport)
            if (vm.prepareErrors.any { it.contains("storage", true) }) Action("Open storage settings", onClick = onStorage)
            Action("Dismiss import errors") { vm.prepareErrors = emptyList() }
        }
        Action("Add clips", enabled = vm.remainingClips > 0, onClick = vm::addToPrepare)
        Action("Continue", primary = true, enabled = clips.isNotEmpty() && duration <= Limits.DURATION && count <= Limits.CLIPS,
            onClick = vm::acceptClips)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditVideo(vm: DeskViewModel, draft: Draft) {
    val clip = draft.clips.firstOrNull { it.id == vm.selected } ?: draft.clipAt(vm.position)
    Paper {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(draft.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Action("Rename", Modifier.widthIn(min = 76.dp)) { vm.panel = Panel("ET-Q10", clip = draft.id) }
        }
        if (clip == null) {
            Section("This project is empty")
            Text("Add a clip to continue editing.")
            Action("Add clips", primary = true) { vm.pick(Entry.ADD) }
        } else {
            ProjectPreview(draft, vm, pause = vm.panel != null)
            Muted("${draft.ratio.label} · ${clip.asset.width} × ${clip.asset.height} source")
        }
    }
    if (clip != null) {
        Paper {
            Section("Timeline")
            Text("${draft.clips.size} clips · ${time(draft.duration)}")
            Timeline(vm, draft, clip)
            val index = draft.clips.indexOf(clip)
            Muted("Clip ${index + 1} selected · ${time(clip.duration)}")
            if (draft.clips.size >= Limits.CLIPS) Muted("Add and Split become available after you remove a clip.")
            if (draft.clips.any { it.visible.any { cue -> cue.review == Review.NEEDS_REVIEW } }) {
                Status("A cut or split changed some captions. Check their text and timing.")
                Action("Review issues") { vm.reviewCaptions(issuesOnly = true) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("Trim", Modifier.widthIn(min = 64.dp)) { vm.panel = Panel("trim", "edit", clip.id) }
                Action("Split", Modifier.widthIn(min = 64.dp), enabled = draft.clips.size < Limits.CLIPS && clip.duration >= 2 * Limits.CLIP_MIN) {
                    vm.panel = Panel("split", clip = clip.id)
                }
                Action("Delete clip", Modifier.widthIn(min = 78.dp)) { vm.panel = Panel("ET-Q08", "clip", clip.id) }
                Action("Move left", Modifier.widthIn(min = 84.dp), enabled = index > 0) { moveClip(vm, draft, clip, -1) }
                Action("Move right", Modifier.widthIn(min = 84.dp), enabled = index < draft.clips.lastIndex) { moveClip(vm, draft, clip, 1) }
                Action("Add clips", Modifier.widthIn(min = 80.dp), enabled = draft.clips.size < Limits.CLIPS) { vm.pick(Entry.ADD) }
            }
        }
        Paper {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("Ratio", Modifier.widthIn(min = 60.dp)) { vm.panel = Panel("ET-Q05") }
                Action(if (clip.muted) "Unmute clip" else "Mute clip", Modifier.widthIn(min = 82.dp), enabled = clip.asset.audio) {
                    vm.commit(draft.update(clip.copy(muted = !clip.muted)))
                }
                Action("Captions", Modifier.widthIn(min = 82.dp)) {
                    if (draft.hasCaptions) vm.reviewCaptions() else vm.beginCaptions(draft.clips.map { it.id }, Page.VIDEO)
                }
                Action("Filters", Modifier.widthIn(min = 70.dp)) { vm.selected = clip.id; vm.page = Page.FILTERS }
            }
            if (!clip.asset.audio) Muted("This clip has no audio track.")
        }
    }
    if (vm.canUndo || vm.canRedo) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action("Undo", Modifier.weight(1f), enabled = vm.canUndo) { vm.history(false) }
        Action("Redo", Modifier.weight(1f), enabled = vm.canRedo) { vm.history(true) }
    }
}

@Composable
private fun Timeline(vm: DeskViewModel, draft: Draft, active: Clip) {
    val busy = DeskBusy.current
    BoxWithConstraints {
        val trackWidth = maxOf(maxWidth, 96.dp * draft.clips.size)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            draft.clips.forEachIndexed { index, clip ->
                key(clip.id) {
                    val width = maxOf(82.dp, trackWidth * (clip.duration.toFloat() / draft.duration))
                    val frame = rememberVideoFrame(clip.asset, clip.start, 160)
                    val moving by rememberUpdatedState<(Int) -> Unit> { direction -> moveClip(vm, draft, clip, direction) }
                    Surface(
                        Modifier.width(width).selectable(clip.id == active.id, enabled = !busy, role = Role.RadioButton) { vm.jump(clip) }
                            .pointerInput(clip.id, busy) {
                                if (busy) return@pointerInput
                                var drag = 0f
                                detectDragGesturesAfterLongPress(onDragStart = { drag = 0f },
                                    onDragEnd = { if (abs(drag) >= 35.dp.toPx()) moving(if (drag > 0) 1 else -1) }) { change, amount ->
                                    change.consume()
                                    drag += amount.x
                                }
                            },
                        shape = PreviewShape, color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(if (clip.id == active.id) 2.dp else 1.dp,
                            if (clip.id == active.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(Modifier.padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            VideoStill(frame, clip.look, 58.dp)
                            Text("Clip ${index + 1}", style = MaterialTheme.typography.labelMedium)
                            Muted(time(clip.duration))
                        }
                    }
                }
            }
        }
    }
}

private fun moveClip(vm: DeskViewModel, draft: Draft, clip: Clip, delta: Int) {
    val moved = draft.move(clip.id, delta)
    if (moved != draft) vm.commit(moved) { vm.jump(clip) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrimClip(vm: DeskViewModel, clip: Clip, prepare: Boolean, close: () -> Unit) {
    var start by rememberSaveable(clip.id) { mutableStateOf(time(clip.start)) }
    var end by rememberSaveable(clip.id) { mutableStateOf(time(clip.end)) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var rangeStart by rememberSaveable(clip.id) { mutableStateOf<Long?>(clip.start) }
    var rangeEnd by rememberSaveable(clip.id) { mutableStateOf<Long?>(clip.end) }
    val low = rangeStart
    val high = rangeEnd
    val valid = low != null && high != null && low >= 0 && high <= clip.asset.duration && high - low >= Limits.CLIP_MIN
    val draft = vm.draft
    val fits = prepare || low == null || high == null || (draft?.duration ?: 0) - clip.duration + high - low <= Limits.DURATION
    val changed = low != clip.start || high != clip.end
    val back = { if (vm.saveRetry == null && !vm.saving) { if (changed) confirm = true else close() } }
    val apply = {
        if (valid && fits) {
            val next = clip.copy(start = checkNotNull(low), end = checkNotNull(high))
            if (prepare) {
                vm.trimQueue = vm.trimQueue.map { if (it.id == clip.id) next else it }
                close()
            } else if (draft != null) vm.commit(draft.update(next)) { vm.jump(next); close() }
        }
    }
    DeskDialog("Trim clip", back) {
        Muted("Source video · " + time(clip.asset.duration))
        val a = (low ?: clip.start).coerceIn(0, clip.asset.duration)
        val b = (high ?: clip.end).coerceIn(a, clip.asset.duration)
        RangeSlider(a.toFloat()..b.toFloat(), { range ->
            rangeStart = range.start.roundToLong()
            rangeEnd = range.endInclusive.roundToLong()
            start = time(checkNotNull(rangeStart))
            end = time(checkNotNull(rangeEnd))
        }, valueRange = 0f..clip.asset.duration.toFloat(), enabled = !DeskBusy.current)
        TimeFields(start, end, { start = it; rangeStart = parseTime(it) }, { end = it; rangeEnd = parseTime(it) })
        if (!valid) Status("Choose an interval of at least half a second within this source.", error = true)
        if (!fits) Status("Keep the project at ${time(Limits.DURATION)} or less.", error = true)
        SaveRecovery(vm)
        Action("Apply trim", primary = true, enabled = valid && fits, onClick = apply)
        Action("Cancel", onClick = back)
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = { confirm = false; apply() })
}

@Composable
internal fun SplitClip(vm: DeskViewModel, draft: Draft, clip: Clip, close: () -> Unit) {
    val offset = draft.offset(clip.id)
    val minimum = offset + Limits.CLIP_MIN
    val maximum = offset + clip.duration - Limits.CLIP_MIN
    val initial = vm.position.coerceIn(offset, offset + clip.duration)
    var entered by rememberSaveable(clip.id) { mutableStateOf(time(initial)) }
    val at = if (entered == time(initial)) initial else parseTime(entered)
    val valid = at != null && at in minimum..maximum && draft.clips.size < Limits.CLIPS
    DeskDialog("Split clip", close) {
        OutlinedTextField(entered, { entered = it }, label = { Text("Split at project time") },
            modifier = Modifier.fillMaxWidth(), singleLine = true, isError = !valid)
        Muted("Keep at least half a second on each side. Use mm:ss.")
        if (!valid) Status("Choose a split between ${time(minimum)} and ${time(maximum)}.", error = true)
        SaveRecovery(vm)
        Action("Split", primary = true, enabled = valid) {
            val source = draft.sourceTime(clip.id, checkNotNull(at))
            val next = draft.split(clip.id, source)
            if (next != draft) vm.commit(next) {
                val right = next.clips[draft.clips.indexOf(clip) + 1]
                vm.jump(right)
                vm.notice = "Split at ${time(at)}. ${next.clips.size} clips · ${time(next.duration)}."
                close()
            }
        }
        Action("Cancel", onClick = close)
    }
}

@Composable
internal fun TimeFields(start: String, end: String, changeStart: (String) -> Unit, changeEnd: (String) -> Unit) {
    OutlinedTextField(start, changeStart, label = { Text("Start") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
    OutlinedTextField(end, changeEnd, label = { Text("End") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
}

@Composable
internal fun CanvasPanel(vm: DeskViewModel, draft: Draft, close: () -> Unit) {
    var ratio by rememberSaveable { mutableStateOf(draft.ratio) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val back = {
        if (!vm.saving && vm.saveRetry == null) {
            if (ratio == draft.ratio) close() else confirm = true
        }
    }
    val apply = { vm.commit(draft.copy(ratio = ratio), close) }
    DeskDialog("Canvas ratio", back) {
        val clip = draft.clips.firstOrNull { it.id == vm.selected } ?: draft.clips.firstOrNull()
        val frame = clip?.let { rememberVideoFrame(it.asset, it.start) }
        if (clip != null) BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(minOf(maxWidth, 150.dp * (ratio.x.toFloat() / ratio.y)))) {
                VideoStill(frame, clip.look, height = 150.dp, description = "Canvas ratio preview")
            }
        }
        Choices(CanvasRatio.entries.map { it.label }, ratio.label, onSelect = { label ->
            ratio = CanvasRatio.entries.first { it.label == label }
        })
        Muted("The full image fits inside the canvas. Empty areas are filled with black.")
        SaveRecovery(vm)
        Action("Apply ratio", primary = true, onClick = apply)
        Action("Cancel", onClick = back)
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = { confirm = false; apply() })
}
