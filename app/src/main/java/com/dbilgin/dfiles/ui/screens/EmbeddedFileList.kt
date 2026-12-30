package com.dbilgin.dfiles.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.components.*
import com.dbilgin.dfiles.Picker
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.ui.viewmodel.OperationResult
import com.dbilgin.dfiles.ui.viewmodel.ViewMode
import com.dbilgin.dfiles.util.FileAppDefaults
import com.dbilgin.dfiles.util.FileUtils
import java.io.File
import com.dbilgin.dfiles.data.storage.connectedRoot
import com.dbilgin.dfiles.data.storage.TreePath
import com.dbilgin.dfiles.ui.viewmodel.RemoteAction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmbeddedFileList(
    bottomBar: @Composable () -> Unit,
    viewModel: FileViewModel,
    onNavigateToFolder: (String) -> Unit,
    onOpenImage: (images: List<String>, index: Int) -> Unit,
    onOpenVideo: (videos: List<String>, index: Int) -> Unit,
    picker: Picker? = null
) {
    val context = LocalContext.current
    val fileListState by viewModel.fileListState.collectAsState()
    val selectionState by viewModel.selectionState.collectAsState()
    val clipboardState by viewModel.clipboardState.collectAsState()
    val searchState by viewModel.searchState.collectAsState()
    val operationResult by viewModel.operationResult.collectAsState()
    
    // Dialog states
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var suggestedApps by remember { mutableStateOf<FileItem?>(null) }

    var openWith by remember { mutableStateOf<FileItem?>(null) }
    val cached by viewModel.remote.ready.collectAsState()

    fun openItem(item: FileItem) {
        if (item.path.connectedRoot() != null && !item.isDirectory) {
            viewModel.remote.cache(listOf(item), RemoteAction.OPEN)
            return
        }
        handleFileOpen(item, viewModel, context, onOpenImage, onOpenVideo, picker) {
            suggestedApps = it
        }
    }

    LaunchedEffect(cached) {
        cached?.let { result ->
            viewModel.remote.ready.value = null
            when (result.action) {
                RemoteAction.OPEN -> openItem(result.files.single())
                RemoteAction.CHOOSE_APP -> openWith = result.files.single()
                RemoteAction.SHARE -> FileUtils.shareFiles(context, result.files)
            }
        }
    }

    fun onItemClick(item: FileItem) {
        if (selectionState.isSelectionMode) viewModel.toggleFileSelection(item.path)
        else openItem(item)
    }

    // Handle system back button
    val backHandlerEnabled = selectionState.isSelectionMode || searchState.isSearching ||
        !viewModel.isRootPath() || picker != null
    BackHandler(enabled = backHandlerEnabled) {
        when {
            selectionState.isSelectionMode -> viewModel.clearSelection()
            searchState.isSearching -> viewModel.stopSearch()
            !viewModel.isRootPath() -> {
                val parentPath = viewModel.getParentPath()
                if (parentPath != null) {
                    viewModel.loadFiles(parentPath)
                }
            }
            picker != null -> picker.cancel()
        }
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

    val candidates = if (searchState.isSearching && searchState.query.isNotBlank()) {
        searchState.results
    } else {
        fileListState.files
    }

    val displayedFiles = remember(candidates, picker) {
        if (picker == null) candidates else candidates.filter { it.isDirectory || picker.types.accepts(it.mimeType) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search bar or breadcrumb/actions
        if (searchState.isSearching) {
            SearchBarCompact(
                enabled = !selectionState.isSelectionMode,
                query = searchState.query,
                onQueryChange = { viewModel.search(it) },
                onClose = { viewModel.stopSearch() },
                isRecursive = searchState.isRecursive,
                local = fileListState.currentPath.connectedRoot() == null,
                onToggleRecursive = { viewModel.setRecursiveSearch(!searchState.isRecursive) }
            )
        } else {
            // Breadcrumb and actions row
            BreadcrumbRow(
                picking = picker != null,
                viewModel = viewModel,
                viewMode = fileListState.viewMode,
                showHidden = fileListState.showHidden,
                hasClipboard = clipboardState.files.isNotEmpty(),
                onToggleViewMode = {
                    viewModel.setViewMode(
                        if (fileListState.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                    )
                },
                onToggleHidden = { viewModel.setShowHidden(!fileListState.showHidden) },
                onShowSort = { showSortDialog = true },
                onCreateFolder = { showNewFolderDialog = true },
                onCreateFile = { showNewFileDialog = true },
                onPaste = { viewModel.paste() }
            )
        }

        // File list content
        // Fill width so center alignment is truly centered (weight alone can wrap width).
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                fileListState.isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                fileListState.error != null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Filled.Error, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(16.dp))
                        Text(fileListState.error ?: "Unknown error", color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { viewModel.refreshCurrentDirectory() }) { Text("Retry") }
                    }
                }
                displayedFiles.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Filled.FolderOff, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (searchState.isSearching) "No results found" else "This folder is empty",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    // A fast reload can finish before Compose observes the loading screen.
                    // Consume the explicit reveal request even if the existing list was reused.
                    val revealIndex = fileListState.revealIndex
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = revealIndex ?: 0)
                    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = revealIndex ?: 0)
                    val listMode = fileListState.viewMode == ViewMode.LIST
                    LaunchedEffect(revealIndex, listMode) {
                        if (revealIndex != null) {
                            if (listMode) listState.scrollToItem(revealIndex)
                            else gridState.scrollToItem(revealIndex)
                            viewModel.onFileRevealed()
                        }
                    }
                    if (listMode) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(displayedFiles, key = { it.path }) { fileItem ->
                                FileItemRow(
                                    fileItem = fileItem,
                                    isSelected = selectionState.selectedFiles.contains(fileItem.path),
                                    isSelectionMode = selectionState.isSelectionMode,
                                    onClick = {
                                        onItemClick(fileItem)
                                    },
                                    onLongClick = {
                                        if (picker == null) viewModel.toggleFileSelection(fileItem.path)
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(100.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(displayedFiles, key = { it.path }) { fileItem ->
                                FileItemGrid(
                                    fileItem = fileItem,
                                    isSelected = selectionState.selectedFiles.contains(fileItem.path),
                                    isSelectionMode = selectionState.isSelectionMode,
                                    onClick = {
                                        onItemClick(fileItem)
                                    },
                                    onLongClick = {
                                        if (picker == null) viewModel.toggleFileSelection(fileItem.path)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Clipboard indicator
            if (clipboardState.files.isNotEmpty() && !selectionState.isSelectionMode) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (clipboardState.operation == com.dbilgin.dfiles.ui.viewmodel.ClipboardOperation.COPY)
                                Icons.Filled.ContentCopy else Icons.Filled.ContentCut,
                            null, Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("${clipboardState.files.size} item(s)", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { viewModel.clearClipboard() }) { Text("Clear") }
                    }
                }
            }
        }

        if (selectionState.isSelectionMode) {
            val items = viewModel.getSelectedFileItems()
            SelectionActionBar(
                items = items,
                onClear = viewModel::clearSelection,
                onOpen = ::openItem,
                onRemoteShare = { viewModel.remote.cache(items, RemoteAction.SHARE) },
                onRemoteOpenWith = { viewModel.remote.cache(items, RemoteAction.CHOOSE_APP) },
                onRename = { item, name -> viewModel.rename(item, name) },
                onCopy = { viewModel.copyToClipboard(items) },
                onCut = { viewModel.cutToClipboard(items) },
                onDelete = viewModel::deleteSelected
            )
        } else {
            bottomBar()
        }
    }

    // Dialogs
    if (showNewFolderDialog) {
        NewFolderDialog(
            onDismiss = { showNewFolderDialog = false },
            onCreate = { viewModel.createFolder(it) }
        )
    }

    if (showNewFileDialog) {
        NewFileDialog(
            onDismiss = { showNewFileDialog = false },
            onCreate = { viewModel.createFile(it) }
        )
    }

    if (showSortDialog) {
        SortDialog(
            currentSortType = fileListState.sortType,
            currentSortOrder = fileListState.sortOrder,
            onDismiss = { showSortDialog = false },
            onSortTypeSelected = { viewModel.setSortType(it) },
            onSortOrderSelected = { viewModel.setSortOrder(it) }
        )
    }

    openWith?.let { OpenWithSheet(it) { openWith = null } }
    suggestedApps?.let { SuggestedAppsSheet(it) { suggestedApps = null } }
}

private fun handleFileOpen(
    fileItem: FileItem,
    viewModel: FileViewModel,
    context: android.content.Context,
    onOpenImage: (images: List<String>, index: Int) -> Unit,
    onOpenVideo: (videos: List<String>, index: Int) -> Unit,
    picker: Picker?,
    onSuggestApps: (FileItem) -> Unit
) {
    if (picker != null && !fileItem.isDirectory) {
        picker.select(fileItem.path, fileItem.mimeType)
        return
    }
    when {
        fileItem.isDirectory -> {
            viewModel.loadFiles(fileItem.path)
        }
        // An explicit choice in Open with takes precedence over a built-in viewer in Files.
        (fileItem.canPreviewImage || fileItem.canPreviewVideo || fileItem.isApk) &&
            FileAppDefaults(context).get(FileAppDefaults.key(fileItem.name, fileItem.mimeType)) != null -> {
            onSuggestApps(fileItem)
        }
        fileItem.canPreviewImage -> {
            val parentFile = File(fileItem.path).parentFile
            val imagesInFolder = parentFile?.listFiles()
                ?.filter { it.isFile && FileItem.fromFile(it).canPreviewImage }
                ?.sortedBy { it.name }
                ?.map { it.absolutePath }
                ?.takeIf { fileItem.path in it }
                ?: listOf(fileItem.path)
            val index = imagesInFolder.indexOf(fileItem.path).coerceAtLeast(0)
            onOpenImage(imagesInFolder, index)
        }
        fileItem.canPreviewVideo -> {
            // Get all videos in the same folder for swiping
            val parentFile = File(fileItem.path).parentFile
            val videosInFolder = parentFile?.listFiles()
                ?.filter { it.isFile && FileItem.fromFile(it).canPreviewVideo }
                ?.sortedBy { it.name }
                ?.map { it.absolutePath }
                ?.takeIf { fileItem.path in it }
                ?: listOf(fileItem.path)
            val index = videosInFolder.indexOf(fileItem.path).coerceAtLeast(0)
            onOpenVideo(videosInFolder, index)
        }
        fileItem.isApk -> {
            FileUtils.installApk(context, File(fileItem.path))
        }
        else -> {
            onSuggestApps(fileItem)
        }
    }
}

@Composable
private fun BreadcrumbRow(
    picking: Boolean,
    viewModel: FileViewModel,
    viewMode: ViewMode,
    showHidden: Boolean,
    hasClipboard: Boolean,
    onToggleViewMode: () -> Unit,
    onToggleHidden: () -> Unit,
    onShowSort: () -> Unit,
    onCreateFolder: () -> Unit,
    onCreateFile: () -> Unit,
    onPaste: () -> Unit
) {
    val fileListState by viewModel.fileListState.collectAsState()
    var showMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Breadcrumb
        BreadcrumbNavigation(
            currentPath = fileListState.currentPath,
            rootPath = fileListState.currentPath.connectedRoot() ?: viewModel.getInternalStoragePath(),
            onNavigateToPath = { viewModel.loadFiles(it) },
            modifier = Modifier.weight(1f)
        )

        IconButton(onClick = onToggleViewMode) {
            Icon(
                if (viewMode == ViewMode.LIST) Icons.Filled.GridView else Icons.Filled.ViewList,
                "Toggle view"
            )
        }

        if (!picking) Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(Icons.Filled.MoreVert, "More options")
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                if (fileListState.currentPath.connectedRoot() != null) DropdownMenuItem(
                    text = { Text("Refresh") }, leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                    onClick = { showMenu = false; viewModel.refreshCurrentDirectory() }
                )
                if (fileListState.canCreate) DropdownMenuItem(
                    text = { Text("New folder") },
                    leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                    onClick = { showMenu = false; onCreateFolder() }
                )
                if (fileListState.canCreate) DropdownMenuItem(
                    text = { Text("New file") },
                    leadingIcon = { Icon(Icons.Filled.NoteAdd, null) },
                    onClick = { showMenu = false; onCreateFile() }
                )
                if (hasClipboard && fileListState.canCreate) {
                    DropdownMenuItem(
                        text = { Text("Paste") },
                        leadingIcon = { Icon(Icons.Filled.ContentPaste, null) },
                        onClick = { showMenu = false; onPaste() }
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Sort") },
                    leadingIcon = { Icon(Icons.Filled.Sort, null) },
                    onClick = { showMenu = false; onShowSort() }
                )
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Show hidden")
                            Spacer(Modifier.weight(1f))
                            Checkbox(checked = showHidden, onCheckedChange = null)
                        }
                    },
                    onClick = { onToggleHidden() }
                )
            }
        }
    }
}

