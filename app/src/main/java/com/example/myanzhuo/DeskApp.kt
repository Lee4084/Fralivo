package com.example.myanzhuo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
internal fun DeskApp(
    vm: DeskViewModel, onBack: () -> Unit, onPick: (Boolean) -> Unit, onSave: (Draft) -> Unit,
    onShare: (Output) -> Unit, onOpen: (Output) -> Unit, onStorage: () -> Unit
) {
    val page = vm.page
    val draft = vm.draft
    var exports by rememberSaveable { mutableStateOf(false) }
    var settingsFrom by rememberSaveable { mutableStateOf(Page.TOOLS) }
    fun goProjects(showExports: Boolean) {
        exports = showExports
        vm.home(Page.PROJECTS)
    }
    fun settings(from: Page) {
        settingsFrom = from
        vm.notice = null
        vm.page = Page.SETTINGS
    }
    BackHandler(enabled = page != Page.TOOLS || vm.panel != null || vm.saving || vm.saveRetry != null) {
        when {
            vm.panel != null || vm.task != null || vm.saving || vm.saveRetry != null -> vm.back()
            page == Page.SETTINGS -> { vm.notice = null; vm.page = settingsFrom }
            page == Page.COMPLETE -> goProjects(true)
            else -> vm.back()
        }
    }
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(DeskBusy provides (vm.saving || vm.saveRetry != null)) {
        Surface(color = colors.background, contentColor = colors.onBackground) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = if (page.isHome) 16.dp else 5.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!page.isHome) DeskIconButton(Glyph.BACK, "Back", enabled = vm.task?.phase != "Cleaning up", onClick = onBack)
                    Text(page.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    if (page == Page.TOOLS) {
                        DeskIconButton(Glyph.PROFILE, "Personal center") { vm.notice = null; vm.page = Page.PROFILE }
                        DeskIconButton(Glyph.SETTINGS, "Settings") { settings(Page.TOOLS) }
                    }
                    if (draft != null && (page == Page.PHOTO || page == Page.VIDEO)) {
                        Action("Export", Modifier.widthIn(min = 72.dp), primary = true, enabled = draft.isPhoto || draft.clips.isNotEmpty()) {
                            vm.configureExport(draft, page)
                        }
                    }
                    if (page == Page.CAPTIONS && draft != null) {
                        Action(if (vm.captionsBack == Page.EXPORT) "Export settings" else "Continue",
                            Modifier.widthIn(min = 76.dp), primary = true) {
                            vm.page = vm.captionsBack
                            vm.notice = null
                        }
                    }
                }
                key(page) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        Column(
                            Modifier.widthIn(max = 640.dp).fillMaxWidth().testTag(page.id)
                                .verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (vm.panel == null) SaveRecovery(vm)
                            vm.notice?.takeIf { !vm.saving && vm.saveRetry == null }?.let {
                                Status(it, error = it.startsWith("Couldn't") || it.startsWith("Not enough"), success = it == "Saved")
                            }
                            when (page) {
                                Page.TOOLS -> Tools(vm, onAll = { goProjects(false) })
                                Page.PICKER -> Picker(vm, onPick, onStorage = { settings(Page.PICKER) })
                                Page.PREPARE -> PrepareClips(vm) { settings(Page.PREPARE) }
                                Page.GENERATE -> if (draft != null) GenerateCaptions(vm, draft) { settings(Page.GENERATE) }
                                Page.CAPTIONS -> if (draft != null) ReviewCaptions(vm, draft)
                                Page.VIDEO -> if (draft != null) EditVideo(vm, draft)
                                Page.PHOTO -> if (draft?.photo != null) PhotoEditor(vm, draft)
                                Page.FILTERS -> if (draft != null) {
                                    if (draft.isPhoto) PhotoFilters(vm, draft) else VideoFilters(vm, draft)
                                }
                                Page.PROJECTS -> ProjectList(vm, exports, selectTab = { exports = it })
                                Page.EXPORT -> if (draft != null) {
                                    if (draft.isPhoto) PhotoExportSettings(vm, draft, onSave, onStorage = { settings(Page.EXPORT) })
                                    else VideoExportSettings(vm, draft, onSave, onStorage = { settings(Page.EXPORT) })
                                }
                                Page.PROCESS -> ExportProcess(vm, onStorage = { settings(Page.PROCESS) }, onSave = onSave)
                                Page.COMPLETE -> Complete(vm, onShare, onOpen, onProjects = { goProjects(true) })
                                Page.SETTINGS -> SettingsPage(vm, onStorage)
                                Page.PROFILE -> PersonalCenter(vm)
                            }
                        }
                    }
                }
                if (page.isHome) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        NavAction("Tools", Glyph.TOOLS, page == Page.TOOLS, Modifier.weight(1f)) { vm.home(Page.TOOLS) }
                        NavAction("Projects", Glyph.PROJECTS, page == Page.PROJECTS, Modifier.weight(1f)) { goProjects(false) }
                    }
                }
            }
        }
        DeskPanels(vm, goProjects = { goProjects(true) }, onSave = onSave)
    }
}

private val Page.isHome get() = this == Page.PROJECTS || this == Page.TOOLS

