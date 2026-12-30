package com.dbilgin.dfiles.ui.screens

import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.SftpMediaSource
import com.dbilgin.dfiles.data.sftp.SftpVolume
import com.dbilgin.dfiles.data.storage.TreePath
import com.dbilgin.dfiles.ui.viewmodel.RemoteAction
import com.dbilgin.dfiles.ui.viewmodel.RemoteFiles
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConnectedViewer(items: List<FileItem>, index: Int, remote: RemoteFiles, close: () -> Unit) {
    val pager = rememberPagerState(initialPage = index, pageCount = { items.size })
    val scope = rememberCoroutineScope()
    var controls by remember { mutableStateOf(true) }
    val current = items[pager.currentPage]
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].path }) { page ->
            // Composing a neighboring page must not start a second download or login.
            if (page == pager.currentPage) {
                val item = items[page]
                if (item.isVideo) ConnectedVideo(
                    item, remote, controls, { controls = it },
                    if (page > 0) ({ scope.launch { pager.animateScrollToPage(page - 1) } }) else null,
                    if (page < items.lastIndex) ({ scope.launch { pager.animateScrollToPage(page + 1) } }) else null
                ) else ConnectedImage(item, remote) { controls = !controls }
            }
        }
        if (controls) Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .65f)).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                Text("${pager.currentPage + 1} / ${items.size}  ·  ${current.formattedSize}",
                    style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
            }
            IconButton(onClick = { remote.cache(listOf(current), RemoteAction.SHARE) }) {
                Icon(Icons.Default.Share, "Share", tint = Color.White)
            }
            IconButton(onClick = { remote.cache(listOf(current), RemoteAction.CHOOSE_APP) }) {
                Icon(Icons.Default.OpenInNew, "Open with", tint = Color.White)
            }
        }
    }
}

@Composable
private fun ConnectedImage(item: FileItem, remote: RemoteFiles, toggle: () -> Unit) {
    if (item.path.startsWith("saf://")) {
        ZoomableImage(item.path, TreePath.document(item.path), toggle)
        return
    }
    val cache = LocalContext.current.cacheDir
    var path by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(item, attempt) {
        failed = false
        val folder = File(cache, "sftp/gallery-${UUID.randomUUID()}")
        try {
            path = withContext(Dispatchers.IO) { remote.previewImage(item, folder) }
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val local = path
        when {
            local != null -> ZoomableImage(local, null, toggle)
            failed -> Button(onClick = { attempt++ }) { Text("Retry image") }
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
private fun ConnectedVideo(
    item: FileItem,
    remote: RemoteFiles,
    controls: Boolean,
    show: (Boolean) -> Unit,
    previous: (() -> Unit)?,
    next: (() -> Unit)?
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var holder by remember { mutableStateOf<SurfaceHolder?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }
    var duration by remember { mutableIntStateOf(0) }
    var position by rememberSaveable(item.path) { mutableIntStateOf(0) }
    var playing by rememberSaveable(item.path) { mutableStateOf(true) }
    var scrub by remember { mutableStateOf<Int?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(item, holder, attempt) {
        val surface = holder ?: return@LaunchedEffect
        failed = false
        val media = MediaPlayer()
        var source: SftpMediaSource? = null
        try {
            media.setDisplay(surface)
            media.setOnErrorListener { _, _, _ -> failed = true; true }
            media.setOnCompletionListener {
                position = duration
                playing = false
                show(true)
            }
            withContext(Dispatchers.IO) {
                if (item.path.startsWith("saf://")) {
                    media.setDataSource(context, TreePath.document(item.path))
                } else {
                    val volume = remote.volume(item.path) as SftpVolume
                    val input = SftpMediaSource(volume, item)
                    source = input
                    media.setDataSource(input)
                }
                media.prepare()
            }
            if (media.videoWidth > 0 && media.videoHeight > 0) ratio = media.videoWidth.toFloat() / media.videoHeight
            duration = media.duration.coerceAtLeast(0)
            if (position in 1 until duration) media.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
            player = media
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            if (player === media) player = null
            media.setOnErrorListener(null)
            media.setOnCompletionListener(null)
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { media.release() }
                runCatching { source?.close() }
            }
        }
    }
    LaunchedEffect(player, playing, foreground, scrub != null, failed) {
        val media = player ?: return@LaunchedEffect
        if (failed) return@LaunchedEffect
        try {
            if (playing && foreground && scrub == null) {
                media.start()
                while (true) {
                    delay(250)
                    position = media.currentPosition.coerceIn(0, duration)
                }
            } else if (media.isPlaying) media.pause()
        } catch (_: IllegalStateException) { failed = true }
    }
    fun seek(to: Int) {
        position = to.coerceIn(0, duration)
        try { player?.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST) }
        catch (_: IllegalStateException) { failed = true }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).also { view ->
                    view.holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(surface: SurfaceHolder) { holder = surface }
                        override fun surfaceChanged(surface: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                        override fun surfaceDestroyed(surface: SurfaceHolder) { holder = null }
                    })
                }
            },
            modifier = Modifier.aspectRatio(ratio)
        )
        Box(Modifier.matchParentSize().pointerInput(controls) {
            detectTapGestures(onTap = { show(!controls) })
        })
        if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Unable to stream this video", color = Color.White)
            TextButton(onClick = { attempt++ }) { Text("Retry") }
            Button(onClick = { remote.cache(listOf(item), RemoteAction.OPEN) }) { Text("Download and play") }
        } else if (player == null) CircularProgressIndicator()
        else if (controls) PlaybackControls(
            Modifier.align(Alignment.BottomCenter), item.formattedSize, duration, scrub ?: position,
            playing, position == duration,
            onToggle = {
                if (position == duration) seek(0)
                playing = !playing
            },
            onScrub = { scrub = it },
            onScrubFinished = { scrub?.let { seek(it) }; scrub = null },
            onJump = { seek(position + it) },
            onPrevious = previous, onNext = next
        )
    }
}