@Composable
private fun SearchBarCompact(
    enabled: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    isRecursive: Boolean,
    local: Boolean,
    onToggleRecursive: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(enabled = enabled, onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, "Close search")
            }
            OutlinedTextField(
                enabled = enabled,
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Search...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            if (query.isNotEmpty()) {
                IconButton(enabled = enabled, onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, "Clear")
                }
            }
        }
        if (local) Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(enabled = enabled, checked = isRecursive, onCheckedChange = { onToggleRecursive() })
            Text("Search in subfolders", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun BreadcrumbNavigation(
    currentPath: String,
    rootPath: String,
    onNavigateToPath: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val segments = remember(currentPath, rootPath) {
        if (rootPath.connectedRoot() != null) {
            val names = currentPath.removePrefix(rootPath).split('/').filter { it.isNotEmpty() }
            names.runningFold("Home" to rootPath) { previous, segment ->
                val label = if (rootPath.startsWith("saf://")) TreePath.name(segment) else segment
                label to (previous.second + "/" + segment)
            }
        } else FileUtils.getPathSegments(currentPath, rootPath)
    }

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        segments.forEachIndexed { index, (name, path) ->
            TextButton(
                onClick = { onNavigateToPath(path) },
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (index == segments.lastIndex) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (index < segments.lastIndex) {
                Icon(Icons.Filled.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
