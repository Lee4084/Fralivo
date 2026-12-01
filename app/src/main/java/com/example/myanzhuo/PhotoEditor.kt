package com.example.myanzhuo

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val cropSaver = listSaver<Crop, Float>(
    save = { listOf(it.left, it.top, it.right, it.bottom) },
    restore = { Crop(it[0], it[1], it[2], it[3]) }
)
private val lookSaver = listSaver<Look, Int>(
    save = { listOf(it.preset.ordinal, it.intensity, it.brightness, it.contrast, it.saturation) },
    restore = { Look(Preset.entries[it[0]], it[1], it[2], it[3], it[4]) }
)

private sealed interface PreviewImage {
    data object Loading : PreviewImage
    data object Unavailable : PreviewImage
    data class Ready(val bitmap: Bitmap) : PreviewImage
}

@Composable
internal fun PhotoPreview(
    photo: Photo, modifier: Modifier = Modifier, height: Dp = 290.dp,
    edge: Int = 768, white: Boolean = false, description: String? = "Photo preview",
    onReplace: (() -> Unit)? = null
) {
    var attempt by remember { mutableIntStateOf(0) }
    val result by produceState<PreviewImage>(PreviewImage.Loading, photo, edge, white, attempt) {
        value = try {
            if (edge > 160) delay(70)
            val bitmap = withContext(Dispatchers.IO) { renderPhoto(photo, edge, white = white) }
            PreviewImage.Ready(bitmap)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            PreviewImage.Unavailable
        } catch (_: OutOfMemoryError) {
            PreviewImage.Unavailable
        }
    }
    val current = result
    val square = edge <= 160
    Box(modifier.fillMaxWidth().height(height).clip(PreviewShape)
        .background(if (white) Color.White else Color(0xFF29271F)), contentAlignment = Alignment.Center) {
        if (current is PreviewImage.Ready) {
            val w = current.bitmap.width
            val h = current.bitmap.height
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val width = if (square) maxWidth else min(maxWidth, maxHeight * (w.toFloat() / h))
                val imageHeight = if (square) maxHeight else min(maxHeight, maxWidth * (h.toFloat() / w))
                Box(Modifier.size(width, imageHeight), contentAlignment = Alignment.Center) {
                    if (photo.asset.alpha && !white) Checker()
                    Image(current.bitmap.asImageBitmap(), description, Modifier.fillMaxSize(),
                        contentScale = if (square) ContentScale.Crop else ContentScale.Fit)
                }
            }
        } else if (!square) {
            Surface(shape = PreviewShape, color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(10.dp)) {
                Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (current == PreviewImage.Unavailable) {
                        Text("Couldn't load this photo.")
                        Action("Retry preview", Modifier.widthIn(min = 120.dp)) { attempt++ }
                        if (onReplace != null) Action("Choose another photo", Modifier.widthIn(min = 120.dp), onClick = onReplace)
                    } else Text("Loading photo…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Checker() {
    Canvas(Modifier.matchParentSize()) {
        val cell = 10.dp.toPx()
        val rows = (size.height / cell).toInt()
        val cols = (size.width / cell).toInt()
        for (row in 0..rows) for (col in 0..cols) {
            drawRect(if ((row + col) % 2 == 0) Color(0xFFF4EEE1) else Color(0xFFD3CBBD),
                topLeft = Offset(col * cell, row * cell), size = Size(cell, cell))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoEditor(vm: DeskViewModel, draft: Draft) {
    val photo = requireNotNull(draft.photo)
    val (w, h) = photo.crop.pixels(photo.width, photo.height)
    Paper {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(draft.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Action("Rename", Modifier.widthIn(min = 76.dp)) { vm.panel = Panel("ET-Q10", clip = draft.id) }
        }
        PhotoPreview(photo, onReplace = { vm.pick(Entry.PHOTO) })
        Text("$w × $h", style = MaterialTheme.typography.titleSmall)
        Muted("Photo only" + if (photo.asset.alpha) " · Transparent PNG" else "")
        if (photo.look.preset != Preset.ORIGINAL) {
            Text(photo.look.preset.label + " · " + photo.look.intensity, style = MaterialTheme.typography.labelLarge)
        }
        if (photo.asset.alpha) Muted("The checkerboard shows transparent areas.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PhotoTool(Glyph.CROP, "Crop") { vm.panel = Panel("ET-Q09") }
            PhotoTool(Glyph.ROTATE, "Rotate") {
                vm.commit(draft.copy(photo = photo.copy(rotation = (photo.rotation + 90) % 360, crop = photo.crop.rotate())))
            }
            PhotoTool(Glyph.TOOLS, "Filters") { vm.notice = null; vm.page = Page.FILTERS }
            PhotoTool(Glyph.RESTORE, "Restore") { vm.panel = Panel("ET-Q14", "restore") }
        }
        Muted("Edits are saved to this project. Your original photo stays unchanged.")
    }
    if (vm.canUndo || vm.canRedo) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Undo", Modifier.weight(1f), enabled = vm.canUndo) { vm.history(false) }
            Action("Redo", Modifier.weight(1f), enabled = vm.canRedo) { vm.history(true) }
        }
    }
}

@Composable
private fun PhotoTool(glyph: Glyph, label: String, action: () -> Unit) {
    OutlinedButton(action, Modifier.heightIn(min = 48.dp), enabled = !DeskBusy.current, shape = PreviewShape,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
        DeskIcon(glyph)
        Spacer(Modifier.width(5.dp))
        Text(label)
    }
}

@Composable
internal fun CropPhoto(vm: DeskViewModel, draft: Draft) {
    val photo = requireNotNull(draft.photo)
    var crop by rememberSaveable(draft.id, stateSaver = cropSaver) { mutableStateOf(photo.crop) }
    val ratios = remember(photo.width, photo.height) {
        mapOf("Original" to Crop(), "1:1" to Crop.forRatio(photo.width, photo.height, 1f),
            "4:5" to Crop.forRatio(photo.width, photo.height, 4f / 5),
            "16:9" to Crop.forRatio(photo.width, photo.height, 16f / 9))
    }
    var selected by rememberSaveable(draft.id) {
        mutableStateOf(ratios.entries.firstOrNull { it.value == photo.crop }?.key ?: "Free")
    }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val (w, h) = crop.pixels(photo.width, photo.height)
    val valid = w >= 1 && h >= 1
    val close = { vm.panel = null }
    val back = {
        if (!vm.saving && vm.saveRetry == null) {
            if (crop != photo.crop) confirm = true else close()
        }
    }
    val apply = {
        if (valid && !vm.saving && vm.saveRetry == null) {
            vm.commit(draft.copy(photo = photo.copy(crop = crop))) { close() }
        }
    }
    DeskDialog("Crop photo", back) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(188.dp), contentAlignment = Alignment.Center) {
            val width = min(maxWidth, maxHeight * (photo.width.toFloat() / photo.height))
            val height = min(maxHeight, maxWidth * (photo.height.toFloat() / photo.width))
            Box(Modifier.size(width, height).clip(PreviewShape)) {
                PhotoPreview(photo.copy(crop = Crop()), height = height, description = "Crop preview")
                val marker = MaterialTheme.colorScheme.primary
                Canvas(Modifier.matchParentSize()) {
                    val l = crop.left * size.width
                    val t = crop.top * size.height
                    val r = crop.right * size.width
                    val b = crop.bottom * size.height
                    val shade = Color.Black.copy(alpha = .57f)
                    drawRect(shade, size = Size(size.width, t))
                    drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                    drawRect(shade, Offset(0f, t), Size(l, b - t))
                    drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                    drawRect(marker, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                }
            }
        }
        Text("Choose a crop ratio. Your original photo stays unchanged.")
        Choices(listOf("Free", "Original", "1:1", "4:5", "16:9"), selected, onSelect = {
            selected = it
            ratios[it]?.let { ratio -> crop = ratio }
        })
        if (selected == "Free") {
            CropRange("Left and right edges", crop.left..crop.right) { crop = crop.copy(left = it.start, right = it.endInclusive) }
            CropRange("Top and bottom edges", crop.top..crop.bottom) { crop = crop.copy(top = it.start, bottom = it.endInclusive) }
        }
        Text("$w × $h")
        if (!valid) Status("Choose a valid crop area before applying.", error = true)
        SaveRecovery(vm)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Cancel", Modifier.weight(1f), onClick = back)
            Action("Apply crop", Modifier.weight(1f), primary = true, enabled = valid, onClick = apply)
        }
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = {
        confirm = false
        apply()
    })
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)

private fun CropRange(label: String, range: ClosedFloatingPointRange<Float>, change: (ClosedFloatingPointRange<Float>) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    RangeSlider(value = range, onValueChange = change, enabled = !DeskBusy.current,
        startThumb = {
            SliderDefaults.Thumb(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                modifier = Modifier.semantics { contentDescription = "$label, start" })
        },
        endThumb = {
            SliderDefaults.Thumb(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                modifier = Modifier.semantics { contentDescription = "$label, end" })
        })
}

@Composable
internal fun PhotoFilters(vm: DeskViewModel, draft: Draft) {
    val photo = requireNotNull(draft.photo)
    FilterEditor(vm, draft.id, draft.name, photo.look, Page.PHOTO,
        applyLook = { look, _ -> vm.commit(draft.copy(photo = photo.copy(look = look))) { vm.page = Page.PHOTO } },
        preview = { look -> PhotoPreview(photo.copy(look = look), height = 228.dp) },
        thumbnail = { preset -> PhotoPreview(photo.copy(look = Look(preset = preset)), height = 48.dp, edge = 112, description = null) })
}

@Composable
internal fun VideoFilters(vm: DeskViewModel, draft: Draft) {
    val clip = draft.clips.firstOrNull { it.id == vm.selected } ?: draft.clips.firstOrNull() ?: return
    val at = remember(clip.id) { draft.sourceTime(clip.id, vm.position).coerceIn(clip.start, clip.end - 1) }
    val frame = rememberVideoFrame(clip.asset, at)
    FilterEditor(vm, clip.id, "Selected clip · Clip " + (draft.clips.indexOf(clip) + 1), clip.look, Page.VIDEO,
        allAvailable = draft.clips.size > 1,
        applyLook = { look, all ->
            val updated = if (all) draft.copy(clips = draft.clips.map { it.copy(look = look) })
                else draft.update(clip.copy(look = look))
            vm.commit(updated) { vm.page = Page.VIDEO }
        }, preview = { look -> VideoStill(frame, look, 228.dp, "Adjusted video frame") },
        thumbnail = { preset -> VideoStill(frame, Look(preset = preset), 48.dp) })
}

@Composable
private fun FilterEditor(
    vm: DeskViewModel, id: String, name: String, saved: Look, page: Page,
    allAvailable: Boolean = false, applyLook: (Look, Boolean) -> Unit,
    preview: @Composable (Look) -> Unit, thumbnail: @Composable (Preset) -> Unit
) {
    var look by rememberSaveable(id, stateSaver = lookSaver) { mutableStateOf(saved) }
    var adjusting by rememberSaveable { mutableStateOf(false) }
    var compare by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable(id) { mutableStateOf(false) }
    val close = { vm.page = page; vm.notice = null }
    val back = {
        if (!vm.saving && vm.saveRetry == null) {
            if (look != saved) confirm = true else close()
        }
    }
    val apply = {
        if (look == saved) close()
        else applyLook(look, false)
    }
    BackHandler(onBack = back)
    Paper {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Action(if (compare) "Show edits" else "Compare", Modifier.widthIn(min = 96.dp)) { compare = !compare }
        }
        preview(if (compare) Look() else look)
        if (compare) Muted("Showing original color.")
        Choices(listOf("Filters", "Adjust"), if (adjusting) "Adjust" else "Filters", onSelect = { adjusting = it == "Adjust" })
        if (!adjusting) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in Preset.entries) {
                    val selected = preset == look.preset
                    Surface(
                        Modifier.width(72.dp).heightIn(min = 48.dp)
                            .selectable(selected, enabled = !DeskBusy.current, role = Role.RadioButton) {
                                compare = false
                                look = look.copy(preset = preset)
                            },
                        shape = PreviewShape, color = MaterialTheme.colorScheme.surfaceVariant,
                        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            thumbnail(preset)
                            Text(preset.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                }
            }
            Adjustment("Intensity", look.intensity, 0..100, enabled = look.preset != Preset.ORIGINAL) {
                compare = false
                look = look.copy(intensity = it)
            }
        } else {
            Adjustment("Brightness", look.brightness, -100..100) { compare = false; look = look.copy(brightness = it) }
            Adjustment("Contrast", look.contrast, -100..100) { compare = false; look = look.copy(contrast = it) }
            Adjustment("Saturation", look.saturation, -100..100) { compare = false; look = look.copy(saturation = it) }
        }
        Action("Reset") { compare = false; look = Look() }
        if (allAvailable) Action("Apply to all clips") { all = true }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action("Cancel", Modifier.weight(1f), onClick = back)
        Action("Apply", Modifier.weight(1f), primary = true, onClick = apply)
    }
    if (all) Confirm("Apply filter to all clips?", "This replaces the filters and adjustments on the other clips.",
        "Apply to all", cancel = { if (!vm.saving && vm.saveRetry == null) all = false }, recovery = { SaveRecovery(vm) }) {
        applyLook(look, true)
    }
    if (confirm) Unsaved(keep = { confirm = false }, discard = close, apply = { confirm = false; apply() })
}

@Composable
private fun Adjustment(label: String, value: Int, range: IntRange, enabled: Boolean = true, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text(value.toString(), style = MaterialTheme.typography.bodySmall)
    }
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = range.first.toFloat()..range.last.toFloat(),
        enabled = enabled && !DeskBusy.current,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = label })
    if (!enabled) Muted("Choose a filter to adjust its intensity.")
}
