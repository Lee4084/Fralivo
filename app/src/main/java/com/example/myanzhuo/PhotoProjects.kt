package com.example.myanzhuo

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DraftRow(draft: Draft, onOpen: () -> Unit, menu: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp).clickable(enabled = !DeskBusy.current, onClick = onOpen),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            val photo = draft.photo
            if (photo != null) {
                PhotoPreview(photo, Modifier.width(54.dp), height = 54.dp, edge = 112, description = null)
            } else DeskIcon(Glyph.VIDEO)
            Column(Modifier.weight(1f)) {
                Text(draft.name, style = MaterialTheme.typography.titleSmall)
                Muted(if (photo != null) "Photo · ${photo.asset.width} × ${photo.asset.height}" else "Video · " + time(draft.duration))
            }
        }
        menu?.invoke()
    }
}

@Composable
internal fun ProjectList(vm: DeskViewModel, exports: Boolean, selectTab: (Boolean) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("All") }
    fun matches(photo: Boolean) = filter == "All" || photo && filter == "Photos" || !photo && filter == "Videos"
    Paper {
        Choices(listOf("Drafts", "Exports"), if (exports) "Exports" else "Drafts", onSelect = { selectTab(it == "Exports") })
        Choices(listOf("All", "Videos", "Photos"), filter, onSelect = { filter = it })
    }
    when {
        vm.loading -> Paper { Meter("Loading projects…") }
        vm.loadError -> Paper {
            Status("Projects couldn't be loaded.", error = true)
            Action("Retry", onClick = vm::load)
        }
        exports -> {
            val entries = vm.library.outputs.filter { matches(it.photo) }
            if (entries.isEmpty()) ProjectsEmpty(vm, filter, true)
            else for (entry in entries) key(entry.id) {
                Paper {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = !DeskBusy.current) {
                            vm.output = entry
                            vm.page = Page.COMPLETE
                            vm.notice = null
                        }) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall)
                            Muted((if (entry.photo) "Photo" else "Video") + " · ${entry.width} × ${entry.height}")
                        }
                        DeskIconButton(Glyph.MORE, "Actions for " + entry.name) {
                            vm.output = entry
                            vm.panel = Panel("ET-Q11", "remove")
                        }
                    }
                }
            }
        }
        else -> {
            val drafts = vm.library.drafts.filter { matches(it.isPhoto) }
            if (drafts.isEmpty()) ProjectsEmpty(vm, filter, false)
            else for (draft in drafts) key(draft.id) {
                Paper {
                    DraftRow(draft, onOpen = { vm.open(draft) }, menu = {
                        var expanded by remember { mutableStateOf(false) }
                        Box {
                            DeskIconButton(Glyph.MORE, "Actions for " + draft.name) { expanded = true }
                            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = {
                                    expanded = false
                                    vm.panel = Panel("ET-Q10", clip = draft.id)
                                })
                                DropdownMenuItem(text = { Text("Delete draft") }, onClick = {
                                    expanded = false
                                    vm.panel = Panel("ET-Q11", "delete", clip = draft.id)
                                })
                            }
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun ProjectsEmpty(vm: DeskViewModel, filter: String, exports: Boolean) {
    Paper {
        DeskIcon(Glyph.PROJECTS)
        Section(if (filter != "All") "No projects in this category" else if (exports) "No exports yet" else "No drafts yet")
        Muted(if (exports) "Your saved exports will appear here." else "Your saved edits will appear here.")
        Action("Choose a tool", primary = true) { vm.home(Page.TOOLS) }
    }
}

@Composable
internal fun SettingsPage(vm: DeskViewModel, systemStorage: () -> Unit) {
    val context = LocalContext.current
    val values by produceState<List<Long>?>(null, vm.library, vm.notice) {
        value = withContext(Dispatchers.IO) { vm.storage.storage() }
    }
    Paper {
        Section("Appearance")
        Choices(listOf("System", "Light", "Dark"), vm.appearance, onSelect = vm::theme)
    }
    Paper {
        Section("Storage")
        values?.let {
            Text("Project media · " + Formatter.formatFileSize(context, it[0]))
            Text("Cache and temporary files · " + Formatter.formatFileSize(context, it[1]))
            Text("Available space · " + Formatter.formatFileSize(context, it[2]))
        }
        Action("Manage device storage", onClick = systemStorage)
        Action("Clear cache") {
            vm.panel = Panel("ET-Q11", if (vm.task != null) "busy" else if ((values?.get(1) ?: 0) <= 0) "empty" else "clear")
        }
        Action("Delete all drafts", enabled = vm.library.drafts.isNotEmpty()) {
            vm.panel = Panel("ET-Q11", if (vm.task != null) "busy" else "delete-all")
        }
    }
    Paper {
        Section("Information")
        for (topic in listOf("Help", LegalDocument.PRIVACY.title, "Open-source notices", "About")) {
            Action(topic) { vm.panel = Panel("ET-Q14", topic) }
        }
    }
}

@Composable
internal fun DeskPanels(vm: DeskViewModel, goProjects: () -> Unit, onSave: (Draft) -> Unit) {
    val dialog = vm.panel ?: return
    val draft = vm.draft
    val output = vm.output
    val close = { if (!vm.saving && vm.saveRetry == null) vm.panel = null }
    key(dialog) {
        when (dialog.id) {
            "ET-Q01" -> DeskDialog("Choose media type", close) {
                Action("Video", primary = true) { vm.panel = null; vm.pick(Entry.VIDEO_FILTER) }
                Action("Photo", primary = true) { vm.panel = null; vm.pick(Entry.PHOTO_FILTER) }
                Action("Cancel", onClick = close)
            }
            "trim" -> {
                val items = if (dialog.action == "prepare") vm.trimQueue else draft?.clips.orEmpty()
                items.firstOrNull { it.id == dialog.clip }?.let { TrimClip(vm, it, dialog.action == "prepare", close) }
            }
            "split" -> if (draft != null) draft.clips.firstOrNull { it.id == dialog.clip }?.let { SplitClip(vm, draft, it, close) }
            "ET-Q02" -> if (draft != null) draft.clips.firstOrNull { it.id == dialog.clip }?.let { clip ->
                EditCaption(vm, draft, clip, clip.visible.firstOrNull { it.id == dialog.cue }, close)
            }
            "ET-Q03" -> DeskDialog("Keep selected clips?", close) {
                Text("Save this selection to the project, discard it, or keep trimming.")
                val duration = vm.trimQueue.sumOf { it.duration } + (draft?.duration ?: 0)
                Action("Apply", primary = true, enabled = vm.trimQueue.isNotEmpty() && duration <= Limits.DURATION) {
                    vm.panel = null
                    vm.acceptClips()
                }
                Action("Discard") { vm.panel = null; vm.importBack() }
                Action("Keep editing", onClick = close)
            }
            "ET-Q04" -> {
                val (noun, keep) = when (vm.page) {
                    Page.PROCESS -> "export" to "Keep exporting"
                    Page.GENERATE -> "processing" to "Keep processing"
                    else -> "import" to "Keep importing"
                }
                val detail = when (vm.page) {
                    Page.PROCESS -> "Your saved edits will stay in the project."
                    Page.GENERATE -> "Completed captions are kept. The unfinished clip can be retried."
                    else -> "Temporary import files will be cleaned up."
                }
                Confirm("Cancel $noun?", detail, "Cancel $noun", keep, close) { vm.cancelTask() }
            }
            "ET-Q05" -> if (draft != null) CanvasPanel(vm, draft, close)
            "ET-Q06" -> if (draft != null) CaptionStylePanel(vm, draft, close)
            "ET-Q07" -> if (draft != null) Confirm("Regenerate captions for this clip?",
                "The new result will replace this clip’s captions, including edits you made. The current captions are kept if regeneration fails or is cancelled.",
                "Regenerate", "Keep captions", close) {
                vm.beginCaptions(listOf(dialog.clip), Page.CAPTIONS, regenerate = true)
            }
            "ET-Q08" -> if (draft != null) draft.clips.firstOrNull { it.id == dialog.clip }?.let { clip ->
                val caption = dialog.action == "caption"
                val detail = when {
                    caption -> "The caption will be removed from this draft."
                    draft.clips.size == 1 -> "This is the last clip. You can add more clips to the empty draft."
                    else -> "The clip and its editable captions will be removed from this draft."
                }
                Confirm(if (caption) "Delete this caption?" else "Delete this clip?", detail, "Delete",
                    cancel = close, recovery = { SaveRecovery(vm) }) {
                    if (caption) vm.commit(draft.update(clip.copy(cues = clip.cues.filterNot { it.id == dialog.cue })), close)
                    else vm.commit(draft.copy(clips = draft.clips.filterNot { it.id == clip.id })) {
                        vm.selection = null
                        vm.position = 0
                        close()
                    }
                }
            }
            "ET-Q09" -> if (draft?.photo != null) CropPhoto(vm, draft)
            "ET-Q10" -> vm.library.drafts.firstOrNull { it.id == dialog.clip }?.let { Rename(vm, it, close) }
            "ET-Q11" -> when (dialog.action) {
                "delete" -> Confirm("Delete this draft?", "Your original photo and exported files stay on your device.",
                    "Delete", cancel = close, recovery = { SaveRecovery(vm) }) { vm.deleteDraft(dialog.clip) }
                "delete-all" -> Confirm("Delete all drafts?", "Saved edits will be deleted. Originals and exports stay on your device.",
                    "Delete", cancel = close, recovery = { SaveRecovery(vm) }) { vm.deleteDraft("", all = true) }
                "remove" -> if (output != null) Confirm("Remove this export from the list?", "The file will stay on your device.",
                    "Remove from list", cancel = close, recovery = { SaveRecovery(vm) }) { vm.removeRecord(output.id, goProjects) }
                "clear" -> Confirm("Clear cache?", "Your saved drafts and exports will be kept.",
                    "Clear cache", cancel = close, proceed = vm::clearCache)
                else -> DeskDialog(if (dialog.action == "busy") "Finish or cancel the current task first." else "Nothing to clear", close) {
                    Action("Close", onClick = close)
                }
            }
            "ET-Q12" -> if (draft != null) when (dialog.action) {
                "block" -> Confirm("Fix caption issues", "Check the captions with timing, layout or review issues before exporting them.",
                    "Review issues", cancel = close) { close(); vm.reviewCaptions(Page.EXPORT, issuesOnly = true) }
                "off" -> Confirm("Export without captions?", "Editable captions will stay in your draft.",
                    "Export anyway", cancel = close) { close(); onSave(draft) }
                else -> DeskDialog("Some captions haven’t been reviewed", close) {
                    Text("Check names, spelling and timing, or continue with the current captions.")
                    Action("Review captions", primary = true) { close(); vm.reviewCaptions(Page.EXPORT) }
                    Action("Export anyway") { close(); onSave(draft) }
                    Action("Cancel", onClick = close)
                }
            }
            "ET-Q13" -> when (dialog.action) {
                "source" -> DeskDialog("Source media unavailable", close) {
                    val photo = vm.library.drafts.firstOrNull { it.id == dialog.clip }?.isPhoto == true
                    Text("Choose the original file to restore this draft’s saved edits.")
                    Action(if (photo) "Choose photo" else "Choose video", primary = true) { close(); vm.relink(dialog.clip) }
                    Action("Close", onClick = close)
                }
                "no-draft" -> if (output != null) Confirm("Import as new",
                    if (output.photo) "Start a new draft from the saved photo."
                    else "Start a new video draft. Captions already part of the video’s picture can’t be recovered as editable text.",
                    if (output.photo) "Import photo" else "Import video", cancel = close) {
                    vm.panel = null
                    vm.importOutput(output)
                }
                else -> DeskDialog(if (dialog.action == "mismatch") "The file has changed" else "File no longer available", close) {
                    Text("Open the draft to export again, or remove this entry from Projects.")
                    output?.let { file -> vm.library.drafts.firstOrNull { it.id == file.draftId }?.let {
                        Action("Open draft", primary = true) { vm.panel = null; vm.open(it) }
                    } }
                    Action("Remove from list") { vm.panel = Panel("ET-Q11", "remove") }
                    Action("Close", onClick = close)
                }
            }
            "ET-Q14" -> if (dialog.action == "restore" && draft?.photo != null) {
                Confirm("Restore original photo?", "This resets the crop, rotation, filter and adjustments.",
                    "Restore", cancel = close, recovery = { SaveRecovery(vm) }) { vm.commit(draft.copy(photo = Photo(draft.photo.asset))) { vm.panel = null } }
            } else if (dialog.action == LegalDocument.PRIVACY.title || dialog.action == LegalDocument.TERMS.title) {
                LegalDocumentPanel(LegalDocument.entries.first { it.title == dialog.action }, close)
            } else DeskDialog(dialog.action, close) {
                when (dialog.action) {
                    "Help" -> {
                        Text("Choose your own video or photo. Your media is processed on this device.")
                        Text("For English captions, select clips, generate captions, and review spelling and timing. " +
                            "A project can contain up to ${Limits.CLIPS} clips and ${time(Limits.DURATION)} of selected video.")
                        Text("Use Photo Tools for one JPEG or PNG. Uninstalling Movia removes its drafts.")
                    }
                    "Open-source notices" -> {
                        Text("This build uses AndroidX, Gson, Vosk and JNA.")
                        Text("The bundled Vosk English model is available under Apache License 2.0.")
                        val context = LocalContext.current
                        val license by produceState<String?>(null) {
                            value = withContext(Dispatchers.IO) { runCatching { readAsset(context, "Apache-2.0.txt") }.getOrNull() }
                        }
                        license?.let { Text(it) }
                    }
                    "About" -> Text("Movia · Version 1.0")
                }
                Action("Close", onClick = close)
            }
        }
    }
}

@Composable
private fun Rename(vm: DeskViewModel, draft: Draft, close: () -> Unit) {
    var text by rememberSaveable(draft.id) { mutableStateOf(draft.name) }
    var attempted by rememberSaveable(draft.id) { mutableStateOf(false) }
    var confirm by rememberSaveable(draft.id) { mutableStateOf(false) }
    val trimmed = text.trim()
    val valid = trimmed.isNotEmpty() && trimmed.codePointCount(0, trimmed.length) <= 60
    val back = {
        if (!vm.saving && vm.saveRetry == null) {
            if (text != draft.name) confirm = true else close()
        }
    }
    val apply = {
        attempted = true
        if (valid) vm.rename(draft, trimmed) { vm.panel = null }
    }
    DeskDialog("Rename project", back) {
        OutlinedTextField(text, { text = it }, label = { Text("Project name") },
            singleLine = true, isError = attempted && !valid, modifier = Modifier.fillMaxWidth())
        if (attempted && !valid) Status("Enter a name between 1 and 60 characters.", error = true)
        SaveRecovery(vm)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Cancel", Modifier.weight(1f), onClick = back)
            Action("Save", Modifier.weight(1f), primary = true, onClick = apply)
        }
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = { confirm = false; apply() })
}
