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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    val requested = sources.filter { it.folder != null &&
        ((root == ALL_STORAGE && it.included) || root == it.root) }
    var choose by rememberSaveable { mutableStateOf(false) }
    if (choose) GalleryStorageDialog(viewModel, sources, root, picker != null) { choose = false }
    // A provider can update its display name asynchronously. Keep the active listing.
    val locations = requested.map { it.root to it.folder }
    LaunchedEffect(root, locations, galleryState.revision) {
        viewModel.scanGallery(root, requested)
    }

    var viewer by remember(root, locations) { mutableStateOf<Pair<GalleryFolder, Int>?>(null) }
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
        val paths = folder.visibleItems.map { it.path }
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

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!galleryState.isSelectionMode) {
                IconButton(onClick = { choose = true }) {
                    Icon(Icons.Default.Storage, "Select gallery storage")
                }
            }
            if (allowImages && allowVideos) {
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
                val showCounts = !galleryState.isSelectionMode && requested.isNotEmpty()
                val counting = galleryState.isLoading || requested.any {
                    it.root !in galleryState.online && it.root !in galleryState.offline
                }
                TabRow(
                    selectedTabIndex = galleryState.selectedTab,
                    modifier = Modifier.weight(1f)
                ) {
                    GalleryMediaTab(
                        selected = galleryState.selectedTab == 0,
                        onClick = { viewModel.setGalleryTab(0) },
                        icon = Icons.Filled.Image
                    ) {
                        MediaTabLabel("Images", images, showCounts, counting, galleryState.offline.isNotEmpty())
                    }
                    GalleryMediaTab(
                        selected = galleryState.selectedTab == 1,
                        onClick = { viewModel.setGalleryTab(1) },
                        icon = Icons.Filled.VideoLibrary
                    ) {
                        MediaTabLabel("Videos", videos, showCounts, counting, galleryState.offline.isNotEmpty())
                    }
                }
            } else Spacer(Modifier.weight(1f))
            if (!galleryState.isSelectionMode) {
                IconButton(onClick = viewModel::loadGallery,
                    enabled = requested.isNotEmpty() && !galleryState.isLoading) {
                    Icon(Icons.Default.Refresh, "Refresh gallery")
                }
            }
        }
        GalleryOffline(viewModel, galleryState)

        // Content
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                requested.isEmpty() -> {
                    Column(Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.FolderOpen, null, Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(16.dp))
                        Text("Choose a folder for Gallery", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { choose = true }) { Text("Choose folder") }
                    }
                }
                galleryState.isLoading && folders.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(16.dp))
                        Text("Loading folder…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                folders.isEmpty() && galleryState.offline.isNotEmpty() -> {
                    EmptyState("No cached media to show", Icons.Default.CloudOff)
                }
                folders.isEmpty() -> {
                    if (showVideos) EmptyState("No videos found", Icons.Filled.VideoLibrary)
                    else EmptyState("No images found", Icons.Filled.Image)
                }
                else -> key(root, locations, showVideos) {
                    FolderList(
                        more = { viewModel.revealGalleryPage(it, showVideos) },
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
            }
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
private fun CountProgress(label: String) {
    CircularProgressIndicator(
        modifier = Modifier.size(14.dp).semantics { contentDescription = label },
        strokeWidth = 2.dp
    )
}

// The standard icon/text Tab reserves 16 dp on each side of the text. Use the
// full slot for larger totals, and allow wrapping with larger system fonts.
@Composable
internal fun GalleryMediaTab(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: @Composable () -> Unit
) {
    Tab(selected = selected, onClick = onClick, modifier = Modifier.heightIn(min = 72.dp)) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.height(6.dp))
        label()
    }
}

@Composable
internal fun MediaTabLabel(
    title: String, folders: List<GalleryFolder>, showCounts: Boolean, counting: Boolean, offline: Boolean
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val label = if (!showCounts || counting || offline) title
            else "$title (${folders.sumOf { it.items.size }})"
        Text(label, modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
            maxLines = 2, textAlign = TextAlign.Center)
        if (showCounts && counting) CountProgress("Counting $title")
    }
}

@Composable
private fun FolderList(
    more: (String) -> Unit,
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
            if (folder.isExpanded) items(folder.visibleItems, key = { it.path }) { item ->
                MediaGridItem(
                    remote, item, item.path.connectedRoot() in online,
                    isSelected = item.path in selectedItems,
                    onClick = { onItemClick(folder, item) },
                    onLongClick = { onItemLongClick(item) },
                    showPlayIcon = showPlayIcon
                )
            }
            if (folder.isExpanded && folder.hasMore) {
                item(key = "more_${folder.path}", span = { GridItemSpan(maxLineSpan) }) {
                    // Compose requests this marker as the grid reaches this album's next page.
                    LaunchedEffect(folder.limit) { more(folder.path) }
                    Spacer(Modifier.height(1.dp))
                }
            }
        }
    }
}

@Composable
internal fun FolderHeader(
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
                Box(Modifier.heightIn(min = 16.dp), contentAlignment = Alignment.CenterStart) {
                    if (folder.counting) CountProgress("Counting ${folder.name}")
                    else Text(
                        when (val total = folder.total) {
                            null -> "${folder.items.size} cached"
                            1 -> "1 item"
                            else -> "$total items"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
