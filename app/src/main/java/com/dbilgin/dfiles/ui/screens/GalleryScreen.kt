package com.dbilgin.dfiles.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.components.SelectionActionBar
import com.dbilgin.dfiles.ui.components.OpenWithSheet
import com.dbilgin.dfiles.ui.viewmodel.RemoteAction
import com.dbilgin.dfiles.ui.viewmodel.RemoteFiles
import com.dbilgin.dfiles.data.storage.*
import com.dbilgin.dfiles.util.FileUtils
import com.dbilgin.dfiles.Picker
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.ui.viewmodel.GalleryFolder
import com.dbilgin.dfiles.ui.viewmodel.OperationResult
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    bottomBar: @Composable () -> Unit,
    viewModel: FileViewModel,
    onOpenImage: (images: List<String>, index: Int) -> Unit,
    onOpenVideo: (videos: List<String>, index: Int) -> Unit,
    picker: Picker? = null,
    embedded: Boolean = false
) {
    val context = LocalContext.current
    val galleryState by viewModel.galleryState.collectAsState()
    val operationResult by viewModel.operationResult.collectAsState()
    
    val sources by viewModel.gallerySources.collectAsState()
    val root = if (picker == null) galleryState.source else LOCAL_STORAGE
    val requested = sources.filter { (root == ALL_STORAGE && it.included) || root == it.root }
    LaunchedEffect(root, requested, galleryState.revision) {
        if (root != ALL_STORAGE && root != LOCAL_STORAGE && requested.isEmpty()) {
            viewModel.selectGallery(LOCAL_STORAGE)
        } else viewModel.scanGallery(root, requested)
    }

    var viewer by remember(root) { mutableStateOf<Pair<GalleryFolder, Int>?>(null) }
    var openWith by remember { mutableStateOf<FileItem?>(null) }
    val cached by viewModel.remote.ready.collectAsState()
    LaunchedEffect(cached) {
        cached?.let { result ->
            viewModel.remote.ready.value = null
            when (result.action) {
                RemoteAction.SHARE -> FileUtils.shareFiles(context, result.files)
                RemoteAction.CHOOSE_APP -> openWith = result.files.single()
                RemoteAction.OPEN -> {
                    val file = result.files.single()
                    if (file.isVideo) onOpenVideo(listOf(file.path), 0) else onOpenImage(listOf(file.path), 0)
                }
            }
        }
    }
    openWith?.let { OpenWithSheet(it) { openWith = null } }

    val images = remember(galleryState.imageFolders, picker) { galleryState.imageFolders.filteredFor(picker) }
    val videos = remember(galleryState.videoFolders, picker) { galleryState.videoFolders.filteredFor(picker) }
    val allowImages = picker?.types?.images != false
    val allowVideos = picker?.types?.videos != false
    val showVideos = !allowImages || (allowVideos && galleryState.selectedTab == 1)
    val folders = if (showVideos) videos else images

    fun openMedia(folder: GalleryFolder, item: FileItem) {
        val paths = folder.items.map { it.path }
        val index = paths.indexOf(item.path).coerceAtLeast(0)
        if (item.path.connectedRoot() != null) viewer = folder to index
        else if (item.isVideo) onOpenVideo(paths, index) else onOpenImage(paths, index)
    }

    if (picker != null) BackHandler { picker.cancel() }

    // Handle back button for selection mode
    BackHandler(enabled = galleryState.isSelectionMode) {
        viewModel.clearGallerySelection()
    }

    // Handle operation results
    LaunchedEffect(operationResult) {
        operationResult?.let { result ->
            when (result) {
                is OperationResult.Success -> {
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                }
                is OperationResult.Error -> {
                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                }
            }
            viewModel.clearOperationResult()
        }
    }

    Column(modifier = Modifier.fillMaxSize().then(
        if (viewer == null) Modifier else Modifier.clearAndSetSemantics {}
    )) {
        // Header (only if not embedded - embedded mode has its own header)
        if (!embedded) {
            TopAppBar(
                title = { Text("Gallery") }
            )
        }

        if (picker != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = picker.cancel) { Icon(Icons.Filled.Close, "Cancel") }
                val title = when {
                    !allowImages -> "Choose a video"
                    !allowVideos -> "Choose an image"
                    else -> "Choose an image or video"
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
        }

        if (picker == null) GalleryStorage(viewModel, galleryState, sources)
        if (allowImages && allowVideos) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // Share the existing tab row with the count instead of inserting a new header.
                if (galleryState.isSelectionMode) {
                    IconButton(onClick = viewModel::clearGallerySelection) {
                        Icon(Icons.Filled.Close, "Clear selection")
                    }
                    Text(
                        "${galleryState.selectedItems.size} selected",
                        modifier = Modifier.padding(end = 12.dp),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1
                    )
                }
                TabRow(
                    selectedTabIndex = galleryState.selectedTab,
                    modifier = Modifier.weight(1f)
                ) {
                    Tab(
                        selected = galleryState.selectedTab == 0,
                        onClick = { viewModel.setGalleryTab(0) },
                        text = {
                            val label = if (galleryState.isSelectionMode) "Images"
                                else "Images (${images.sumOf { it.items.size }})"
                            Text(label, maxLines = 1)
                        },
                        icon = { Icon(Icons.Filled.Image, null) }
                    )
                    Tab(
                        selected = galleryState.selectedTab == 1,
                        onClick = { viewModel.setGalleryTab(1) },
                        text = {
                            val label = if (galleryState.isSelectionMode) "Videos"
                                else "Videos (${videos.sumOf { it.items.size }})"
                            Text(label, maxLines = 1)
                        },
                        icon = { Icon(Icons.Filled.VideoLibrary, null) }
                    )
                }
            }
        }

        // Content
        Box(modifier = Modifier.weight(1f)) {
            when {
                galleryState.isLoading && folders.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("Scanning for media...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                folders.isEmpty() && galleryState.offline.isNotEmpty() -> {
                    EmptyState("No cached media to show", Icons.Default.CloudOff)
                }
                folders.isEmpty() -> {
                    if (showVideos) EmptyState("No videos found", Icons.Filled.VideoLibrary)
                    else EmptyState("No images found", Icons.Filled.Image)
                }
                else -> FolderList(
                    folders = folders,
                    remote = viewModel.remote,
                    online = galleryState.online,
                    selectedItems = galleryState.selectedItems,

                    onFolderToggle = { viewModel.toggleGalleryFolderExpanded(it) },
                    onItemClick = { folder, item ->
                        when {
                            picker != null -> picker.select(item.path, item.mimeType)
                            galleryState.isSelectionMode -> viewModel.toggleGalleryItemSelection(item.path)
                            else -> openMedia(folder, item)
                        }
                    },
                    onItemLongClick = { if (picker == null) viewModel.toggleGalleryItemSelection(it.path) },
                    showPlayIcon = showVideos
                )
            }
            if (galleryState.isLoading && folders.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        if (galleryState.isSelectionMode) {
            val items = viewModel.getSelectedGalleryItems()
            SelectionActionBar(
                items = items,
                onClear = viewModel::clearGallerySelection,
                onOpen = { item ->
                    val source = if (item.isVideo) videos else images
                    source.firstOrNull { item in it.items }?.let { openMedia(it, item) }
                },
                onRename = { item, name -> viewModel.rename(item, name, refreshGallery = true) },
                onCopy = {
                    viewModel.copyToClipboard(items)
                    viewModel.clearGallerySelection()
                },
                onCut = {
                    viewModel.cutToClipboard(items)
                    viewModel.clearGallerySelection()
                },
                onRemoteShare = { viewModel.remote.cache(items, RemoteAction.SHARE) },
                onRemoteOpenWith = { viewModel.remote.cache(items, RemoteAction.CHOOSE_APP) },
                onDelete = viewModel::deleteSelectedGalleryItems
            )
        } else {
            bottomBar()
        }
    }
    viewer?.let { (folder, index) ->
        ConnectedViewer(folder.items, index, viewModel.remote) { viewer = null }
    }
}

