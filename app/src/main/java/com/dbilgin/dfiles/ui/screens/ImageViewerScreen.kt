package com.dbilgin.dfiles.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.components.OpenWithSheet
import com.dbilgin.dfiles.util.FileUtils
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ImageViewerScreen(
    images: List<String>,
    startIndex: Int,
    onNavigateBack: () -> Unit,
    onDelete: ((String) -> Unit)? = null,
    externalUri: Uri? = null
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0)),
        pageCount = { images.size }
    )
    
    var showControls by remember { mutableStateOf(true) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    
    val currentImage = images.getOrNull(pagerState.currentPage)
    val currentFile = currentImage?.let { File(it) }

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
        // Pager for swiping between images
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val imagePath = images[page]
            ZoomableImage(
                imagePath = imagePath,
                externalUri = externalUri,
                onTap = { showControls = !showControls }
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
                            text = "${pagerState.currentPage + 1} / ${images.size}",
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

            if (externalUri == null) Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                color = Color.Black.copy(alpha = 0.6f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text(
                        text = formatFileSize(currentFile.length()),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    // Delete confirmation dialog
    if (showDeleteDialog && currentImage != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            icon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete Image") },
            text = { Text("Are you sure you want to delete this image?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete?.invoke(currentImage)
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

private data class PhotoTransform(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    // All coordinates are in the stationary viewport. Keep the point between the
    // fingers fixed, then clamp against the fitted photo, excluding letterboxing.
    fun applyGesture(
        viewport: IntSize,
        aspect: Float,
        focus: Offset,
        pan: Offset,
        zoom: Float
    ): PhotoTransform {
        val next = (scale * zoom).coerceIn(1f, 5f)
        if (next == 1f) return PhotoTransform()
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        val pivot = focus - Offset(width / 2f, height / 2f)
        val moved = pivot + (offset - pivot) * (next / scale) + pan
        val maxX = ((minOf(width, height * aspect) * next - width) / 2f).coerceAtLeast(0f)
        val maxY = ((minOf(height, width / aspect) * next - height) / 2f).coerceAtLeast(0f)
        return PhotoTransform(next, Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY)))
    }
}

@Composable
internal fun ZoomableImage(
    imagePath: String,
    externalUri: Uri?,
    onTap: () -> Unit
) {
    var transform by remember(imagePath, externalUri) { mutableStateOf(PhotoTransform()) }
    var aspect by remember(imagePath, externalUri) { mutableFloatStateOf(0f) }
    val tap by rememberUpdatedState(onTap)
    var failed by remember(imagePath, externalUri) { mutableStateOf(false) }
    if (failed) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Unable to open this image", color = Color.White)
                TextButton(onClick = { failed = false }) { Text("Retry") }
            }
        }
        return
    }

    Box(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { transform = PhotoTransform() }
            .pointerInput(imagePath, externalUri) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var transforming = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val fingers = event.changes.filter { it.pressed }
                        // A single drag at fit belongs to the pager. Once a pinch
                        // starts, keep it through finger lifts, even back at 1x.
                        if (!transforming && aspect > 0f) {
                            transforming = fingers.size >= 2 || (transform.scale > 1f &&
                                fingers.size == 1 &&
                                (fingers.first().position - down.position).getDistance() > viewConfiguration.touchSlop)
                        }
                        if (transforming) {
                            if (fingers.any { it.previousPressed }) {
                                transform = transform.applyGesture(
                                    size, aspect, event.calculateCentroid(useCurrent = false),
                                    event.calculatePan(), event.calculateZoom()
                                )
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (fingers.isNotEmpty())
                }
            }
            .pointerInput(imagePath, externalUri) {
                detectTapGestures(
                    onTap = { tap() },
                    onDoubleTap = { point ->
                        if (aspect > 0f) {
                            transform = if (transform.scale > 1f) PhotoTransform()
                            else transform.applyGesture(size, aspect, point, Offset.Zero, 2.5f)
                        }
                    }
                )
            }
    ) {
        AsyncImage(
            model = externalUri ?: File(imagePath),
            onSuccess = { state ->
                val drawable = state.result.drawable
                if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                    aspect = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                }
            },
            onError = { failed = true },
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = transform.scale
                scaleY = transform.scale
                translationX = transform.offset.x
                translationY = transform.offset.y
            },
            contentScale = ContentScale.Fit
        )
    }
}

private fun formatFileSize(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    size < 1024 * 1024 * 1024 -> "${size / (1024 * 1024)} MB"
    else -> String.format("%.2f GB", size / (1024.0 * 1024.0 * 1024.0))
}
