package com.example.myanzhuo

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File

internal enum class Page(val id: String, val title: String) {
    TOOLS("ET-P01", "Tools"), PICKER("ET-P02", "Select media"), PREPARE("ET-P03", "Prepare clips"),
    GENERATE("ET-P04", "Generate captions"), CAPTIONS("ET-P05", "Review captions"), VIDEO("ET-P06", "Edit video"),
    FILTERS("ET-P07", "Filters & adjustments"), PHOTO("ET-P08", "Edit photo"), PROJECTS("ET-P09", "Projects"),
    EXPORT("ET-P10", "Export settings"), PROCESS("ET-P11", "Exporting"), COMPLETE("ET-P12", "Export complete"),
    SETTINGS("ET-P13", "Settings & storage"), PROFILE("ET-P14", "Personal center")
}
internal enum class Entry { CAPTIONS, VIDEO, PHOTO, VIDEO_FILTER, PHOTO_FILTER, ADD }
internal data class Panel(val id: String, val action: String = "", val clip: String = "", val cue: String = "")
internal data class TaskUi(val phase: String, val detail: String = "", val progress: Int? = null)
internal data class Selection(val clip: String, val from: Long, val to: Long? = null, val play: Boolean = false, val token: String = newId())

internal class DeskViewModel(app: Application) : AndroidViewModel(app) {
    val storage = LocalMedia(app)
    private val engine = CaptionEngine(app, storage)
    private val preferences = app.getSharedPreferences("preferences", 0)
    var appearance by mutableStateOf(preferences.getString("appearance", "System") ?: "System")
        private set
    var page by mutableStateOf(Page.TOOLS)
    var root by mutableStateOf(Page.TOOLS)
    var library by mutableStateOf(Library())
        private set
    var loadError by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var saving by mutableStateOf(false)
        private set
    var saveRetry by mutableStateOf<(() -> Unit)?>(null)
        private set
    var panel by mutableStateOf<Panel?>(null)
    var notice by mutableStateOf<String?>(null)
    var task by mutableStateOf<TaskUi?>(null)
        private set
    var interrupted by mutableStateOf<JobRecord?>(null)
        private set
    var entry by mutableStateOf(Entry.VIDEO)
    val isPhotoPicker get() = entry == Entry.PHOTO || entry == Entry.PHOTO_FILTER
    var addingToQueue by mutableStateOf(false)
        private set
    var failedImports by mutableStateOf<List<Uri>>(emptyList())
        private set
    val remainingClips get() = (Limits.CLIPS - (draft?.clips?.size ?: 0) - trimQueue.size).coerceAtLeast(0)
    var reviewIssuesOnly by mutableStateOf(false)
    var captionsBack by mutableStateOf(Page.VIDEO)
    var saveElsewhere by mutableStateOf(false)
    var draftId by mutableStateOf<String?>(null)
        private set
    val draft get() = library.drafts.firstOrNull { it.id == draftId }
    val editor get() = if (draft?.isPhoto == true) Page.PHOTO else Page.VIDEO
    var output by mutableStateOf<Output?>(null)
    var selection by mutableStateOf<Selection?>(null)
    var position by mutableLongStateOf(0L)
    var selected by mutableStateOf<String?>(null)
    var options by mutableStateOf(ExportOptions())
    var trimQueue by mutableStateOf<List<Clip>>(emptyList())
    var captionTargets by mutableStateOf<List<String>>(emptyList())
    var failedTargets by mutableStateOf<List<String>>(emptyList())
    var generationResult by mutableStateOf<String?>(null)
    var exportError by mutableStateOf<String?>(null)
    var modelUnavailable by mutableStateOf(false)
    var prepareErrors by mutableStateOf<List<String>>(emptyList())
    var exportBack by mutableStateOf(Page.VIDEO)
    var generateBack by mutableStateOf(Page.VIDEO)
    var preparedConfirmation by mutableStateOf(false)
    private var replacement = false
    private var relinkId: String? = null
    val relinking get() = relinkId != null
    private var embeddedImport = false
    private var heavy: Job? = null
    private var backgroundStop = false
    private val undo = mutableStateListOf<Draft>()
    private val redo = mutableStateListOf<Draft>()
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    private val context get() = getApplication<Application>()

