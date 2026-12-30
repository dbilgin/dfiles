package com.dbilgin.dfiles.ui.screens

import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.components.OpenWithSheet
import com.dbilgin.dfiles.util.FileUtils
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun VideoPlayerScreen(
    videos: List<String>,
    startIndex: Int,
    onNavigateBack: () -> Unit,
    onDelete: ((String) -> Unit)? = null,
    externalUri: Uri? = null
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, (videos.size - 1).coerceAtLeast(0)),
        pageCount = { videos.size }
    )
    
    var showControls by rememberSaveable { mutableStateOf(true) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentVideo = videos.getOrNull(pagerState.currentPage)
    val currentFile = currentVideo?.let { File(it) }
    
    var openWith by remember { mutableStateOf<FileItem?>(null) }
    openWith?.let { OpenWithSheet(it) { openWith = null } }

    // Handle hardware back button
    BackHandler {
        onNavigateBack()
    }
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Pager for swiping between videos
        HorizontalPager(
            state = pagerState,
            key = { videos[it] },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            VideoPlayer(
                videoPath = videos[page],
                externalUri = externalUri,
                active = page == pagerState.currentPage,
                showControls = showControls,
                onShowControls = { showControls = it },
                onPrevious = if (page > 0) {
                    { scope.launch { pagerState.animateScrollToPage(page - 1) } }
                } else null,
                onNext = if (page < videos.lastIndex) {
                    { scope.launch { pagerState.animateScrollToPage(page + 1) } }
                } else null
            )
        }

        // Top bar
        if (showControls && currentFile != null) {
            TopAppBar(
                title = { 
                    Column {
                        Text(
                            text = externalUri?.lastPathSegment ?: currentFile.name,
                            maxLines = 1,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${pagerState.currentPage + 1} / ${videos.size}",
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack, 
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                },
                actions = {
                    if (externalUri == null) {
                        IconButton(onClick = { FileUtils.shareFile(context, FileItem.fromFile(currentFile)) }) {
                            Icon(Icons.Filled.Share, "Share", tint = Color.White)
                        }
                        IconButton(onClick = { openWith = FileItem.fromFile(currentFile) }) {
                            Icon(Icons.Filled.OpenInNew, "Open with", tint = Color.White)
                        }
                    }
                    if (onDelete != null) {
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(Icons.Filled.Delete, "Delete", tint = Color.White)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.6f)
                ),
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }

    // Delete confirmation dialog
    if (showDeleteDialog && currentVideo != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            icon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete Video") },
            text = { Text("Are you sure you want to delete this video?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete?.invoke(currentVideo)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun VideoPlayer(
    videoPath: String,
    externalUri: Uri?,
    active: Boolean,
    showControls: Boolean,
    onShowControls: (Boolean) -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?
) {
    // Each pager page owns its playback state. Preloading a neighbor must not change this timeline.
    val file = remember(videoPath) { File(videoPath) }
    val fileSize = remember(file, externalUri) { if (externalUri == null) formatFileSize(file.length()) else "" }
    var view by remember { mutableStateOf<VideoView?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var duration by remember { mutableIntStateOf(0) }
    var position by rememberSaveable(videoPath) { mutableIntStateOf(0) }
    var scrubPosition by remember { mutableStateOf<Int?>(null) }
    var playRequested by rememberSaveable(videoPath) { mutableStateOf(true) }
    var ended by rememberSaveable(videoPath) { mutableStateOf(false) }
    val isActive by rememberUpdatedState(active)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                foreground = false
                view?.pause()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                foreground = true
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val playing = active && foreground && playRequested && scrubPosition == null
    LaunchedEffect(view, player, playing) {
        val video = view ?: return@LaunchedEffect
        if (!playing) {
            video.pause()
            return@LaunchedEffect
        }
        if (player == null) return@LaunchedEffect
        video.start()
        while (true) {
            delay(250)
            if (video.isPlaying) position = video.currentPosition.coerceIn(0, duration)
        }
    }

    fun seekTo(target: Int) {
        val video = view ?: return
        if (video.duration <= 0) return
        position = target.coerceIn(0, duration)
        ended = position == duration
        if (ended) playRequested = false
        player?.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    view = this
                    setOnPreparedListener { media ->
                        player = media
                        duration = media.duration.coerceAtLeast(0)
                        if (position > 0 && duration > 0) {
                            val resumeAt = position.coerceAtMost(duration - 1)
                            media.seekTo(resumeAt.toLong(), MediaPlayer.SEEK_CLOSEST)
                        }
                    }
                    setOnCompletionListener {
                        position = duration
                        ended = true
                        playRequested = false
                        if (isActive) onShowControls(true)
                    }
                    setVideoURI(externalUri ?: FileProvider.getUriForFile(context, "${context.packageName}.provider", file))
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.stopPlayback() }
        )

        // Receive taps above the native VideoView without stealing horizontal swipes.
        Box(Modifier.matchParentSize().pointerInput(showControls) {
            detectTapGestures(onTap = { onShowControls(!showControls) })
        })

        if (showControls && active) {
            PlaybackControls(
                modifier = Modifier.align(Alignment.BottomCenter),
                fileSize = fileSize,
                duration = duration,
                position = scrubPosition ?: position,
                playing = playRequested,
                ended = ended,
                onToggle = {
                    if (ended) seekTo(0)
                    playRequested = !playRequested
                },
                onScrub = { scrubPosition = it },
                onScrubFinished = {
                    scrubPosition?.let { seekTo(it) }
                    scrubPosition = null
                },
                onJump = { offset -> seekTo(position + offset) },
                onPrevious = onPrevious,
                onNext = onNext
            )
        }
    }
}

@Composable
internal fun PlaybackControls(
    modifier: Modifier,
    fileSize: String,
    duration: Int,
    position: Int,
    playing: Boolean,
    ended: Boolean,
    onToggle: () -> Unit,
    onScrub: (Int) -> Unit,
    onScrubFinished: () -> Unit,
    onJump: (Int) -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?
) {
    val ready = duration > 0
    Column(
        modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.26f to Color.Black.copy(alpha = 0.56f),
                    1f to Color.Black.copy(alpha = 0.9f)
                )
            )
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerButton(Icons.Filled.SkipPrevious, "Previous video", onClick = onPrevious)
            PlayerButton(Icons.Filled.Replay10, "Back 10 seconds", enabled = ready) { onJump(-10_000) }
            FilledIconButton(
                onClick = onToggle,
                enabled = ready,
                modifier = Modifier.size(60.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.White, contentColor = Color.Black
                )
            ) {
                val (icon, label) = when {
                    ended -> Icons.Filled.Replay to "Replay"
                    playing -> Icons.Filled.Pause to "Pause"
                    else -> Icons.Filled.PlayArrow to "Play"
                }
                Icon(icon, label, Modifier.size(36.dp))
            }
            PlayerButton(Icons.Filled.Forward10, "Forward 10 seconds", enabled = ready) { onJump(10_000) }
            PlayerButton(Icons.Filled.SkipNext, "Next video", onClick = onNext)
        }
        Slider(
            value = position.toFloat(),
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            onValueChange = { onScrub(it.toInt()) },
            onValueChangeFinished = onScrubFinished,
            enabled = ready,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Video position" },
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.35f)
            )
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${formatTime(position)} / ${formatTime(duration)}", color = Color.White,
                style = MaterialTheme.typography.labelMedium)
            Text(fileSize, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun PlayerButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: (() -> Unit)?) {
    IconButton(
        onClick = { onClick?.invoke() },
        enabled = enabled && onClick != null,
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.35f)
        )
    ) {
        Icon(icon, label, Modifier.size(30.dp))
    }
}

private fun formatFileSize(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    size < 1024 * 1024 * 1024 -> "${size / (1024 * 1024)} MB"
    else -> String.format("%.2f GB", size / (1024.0 * 1024.0 * 1024.0))
}

private fun formatTime(milliseconds: Int): String {
    val totalSeconds = milliseconds / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%d:%02d", minutes, seconds)
    }
}
