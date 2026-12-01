@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.myanzhuo

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToLong

@Composable
internal fun rememberVideoFrame(asset: Asset, position: Long, maxEdge: Int = 360): Bitmap? {
    val frame by produceState<Bitmap?>(null, asset.path, position, maxEdge) {
        value = withContext(Dispatchers.IO) {
            val meta = MediaMetadataRetriever()
            try {
                meta.setDataSource(asset.path)
                if (android.os.Build.VERSION.SDK_INT >= 27) {
                    val scale = (maxEdge.toFloat() / maxOf(asset.width, asset.height).coerceAtLeast(1)).coerceAtMost(1f)
                    meta.getScaledFrameAtTime(position * 1000, MediaMetadataRetriever.OPTION_CLOSEST,
                        (asset.width * scale).toInt().coerceAtLeast(1), (asset.height * scale).toInt().coerceAtLeast(1))
                } else meta.getFrameAtTime(position * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) { null }
            finally { runCatching { meta.release() } }
        }
    }
    return frame
}

@Composable
internal fun VideoStill(bitmap: Bitmap?, look: Look = Look(), height: Dp = 140.dp, description: String? = null) {
    Box(Modifier.fillMaxWidth().height(height).clip(PreviewShape).background(Color(0xFF171816)),
        contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            val color = remember(look) { if (look == Look()) null else ColorFilter.colorMatrix(ColorMatrix(lookColorValues(look))) }
            Image(bitmap.asImageBitmap(), description, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = color)
        }
    }
}

@Composable
internal fun ProjectPreview(
    draft: Draft, vm: DeskViewModel? = null, sound: Boolean = draft.hasOutputAudio,
    captions: Boolean = true, height: Dp = 258.dp, pause: Boolean = false
) {
    if (draft.clips.isEmpty()) return
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val player = remember(draft, sound, captions, attempt) {
        val composition = videoComposition(draft, draft.ratio.size(540), captions, sound)
        CompositionPlayer.Builder(context).build().apply {
            setComposition(composition, (vm?.position ?: 0).coerceIn(0L, (draft.duration - 1).coerceAtLeast(0)))
        }
    }
    val request = vm?.selection
    var stopAt by remember(player) { mutableStateOf<Long?>(null) }
    // Initial seeks restore the playhead. Playback is started only by an explicit in-page action.
    LaunchedEffect(request) {
        val next = request ?: return@LaunchedEffect
        val owner = draft.clips.firstOrNull { it.id == next.clip } ?: return@LaunchedEffect
        val start = draft.projectTime(owner.id, next.from).coerceIn(0L, (draft.duration - 1).coerceAtLeast(0))
        stopAt = next.to?.let { draft.projectTime(owner.id, it) }
        player.seekTo(start)
        if (next.play && !pause) player.play() else player.pause()
        if (vm?.selection == next) vm.selection = null
    }
    LaunchedEffect(pause, player) { if (pause) player.pause() }
    PlayerControls(player, draft.duration, height, onRetry = { attempt++ }, onPosition = { at ->
        if (vm != null) {
            vm.position = at
            if (player.isPlaying && stopAt == null) vm.selected = draft.clipAt(at)?.id
        }
        val end = stopAt
        if (end != null && at >= end) {
            player.pause()
            player.seekTo(end.coerceAtMost(draft.duration - 1))
            stopAt = null
        }
    }, onSeek = { at ->
        stopAt = null
        if (vm != null) {
            vm.position = at
            vm.selected = draft.clipAt(at)?.id
            vm.selection = null
        }
    })
}

@Composable
internal fun FileVideoPreview(
    uri: Uri, duration: Long, from: Long = 0, to: Long? = null, height: Dp = 180.dp, autoPlay: Boolean = false, pause: Boolean = false
) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val player = remember(uri, from, to, attempt) {
        val media = MediaItem.Builder().setUri(uri)
        if (from > 0 || to != null) {
            val bounds = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from)
            if (to != null) bounds.setEndPositionMs(to)
            media.setClippingConfiguration(bounds.build())
        }
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true).apply {
            if (attempt > 0) setMediaCodecSelector(MediaCodecSelector.PREFER_SOFTWARE)
        }
        ExoPlayer.Builder(context, renderers).build().apply { setMediaItem(media.build()); playWhenReady = autoPlay }
    }
    LaunchedEffect(pause, player) { if (pause) player.pause() }
    PlayerControls(player, (to ?: duration) - from, height, { attempt++ })
}

@Composable
private fun PlayerControls(
    player: Player, duration: Long, height: Dp, onRetry: () -> Unit,
    onPosition: (Long) -> Unit = {}, onSeek: (Long) -> Unit = {}
) {
    val lifecycle = LocalLifecycleOwner.current
    val report by rememberUpdatedState(onPosition)
    var current by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0)) }
    var playing by remember(player) { mutableStateOf(false) }
    var error by remember(player) { mutableStateOf(false) }
    var ready by remember(player) { mutableStateOf(false) }
    var scrub by remember(player) { mutableStateOf<Float?>(null) }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onPlayerError(errorValue: PlaybackException) { error = true }
            override fun onRenderedFirstFrame() { ready = true }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.lifecycle.addObserver(observer)
        player.addListener(listener)
        player.prepare()
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player) {
        while (true) {
            current = player.currentPosition.coerceIn(0, duration.coerceAtLeast(0))
            report(current)
            delay(80)
        }
    }
    Box(Modifier.fillMaxWidth().height(height).clip(PreviewShape).background(Color(0xFF171816)),
        contentAlignment = Alignment.Center) {
        AndroidView(factory = { c ->
            PlayerView(c).apply { useController = false; setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER) }
        }, modifier = Modifier.fillMaxSize().semantics { contentDescription = "Video preview" },
            update = { it.player = player }, onRelease = { it.player = null })
        if (!ready && !error) Text("Loading video…", color = Color.White, style = MaterialTheme.typography.bodySmall)
    }
    if (error) {
        Status("Couldn't play this video on this device.", error = true)
        Action("Retry preview", onClick = onRetry)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action(if (playing) "Pause" else "Play", Modifier.widthIn(min = 78.dp), enabled = !error) {
            if (playing || player.playWhenReady && player.playbackState == Player.STATE_BUFFERING) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0)
                    onSeek(0)
                }
                player.play()
            }
        }
        Text(time(scrub?.roundToLong() ?: current, true) + " / " + time(duration),
            style = MaterialTheme.typography.bodySmall)
    }
    if (duration > 0) Slider(value = (scrub ?: current.toFloat()).coerceIn(0f, duration.toFloat()),
        onValueChange = { scrub = it; player.pause() }, onValueChangeFinished = {
            scrub?.roundToLong()?.let {
                player.seekTo(it)
                current = it
                onSeek(it)
            }
            scrub = null
        }, valueRange = 0f..duration.toFloat(), enabled = !error && !DeskBusy.current,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Playback position" })
}

internal fun Clip.fileUri(): Uri = Uri.fromFile(File(asset.path))