@Composable
private fun EmptyState(message: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FolderList(
    remote: RemoteFiles,
    online: Set<String>,
    folders: List<GalleryFolder>,
    selectedItems: Set<String>,
    onFolderToggle: (String) -> Unit,
    onItemClick: (GalleryFolder, FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    showPlayIcon: Boolean
) {
    // One lazy grid keeps a large album from composing every thumbnail at once.
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        folders.forEach { folder ->
            item(key = "header_${folder.path}", span = { GridItemSpan(maxLineSpan) }) {
                FolderHeader(folder) { onFolderToggle(folder.path) }
            }
            if (folder.isExpanded) items(folder.items, key = { it.path }) { item ->
                MediaGridItem(
                    remote, item, item.path.connectedRoot() in online,
                    isSelected = item.path in selectedItems,

                    onClick = { onItemClick(folder, item) },
                    onLongClick = { onItemLongClick(item) },
                    showPlayIcon = showPlayIcon
                )
            }
        }
    }
}

@Composable
private fun FolderHeader(
    folder: GalleryFolder,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        onClick = onToggle,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (folder.isExpanded) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight,
                "Toggle folder"
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    folder.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    if (folder.items.size == 1) "1 item" else "${folder.items.size} items",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridItem(
    remote: RemoteFiles,
    fileItem: FileItem,
    online: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    showPlayIcon: Boolean
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        if (fileItem.path.connectedRoot() != null) ConnectedThumbnail(remote, fileItem, online)
        else AsyncImage(
            model = File(fileItem.path),
            contentDescription = fileItem.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        // Selection overlay
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            )
            Icon(
                Icons.Filled.CheckCircle,
                "Selected",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(24.dp),
                tint = Color.White
            )
        }

        // Play icon for videos
        if (showPlayIcon && !isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.PlayCircle,
                    "Play",
                    modifier = Modifier.size(36.dp),
                    tint = Color.White
                )
            }
        }

        // File size label - using explicit white color
        if (!isSelected) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp),
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = fileItem.formattedSize,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

private fun List<GalleryFolder>.filteredFor(picker: Picker?): List<GalleryFolder> {
    if (picker == null) return this
    return mapNotNull { folder ->
        val items = folder.items.filter { it.path.connectedRoot() == null && picker.types.accepts(it.mimeType) }
        if (items.isEmpty()) null else folder.copy(items = items)
    }
}
