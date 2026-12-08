package com.example.myanzhuo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.myanzhuo.ui.theme.LocalDeskDark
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
        Surface(color = Color.Transparent, contentColor = colors.onBackground) {
            Column(Modifier.fillMaxSize().pearlBackground().safeDrawingPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = if (page.isHome) 16.dp else 5.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!page.isHome) DeskIconButton(Glyph.BACK, "Back", enabled = vm.task?.phase != "Cleaning up", onClick = onBack)
                    Text(if (page == Page.TOOLS) "Fralivo" else page.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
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
                    PearlNavigation {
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
    Text("What will you create?", style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ToolTile(Glyph.CAPTIONS, "Auto Captions", "Turn speech into English subtitles", 0,
            Modifier.weight(1f).fillMaxHeight(), ready) { vm.pick(Entry.CAPTIONS) }
        ToolTile(Glyph.VIDEO, "Video Editor", "Trim, split & arrange", 1,
            Modifier.weight(1f).fillMaxHeight(), ready) { vm.pick(Entry.VIDEO) }
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ToolTile(Glyph.TOOLS, "Filters", "Find your color mood", 2,
            Modifier.weight(1f).fillMaxHeight(), ready) { vm.panel = Panel("ET-Q01") }
        ToolTile(Glyph.PHOTO, "Photo Tools", "Crop, rotate & fine-tune", 3,
            Modifier.weight(1f).fillMaxHeight(), ready) { vm.pick(Entry.PHOTO) }
    }
    if (vm.modelUnavailable) Paper { Status("Caption model unavailable. Select a video to try preparing it again.", error = true) }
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
private fun ToolTile(
    glyph: Glyph, title: String, detail: String, tone: Int,
    modifier: Modifier, enabled: Boolean, click: () -> Unit
) {
    val dark = LocalDeskDark.current
    val colors = MaterialTheme.colorScheme
    val background = if (dark) listOf(
        Color(0xFF30394B), Color(0xFF49343A), Color(0xFF3D3551), Color(0xFF29413B)
    ) else listOf(
        Color(0xFFE0E8F5), Color(0xFFF9DCCF), Color(0xFFE9DFF7), Color(0xFFD8EAE2)
    )
    val accent = if (dark) listOf(
        Color(0xFFBDD3FA), Color(0xFFFFC5AA), Color(0xFFD7C2FF), Color(0xFFB3E2CD)
    ) else listOf(
        Color(0xFF293F63), Color(0xFF813E2E), Color(0xFF5C4081), Color(0xFF2C6252)
    )
    val shape = RoundedCornerShape(28.dp)
    Surface(onClick = click, enabled = enabled && !DeskBusy.current,
        modifier = modifier.heightIn(min = 214.dp), shape = shape,
        color = background[tone], contentColor = colors.onSurface) {
        Column(Modifier.background(Brush.linearGradient(listOf(
            background[tone], background[tone].copy(alpha = .65f)
        ))).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = RoundedCornerShape(25.dp),
                color = accent[tone], contentColor = if (dark) Color(0xFF29262E) else Color.White) {
                Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                    DeskIcon(glyph, Modifier.size(44.dp))
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 19.sp,
                lineHeight = 23.sp, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface.copy(alpha = .76f))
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