@Composable
private fun NavAction(label: String, glyph: Glyph, active: Boolean, modifier: Modifier, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = click, enabled = !DeskBusy.current, modifier = modifier.heightIn(min = 64.dp).semantics { selected = active; role = Role.Tab },
        shape = PreviewShape, color = if (active) colors.primaryContainer else colors.surface,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            DeskIcon(glyph)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun SaveRecovery(vm: DeskViewModel) {
    if (vm.saving) {
        Paper { Meter("Saving…") }
    } else if (vm.saveRetry != null) {
        Paper {
            Status("Couldn't save your changes. Your last saved version is still available.", error = true)
            Action("Retry", primary = true, ignoreBusy = true) { vm.saveRetry?.invoke() }
            Action("Discard changes", ignoreBusy = true) { vm.discardSave() }
        }
    }
}

@Composable
private fun Tools(vm: DeskViewModel, onAll: () -> Unit) {
    val ready = !vm.loading && !vm.loadError
    Paper {
        HeroIllustration()
        Section("Make the words easy to follow")
        Muted("Create English captions from your own video.")
        Action("Auto Captions", primary = true, enabled = ready) { vm.pick(Entry.CAPTIONS) }
    }
    ToolTile(Glyph.VIDEO, "Video Editor", "Trim, split and arrange clips", enabled = ready) { vm.pick(Entry.VIDEO) }
    if (vm.modelUnavailable) Paper { Status("Caption model unavailable. Select a video to try preparing it again.", error = true) }
    ToolTile(Glyph.TOOLS, "Filters", "Adjust video or photo color", enabled = ready) { vm.panel = Panel("ET-Q01") }
    ToolTile(Glyph.PHOTO, "Photo Tools", "Crop and tune one photo", enabled = ready) { vm.pick(Entry.PHOTO) }
    Paper {
        Section("Recent projects")
        when {
            vm.loading -> Meter("Loading projects…")
            vm.loadError -> {
                Status("Projects couldn't be loaded.", error = true)
                Action("Retry", onClick = vm::load)
            }
            vm.library.drafts.isEmpty() -> Muted("Your saved edits will appear here.")
            else -> {
                for (draft in vm.library.drafts.take(3)) {
                    DraftRow(draft, onOpen = { vm.open(draft) })
                }
                Action("View all", onClick = onAll)
            }
        }
    }
    Paper { Muted("Your media stays on this device. No account is needed.") }
}

@Composable
private fun HeroIllustration() {
    val accent = MaterialTheme.colorScheme.primary
    val behind = MaterialTheme.colorScheme.primaryContainer
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Canvas(Modifier.fillMaxWidth().height(138.dp)) {
        val frame = minOf(size.width * .68f, 240.dp.toPx())
        val x = (size.width - frame) / 2
        drawRoundRect(behind, Offset(x - 23.dp.toPx(), 6.dp.toPx()), Size(frame, size.height - 28.dp.toPx()),
            CornerRadius(18.dp.toPx()))
        val outline = Offset(x + 14.dp.toPx(), 19.dp.toPx())
        drawRoundRect(ink, outline, Size(frame, size.height - 35.dp.toPx()), CornerRadius(15.dp.toPx()), style = Stroke(2.dp.toPx()))
        val caption = Offset(outline.x + 17.dp.toPx(), size.height * .59f)
        drawRoundRect(accent, caption, Size(frame * .67f, 22.dp.toPx()), CornerRadius(6.dp.toPx()))
        drawLine(Color(0xFF171816), caption + Offset(10.dp.toPx(), 11.dp.toPx()),
            caption + Offset(frame * .50f, 11.dp.toPx()), strokeWidth = 2.dp.toPx())
    }
}

@Composable
private fun ToolTile(glyph: Glyph, title: String, detail: String, enabled: Boolean, click: () -> Unit) {
    Paper(Modifier.clickable(enabled = enabled && !DeskBusy.current, onClick = click)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = PreviewShape, color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { DeskIcon(glyph) }
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Muted(detail)
            }
        }
    }
}

@Composable
private fun Picker(vm: DeskViewModel, open: (Boolean) -> Unit, onStorage: () -> Unit) {
    Paper {
        val photo = vm.isPhotoPicker
        Section(if (photo) "Choose one photo" else if (vm.relinking) "Choose the original video" else "Choose one or more videos")
        if (photo) Muted("Choose a JPEG or PNG from your device.") else {
            Muted("Choose SDR MP4 video with H.264 and AAC audio or no audio track.")
            Muted("Captions already part of a video's picture can't be edited as text.")
            if (!vm.relinking) Muted("${vm.remainingClips} clip slots available.")
        }
        val task = vm.task
        if (task != null) {
            Meter(task.phase)
            if (task.phase != "Cleaning up") Action("Cancel import") { vm.panel = Panel("ET-Q04") }
        } else {
            val failure = vm.prepareErrors.joinToString("\n")
            if (failure.isNotBlank()) {
                Status(failure, error = true)
                if (failure.contains("storage", ignoreCase = true)) Action("Open storage settings", onClick = onStorage)
            }
            Action(if (photo) "Choose photo" else "Choose videos", primary = true) { open(false) }
            if (vm.failedImports.isNotEmpty()) Action("Retry import", onClick = vm::retryImport)
            Action("Browse files") { open(true) }
        }
    }
}