    init { load() }

    fun theme(value: String) {
        appearance = value
        preferences.edit().putString("appearance", value).apply()
    }

    fun load() {
        loading = true
        loadError = false
        viewModelScope.launch {
            try {
                val (loaded, oldTask) = withContext(Dispatchers.IO) {
                    var saved = storage.read()
                    val previous = saved.running ?: saved.interrupted
                    val pending = saved.pending
                    if (pending != null) {
                        saved = if (storage.isPublished(pending)) {
                            val recovered = pending.copy(name = storage.displayName(Uri.parse(pending.uri)) ?: pending.name)
                            saved.copy(outputs = listOf(recovered) + saved.outputs.filterNot { it.id == recovered.id })
                        }
                        else {
                            storage.removeOutput(Uri.parse(pending.uri))
                            saved
                        }
                    }
                    val recovery = previous?.takeUnless { pending != null && saved.outputs.any { item -> item.id == pending.id } }
                    saved = saved.copy(running = null, pending = null, interrupted = recovery)
                    storage.write(saved)
                    storage.clearUnused(saved.drafts)
                    storage.clearWork()
                    saved to recovery
                }
                library = loaded
                interrupted = oldTask
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                loadError = true
            } finally { loading = false }
        }
    }

    private suspend fun persist(value: Library) {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { storage.write(value) }
            library = value
        }
    }

    private fun save(change: (Library) -> Library, done: () -> Unit = {}) {
        if (saving || task != null || loading || loadError) return
        saving = true
        viewModelScope.launch {
            try {
                persist(change(library))
                saveRetry = null
                notice = "Saved"
                saving = false
                done()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                notice = "Couldn't save your changes."
                saveRetry = { save(change, done) }
            } finally { saving = false }
        }
    }

    fun discardSave() {
        saveRetry = null
        notice = "Previous saved changes kept."
        if (page == Page.PICKER && trimQueue.isEmpty()) cleanupUnused()
    }

    fun commit(value: Draft, done: () -> Unit = {}) {
        val old = draft
        save({ index ->
            val updated = value.copy(revision = (old?.revision ?: 0) + 1, updated = System.currentTimeMillis())
            index.copy(drafts = listOf(updated) + index.drafts.filterNot { it.id == updated.id })
        }) {
            if (old != null && value.id == old.id) {
                undo.add(old)
                if (undo.size > 50) undo.removeAt(0)
                redo.clear()
            }
            draftId = value.id
            if (value.clips.none { it.id == selected }) selected = value.clips.firstOrNull()?.id
            done()
        }
    }

    fun rename(item: Draft, name: String, done: () -> Unit) {
        if (item.id == draftId) {
            commit(item.copy(name = name), done)
        } else {
            save({ index -> index.copy(drafts = index.drafts.map {
                if (it.id == item.id) it.copy(name = name, revision = it.revision + 1, updated = System.currentTimeMillis())
                else it
            }.sortedByDescending { it.updated }) }, done)
        }
    }

    fun history(restore: Boolean) {
        val prior = if (restore) redo else undo
        val next = if (restore) undo else redo
        val item = prior.lastOrNull() ?: return
        val old = draft ?: return
        save({ index -> index.copy(drafts = listOf(item.copy(revision = old.revision + 1, updated = System.currentTimeMillis())) +
            index.drafts.filterNot { it.id == item.id }) }) {
            prior.removeAt(prior.lastIndex)
            next.add(old)
            selected = item.clips.firstOrNull()?.id
            selection = null
            position = 0
        }
    }

    fun home(target: Page) {
        if (saveRetry != null || saving) return
        root = target
        page = target
        notice = null
        panel = null
    }

    fun open(d: Draft) {
        if (d.assets.any { !File(it.path).isFile }) {
            panel = Panel("ET-Q13", "source", clip = d.id)
            return
        }
        draftId = d.id
        undo.clear()
        redo.clear()
        position = 0
        selected = d.clips.firstOrNull()?.id
        selection = null
        notice = null
        options = ExportOptions(audio = d.hasOutputAudio, captions = d.hasCaptions)
        saveElsewhere = false
        page = editor
        val recovery = interrupted
        if (recovery?.draftId == d.id) {
            if (recovery.kind == "captions") {
                beginCaptions(recovery.clips.filter { id -> d.clips.any { it.id == id } }, Page.VIDEO, recovery.replace)
                failedTargets = captionTargets
                generationResult = "Processing interrupted. Try the unfinished clips again."
            } else {
                page = Page.PROCESS
                exportError = "Export interrupted. Start again when you're ready."
            }
            interrupted = null
        }
    }

    fun pick(value: Entry) {
        relinkId = null
        addingToQueue = false
        embeddedImport = false
        trimQueue = emptyList()
        failedImports = emptyList()
        saveElsewhere = false
        if (value != Entry.ADD) {
            draftId = null
            undo.clear()
            redo.clear()
            options = ExportOptions()
        }
        entry = value
        prepareErrors = emptyList()
        page = Page.PICKER
        notice = null
    }

    fun addToPrepare() {
        addingToQueue = true
        page = Page.PICKER
        notice = null
    }

    fun relink(id: String) {
        val original = library.drafts.firstOrNull { it.id == id } ?: return
        pick(if (original.isPhoto) Entry.PHOTO else Entry.VIDEO)
        relinkId = id
    }

    fun importOutput(item: Output) {
        pick(if (item.photo) Entry.PHOTO else Entry.VIDEO)
        embeddedImport = item.captions
        import(listOf(Uri.parse(item.uri)))
    }

    fun jump(clip: Clip, from: Long = clip.start, to: Long? = null, play: Boolean = false) {
        val opened = draft ?: return
        if (opened.clips.none { it.id == clip.id }) return
        selected = clip.id
        position = opened.projectTime(clip.id, from).coerceIn(0, opened.duration)
        selection = Selection(clip.id, from, to, play)
    }

    fun reviewCaptions(returnTo: Page = Page.VIDEO, issuesOnly: Boolean = false) {
        reviewIssuesOnly = issuesOnly
        captionsBack = returnTo
        page = Page.CAPTIONS
        notice = null
    }

    fun configureExport(d: Draft, from: Page) {
        val suffix = if (d.isPhoto) "jpg" else "mp4"
        options = options.copy(fileBase = outputName(d, suffix).removeSuffix(".$suffix"),
            captions = d.hasCaptions, audio = d.hasOutputAudio)
        exportBack = from
        notice = null
        saveElsewhere = false
        page = Page.EXPORT
    }

    private fun cleanupUnused() {
        val paths = (library.drafts + undo + redo).toList()
        val queued = trimQueue.map { it.asset.path }
        val candidates = storage.sources.listFiles().orEmpty().toList()
        val keep = paths.flatMap { it.assets }.mapTo(hashSetOf()) { it.path }.apply { addAll(queued) }
        viewModelScope.launch(Dispatchers.IO) {
            candidates.filter { it.absolutePath !in keep }.forEach { it.delete() }
        }
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) { importBack(); return }
        val photo = isPhotoPicker
        val allowed = if (photo || relinkId != null) 1 else remainingClips
        if (allowed <= 0) { importBack(); notice = "This project already has " + Limits.CLIPS + " clips."; return }
        launchTask("Getting your media") {
            val errors = mutableListOf<String>()
            val clips = mutableListOf<Clip>()
            val failed = mutableListOf<Uri>()
            try {
                for (uri in uris.take(allowed)) {
                    try {
                        val asset = withContext(Dispatchers.IO) { storage.import(uri, photo) }
                        val prior = library.drafts.firstOrNull { it.id == relinkId }
                        if (!photo && prior != null) {
                            val missing = prior.assets.firstOrNull { !File(it.path).isFile }
                            if (missing == null || !matchesSource(missing, asset))
                                throw MediaProblem("This file doesn't match the missing source. Choose the original video.")
                            val restored = prior.copy(clips = prior.clips.map { clip ->
                                if (clip.asset.path == missing.path) clip.copy(asset = asset) else clip
                            })
                            task = null
                            commit(restored) {
                                relinkId = null
                                page = Page.VIDEO
                                if (restored.assets.any { !File(it.path).isFile })
                                    panel = Panel("ET-Q13", "source", clip = prior.id)
                            }
                        } else if (photo) {
                            val previousPhoto = prior?.photo
                            val candidate = if (previousPhoto == null) Draft(name = asset.name, photo = Photo(asset)) else {
                                val old = previousPhoto.asset
                                if (!matchesSource(old, asset)) throw MediaProblem("This file doesn't match the original photo. Choose the original file to restore the draft.")
                                prior.copy(photo = previousPhoto.copy(asset = asset))
                            }
                            withContext(Dispatchers.IO) { renderPhoto(candidate.photo!!, 320).recycle() }
                            task = null
                            commit(candidate) {
                                relinkId = null
                                page = if (entry == Entry.PHOTO_FILTER) Page.FILTERS else Page.PHOTO
                            }
                        } else {
                            if (clips.isEmpty()) task = TaskUi("Copying to app storage", "Getting your media from the device.")
                            clips += Clip(asset = asset)
                        }
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        failed += uri
                        errors += problem(error, "This media is unavailable. Choose another file.")
                    } catch (_: OutOfMemoryError) {
                        errors += "This device couldn't load the image. Choose a smaller photo."
                    }
                }
                if (uris.size > allowed) errors += "This project can contain up to " + Limits.CLIPS + " clips."
                prepareErrors = errors
                failedImports = failed
                if (clips.isNotEmpty() || addingToQueue && trimQueue.isNotEmpty()) {
                    trimQueue = trimQueue + clips
                    addingToQueue = false
                    page = Page.PREPARE
                } else if (errors.isNotEmpty()) {
                    cleanupUnused()
                }
            } catch (cancel: CancellationException) {
                val keep = (library.drafts + undo + redo + listOf(Draft(clips = trimQueue))).toList()
                withContext(NonCancellable + Dispatchers.IO) { storage.clearUnused(keep) }
                importBack()
                notice = if (backgroundStop) "Import interrupted." else "Import cancelled."
            }
        }
    }

    fun retryImport() {
        val failed = failedImports
        if (failed.isEmpty()) return
        addingToQueue = page == Page.PREPARE
        page = Page.PICKER
        import(failed)
    }

    private fun matchesSource(old: Asset, asset: Asset) =
        if (old.digest != null) asset.digest == old.digest else
            asset.width == old.width && asset.height == old.height && asset.bytes == old.bytes &&
                asset.duration == old.duration && asset.alpha == old.alpha

    fun importBack() {
        if (page == Page.PICKER && addingToQueue && trimQueue.isNotEmpty()) {
            addingToQueue = false
            page = Page.PREPARE
            return
        }
        addingToQueue = false
        trimQueue = emptyList()
        failedImports = emptyList()
        page = if (entry == Entry.ADD && draft != null) Page.VIDEO else root
        cleanupUnused()
    }

    fun removeQueuedClip(id: String) {
        trimQueue = trimQueue.filterNot { it.id == id }
        cleanupUnused()
    }

    fun acceptClips() {
        if (trimQueue.isEmpty() || trimQueue.size + (draft?.clips?.size ?: 0) > Limits.CLIPS || trimQueue.sumOf { it.duration } + (draft?.duration ?: 0L) > Limits.DURATION ||
            trimQueue.any { it.duration < Limits.CLIP_MIN }) return
        val first = trimQueue.first().asset
        val current = draft ?: Draft(name = first.name, ratio = CanvasRatio.match(first.width, first.height))
        val updated = current.copy(clips = current.clips + trimQueue)
        commit(updated) {
            trimQueue = emptyList()
            cleanupUnused()
            selection = null
            position = 0
            if (embeddedImport) notice = "This is a new draft. Captions already part of the picture can't be edited as text."
            when (entry) {
                Entry.CAPTIONS -> beginCaptions(updated.clips.map { it.id }, Page.VIDEO)
                Entry.VIDEO_FILTER -> page = Page.FILTERS
                else -> page = Page.VIDEO
            }
        }
    }

    fun beginCaptions(ids: List<String>, from: Page, regenerate: Boolean = false) {
        captionTargets = ids
        reviewIssuesOnly = false
        failedTargets = emptyList()
        generationResult = null
        preparedConfirmation = false
        generateBack = from
        replacement = regenerate
        page = Page.GENERATE
        panel = null
        notice = null
    }

    fun generate(prepareOnly: Boolean = false) {
        val current = draft ?: return
        val chosen = (failedTargets.ifEmpty { captionTargets }).toSet()
        val targets = current.clips.filter { it.id in chosen && it.asset.audio && (replacement || it.visible.isEmpty()) }
        if (targets.isEmpty()) return
        val skippedAudio = current.clips.count { it.id in captionTargets && !it.asset.audio }
        generationResult = null
        var modelReady = false
        val pending = targets.map { it.id }.toMutableList()
        val failed = mutableListOf<String>()
        var recognized = 0
        var cancelledHere = false
        var empty = 0
        launchTask("Preparing on device") {
            try {
                persist(library.copy(running = JobRecord("captions", current.id, pending.toList(), replacement), interrupted = library.interrupted?.takeIf { it.draftId != current.id }))
                withContext(Dispatchers.IO) {
                    // Close the native model on this dispatcher even if delivery to the UI is cancelled.
                    engine.prepare().use { model ->
                        withContext(Dispatchers.Main) {
                            modelReady = true
                            modelUnavailable = false
                            if (prepareOnly) {
                                preparedConfirmation = true
                            } else for ((index, clip) in targets.withIndex()) {
                                task = TaskUi("Generating captions", "Clip " + (current.clips.indexOf(clip) + 1) +
                                    " · " + (index + 1) + " of " + targets.size)
                                try {
                                    val result = withContext(Dispatchers.Default) { engine.recognize(model, clip) }
                                    val active = draft ?: break
                                    if (active.id != current.id || active.clips.firstOrNull { it.id == clip.id } != clip)
                                        throw MediaProblem("The clip changed. Start a new caption task.")
                                    val next = if (result.isNotEmpty()) active.update(clip.copy(cues = result))
                                        .copy(revision = active.revision + 1, updated = System.currentTimeMillis()) else active
                                    persist(library.copy(drafts = listOf(next) + library.drafts.filterNot { it.id == next.id },
                                        running = JobRecord("captions", current.id, (failed + (pending - clip.id)).distinct(), replacement)))
                                    pending.remove(clip.id)
                                    if (result.isEmpty()) empty++ else recognized++
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    failed += clip.id
                                    pending.remove(clip.id)
                                }
                            }
                        }
                    }
                }
                if (!prepareOnly) {
                    failedTargets = failed.toList()
                    generationResult = when {
                        failed.isNotEmpty() -> if (replacement) "Regeneration failed. Previous captions were kept."
                            else if (recognized > 0) "Partial success. Captions from $recognized clips were saved."
                            else "Couldn't generate captions for the selected clips."
                        recognized == 0 -> "No speech found. You can add captions manually."
                        else -> "Captions ready. $recognized clips completed." +
                            (if (empty > 0) " No speech found in $empty clips." else "") +
                            (if (skippedAudio > 0) " $skippedAudio clips had no audio track." else "")
                    }
                }
            } catch (error: CancellationException) {
                failedTargets = (failed + pending).distinct()
                generationResult = if (backgroundStop) "Processing interrupted. Completed captions were kept."
                    else "Cancelled. Completed captions were kept."
                cancelledHere = !backgroundStop
            } catch (error: Exception) {
                failedTargets = (failed + pending).distinct()
                modelUnavailable = !modelReady && error !is NoSpace
                generationResult = problem(error, if (modelUnavailable) "Caption model unavailable. Try preparing it again." else "Couldn't generate captions.")
            } catch (_: LinkageError) {
                failedTargets = (failed + pending).distinct()
                modelUnavailable = true
                generationResult = "Caption model unavailable on this device."
            } catch (_: OutOfMemoryError) {
                failedTargets = (failed + pending).distinct()
                generationResult = "The device ran out of memory. Try a shorter clip."
            } finally {
                finishJournal()
                if (cancelledHere) {
                    if (draft?.hasCaptions == true) reviewCaptions() else page = generateBack
                    notice = generationResult
                }
            }
        }
    }

    val needsPreparation get() = !engine.prepared || modelUnavailable

    fun export(d: Draft, destination: Uri? = null) {
        if (task != null || saving || saveRetry != null || draft?.id != d.id) return
        if (!d.isPhoto && (d.clips.isEmpty() || d.duration > Limits.DURATION ||
                options.captions && captionProblems(d, options.resolution).isNotEmpty())) return
        exportError = null
        page = Page.PROCESS
        val snapshot = options
        val photo = d.photo
        val mime = if (photo == null) "video/mp4" else if (snapshot.png) "image/png" else "image/jpeg"
        val suffix = if (photo == null) "mp4" else if (snapshot.png) "png" else "jpg"
        launchTask(if (photo == null) "Preparing video" else "Saving photo") {
            val temp = File(storage.work, newId() + "." + suffix)
            var uri = destination
            var published = false
            var returnAfterCleanup = false
            try {
                persist(library.copy(running = JobRecord("export", d.id), interrupted = library.interrupted?.takeIf { it.draftId != d.id }))
                withContext(Dispatchers.IO) { storage.requireSpace() }
                val asset = if (photo == null) {
                    if (!canEncode(d.ratio, snapshot.resolution)) throw MediaProblem("This resolution is unavailable on this device.")
                    task = TaskUi("Encoding video", "Keep the app open until your video is saved.")
                    encodeVideo(context, d, snapshot, temp) { progress ->
                        if (task?.phase != "Cleaning up") task = task?.copy(progress = progress)
                    }
                    task = TaskUi("Verifying output")
                    withContext(Dispatchers.IO) { verifyVideo(temp, d, snapshot) }
                } else withContext(Dispatchers.IO) {
                    val bitmap = renderPhoto(photo, snapshot.edge, white = !snapshot.png)
                    try {
                        temp.outputStream().use {
                            if (!bitmap.compress(if (snapshot.png) android.graphics.Bitmap.CompressFormat.PNG
                                else android.graphics.Bitmap.CompressFormat.JPEG, 90, it))
                                throw MediaProblem("Couldn't encode the photo.")
                        }
                    } finally { bitmap.recycle() }
                    val verified = probePhoto(temp, d.name)
                    val (cw, ch) = photo.crop.pixels(photo.width, photo.height)
                    val (ow, oh) = photoSize(cw, ch, snapshot.edge)
                    if (verified.width != ow || verified.height != oh) throw MediaProblem("The output size couldn't be verified.")
                    verified
                }
                task = TaskUi("Saving to device")
                val name = (if (photo == null) videoFileName(snapshot.fileBase ?: d.name)
                    else photoFileName(snapshot.fileBase ?: d.name, snapshot.png))
                        ?: throw MediaProblem("Enter a valid file name.")
                withContext(Dispatchers.IO) { storage.requireSpace(temp.length() + Limits.RESERVE_BYTES) }
                if (uri == null) {
                    withContext(NonCancellable) { uri = withContext(Dispatchers.IO) { storage.createOutput(name, mime) } }
                }
                val target = checkNotNull(uri)
                val record = Output(draftId = d.id, uri = target.toString(), name = withContext(Dispatchers.IO) { storage.displayName(target) } ?: name, mime = mime,
                    width = asset.width, height = asset.height, duration = asset.duration,
                    bytes = temp.length(), captions = photo == null && snapshot.captions && d.clips.any { it.visible.isNotEmpty() })
                persist(library.copy(pending = record))
                val exportContext = currentCoroutineContext()
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) { storage.publish(temp, target, destination == null) { exportContext.ensureActive() } }
                    published = true
                    if (!withContext(Dispatchers.IO) { storage.outputAvailable(record) }) {
                        published = false
                        throw MediaProblem("Couldn't verify the file on your device.")
                    }
                    val nameOnDevice = withContext(Dispatchers.IO) { storage.displayName(target) }
                    val saved = record.copy(name = nameOnDevice ?: record.name)
                    persist(library.copy(outputs = listOf(saved) + library.outputs, running = null, pending = null))
                    output = saved
                    page = Page.COMPLETE
                }
            } catch (error: CancellationException) {
                exportError = if (backgroundStop) "Export interrupted. Your edits were saved." else "Export cancelled. Your edits were saved."
                returnAfterCleanup = !backgroundStop
            } catch (error: Exception) {
                if (!d.isPhoto && context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)
                    android.util.Log.w("MoviaExport", "Video encoding or publishing failed", error)
                exportError = if (published) "The file was saved, but its project record couldn't be saved. Reopen the app to recover it."
                    else problem(error, "Export failed. Return to the editor or try again.")
            } catch (_: OutOfMemoryError) {
                exportError = "This device couldn't process this output. Try a smaller size."
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    temp.delete()
                    if (!published) uri?.let(storage::removeOutput)
                }
                if (!published) finishJournal()
                if (returnAfterCleanup) {
                    page = editor
                    notice = exportError
                }
            }
        }
    }

    private suspend fun finishJournal() {
        withContext(NonCancellable) {
            try {
                val recovery = if (backgroundStop) library.running else library.interrupted
                persist(library.copy(running = null, pending = null, interrupted = recovery))
            }
            catch (_: Exception) { notice = "Couldn't save the task status." }
        }
    }

    private fun launchTask(phase: String, run: suspend () -> Unit) {
        if (task != null || saving || loading || loadError) return
        backgroundStop = false
        task = TaskUi(phase)
        heavy = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try { run() }
            finally {
                task = null
                if (panel?.id == "ET-Q04") panel = null
            }
        }
    }

    fun cancelTask(interruption: Boolean = false) {
        if (task == null || task?.phase == "Cleaning up") return
        backgroundStop = interruption
        task = TaskUi("Cleaning up", "Please wait while temporary files are removed.")
        panel = null
        heavy?.cancel()
    }

    fun deleteDraft(id: String, all: Boolean = false) {
        save({ it.copy(drafts = if (all) emptyList() else it.drafts.filterNot { d -> d.id == id }) }) {
            panel = null
            if (all || draftId == id) {
                draftId = null
                undo.clear()
                redo.clear()
            }
            cleanupUnused()
            notice = "Drafts deleted. Exported files were kept."
        }
    }

    fun removeRecord(id: String, done: () -> Unit = {}) {
        save({ it.copy(outputs = it.outputs.filterNot { item -> item.id == id }) }) {
            panel = null
            done()
            notice = "Removed from list. The file is still on your device."
        }
    }

    fun clearCache() {
        if (task != null) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { storage.clearWork() }
            notice = "Temporary files cleared."
            panel = null
        }
    }

    fun back() {
        if (saving || saveRetry != null || task?.phase == "Cleaning up") return
        if (panel != null) { panel = null; return }
        if (task != null) { panel = Panel("ET-Q04"); return }
        val from = page
        page = when (page) {
            Page.PICKER -> { importBack(); page }
            Page.PREPARE -> if (trimQueue.isEmpty()) { importBack(); page } else {
                panel = Panel("ET-Q03", "prepare")
                page
            }
            Page.GENERATE -> generateBack
            Page.CAPTIONS -> captionsBack
            Page.VIDEO, Page.PHOTO -> root
            Page.FILTERS -> editor
            Page.EXPORT -> exportBack
            Page.PROCESS -> editor
            Page.COMPLETE -> Page.PROJECTS
            Page.SETTINGS, Page.PROJECTS, Page.PROFILE -> Page.TOOLS
            Page.TOOLS -> Page.TOOLS
        }
        if (from == Page.COMPLETE) root = Page.PROJECTS
        notice = null
    }
}

internal fun outputName(draft: Draft, suffix: String): String {
    val base = draft.name.map { if (it in "/\\:" || it.isISOControl()) '_' else it }.joinToString("")
        .trim('.', ' ').ifBlank { "Export" }
    return "$base.$suffix"
}

internal fun problem(error: Throwable, fallback: String): String = when {
    generateSequence(error) { it.cause }.any { it is NoSpace || it.message.orEmpty().contains("ENOSPC") || it.message.orEmpty().contains("No space left", true) } ->
        "Not enough storage. Free some space and try again."
    error is MediaProblem -> error.message ?: fallback
    else -> fallback
}
