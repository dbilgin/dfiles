package com.dbilgin.dfiles.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.model.SortOrder
import com.dbilgin.dfiles.data.model.SortType
import com.dbilgin.dfiles.data.repository.FileRepository
import com.dbilgin.dfiles.util.FileListPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import com.dbilgin.dfiles.data.sftp.*
import com.dbilgin.dfiles.data.storage.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.CompletableDeferred

enum class ClipboardOperation {
    COPY,
    MOVE
}

data class ClipboardState(
    val files: List<FileItem> = emptyList(),
    val operation: ClipboardOperation = ClipboardOperation.COPY,
    val sourcePath: String = ""
)

data class FileListState(
    val currentPath: String = "",
    val files: List<FileItem> = emptyList(),
    val revealIndex: Int? = null,
    val canCreate: Boolean = true,
    val isLoading: Boolean = false,
    val error: String? = null,
    val sortType: SortType = SortType.NAME,
    val sortOrder: SortOrder = SortOrder.ASCENDING,
    val showHidden: Boolean = false,
    val viewMode: ViewMode = ViewMode.LIST
)

enum class ViewMode {
    LIST,
    GRID
}

data class SelectionState(
    val isSelectionMode: Boolean = false,
    val selectedFiles: Set<String> = emptySet()
)

data class SearchState(
    val isSearching: Boolean = false,
    val query: String = "",
    val results: List<FileItem> = emptyList(),
    val isRecursive: Boolean = false
)

// New gallery state with folder grouping
data class GalleryFolder(
    val name: String,
    val path: String,
    val items: List<FileItem>,
    val isExpanded: Boolean = true
)

data class GalleryState(
    val source: String = LOCAL_STORAGE,
    val revision: Int = 0,
    val nextPage: (() -> Unit)? = null,
    val offline: Map<String, String> = emptyMap(),
    val online: Set<String> = emptySet(),
    val imageFolders: List<GalleryFolder> = emptyList(),
    val videoFolders: List<GalleryFolder> = emptyList(),
    val isLoading: Boolean = false,
    val selectedTab: Int = 0, // 0 = images, 1 = videos
    val selectedItems: Set<String> = emptySet(),
    val isSelectionMode: Boolean = false
)

class FileViewModel(application: Application) : AndroidViewModel(application) {
    
    private val repository = FileRepository(application.applicationContext)
    val remote = RemoteFiles(application, viewModelScope)
    private val preferences = FileListPreferences(application.applicationContext)
    
    // File list state - load initial values from preferences
    private val _fileListState = MutableStateFlow(FileListState().copy(
        sortType = parseSortType(preferences.getSortType()),
        sortOrder = parseSortOrder(preferences.getSortOrder()),
        showHidden = preferences.getShowHidden(),
        viewMode = parseViewMode(preferences.getViewMode())
    ))
    val fileListState: StateFlow<FileListState> = _fileListState.asStateFlow()
    
    // Selection state
    private val _selectionState = MutableStateFlow(SelectionState())
    val selectionState: StateFlow<SelectionState> = _selectionState.asStateFlow()
    
    // Clipboard state
    private val _clipboardState = MutableStateFlow(ClipboardState())
    val clipboardState: StateFlow<ClipboardState> = _clipboardState.asStateFlow()
    
    // Search state
    private val _searchState = MutableStateFlow(SearchState())
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()
    
    // Gallery state
    private val _galleryState = MutableStateFlow(GalleryState())
    val galleryState: StateFlow<GalleryState> = _galleryState.asStateFlow()
    
    // Storage info
    private val _storageVolumes = MutableStateFlow<List<FileRepository.StorageInfo>>(emptyList())
    val storageVolumes: StateFlow<List<FileRepository.StorageInfo>> = _storageVolumes.asStateFlow()
    
    // Quick access paths
    private val _quickAccessPaths = MutableStateFlow<Map<String, String>>(emptyMap())
    val quickAccessPaths: StateFlow<Map<String, String>> = _quickAccessPaths.asStateFlow()
    
    // Operation result
    private val _operationResult = MutableStateFlow<OperationResult?>(null)
    val operationResult: StateFlow<OperationResult?> = _operationResult.asStateFlow()

    init {
        loadStorageInfo()
    }

    private fun parseSortType(value: String): SortType =
        SortType.entries.find { it.name == value } ?: SortType.NAME

    private fun parseSortOrder(value: String): SortOrder =
        SortOrder.entries.find { it.name == value } ?: SortOrder.ASCENDING

    private fun parseViewMode(value: String): ViewMode =
        ViewMode.entries.find { it.name == value } ?: ViewMode.LIST

    fun loadStorageInfo() {
        viewModelScope.launch {
            _storageVolumes.value = repository.getStorageVolumes()
            _quickAccessPaths.value = repository.getQuickAccessPaths()
        }
    }

    private var loadingFiles: Job? = null

    fun loadFiles(path: String, selectPath: String? = null) {
        loadingFiles?.cancel()
        if (path != _fileListState.value.currentPath) stopSearch()
        clearSelection()
        loadingFiles = viewModelScope.launch {
            _fileListState.value = _fileListState.value.copy(
                currentPath = path,
                canCreate = !path.startsWith("saf://"),
                files = emptyList(),
                revealIndex = null,
                isLoading = true,
                error = null
            )
            
            try {
                val state = _fileListState.value
                var canCreate = true
                val files = if (path.connectedRoot() != null) withContext(Dispatchers.IO) {
                    val items = remote.volume(path).use {
                        if (path.startsWith("saf://")) canCreate = it.stat(path)?.canCreate == true
                        it.children(path)
                    }
                    repository.sorted(if (state.showHidden) items else items.filterNot { it.name.startsWith('.') },
                        state.sortType, state.sortOrder)
                } else repository.listFiles(
                    path = path,
                    sortType = _fileListState.value.sortType,
                    sortOrder = _fileListState.value.sortOrder,
                    showHidden = _fileListState.value.showHidden,
                    includePath = selectPath
                )
                val revealIndex = selectPath?.let { target ->
                    files.indexOfFirst { it.path == target && !it.isDirectory }.takeIf { it >= 0 }
                }
                _fileListState.value = _fileListState.value.copy(
                    files = files,
                    canCreate = canCreate,
                    isLoading = false,
                    revealIndex = revealIndex
                )
                if (selectPath != null) {
                    if (revealIndex != null) {
                        _selectionState.value = SelectionState(selectedFiles = setOf(selectPath), isSelectionMode = true)
                    } else {
                        _operationResult.value = OperationResult.Error("File is no longer available")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _fileListState.value = _fileListState.value.copy(
                    isLoading = false,
                    error = if (path.connectedRoot() != null) e.sftpMessage() else e.message ?: "Failed to load files"
                )
            }
        }
    }

    fun forgetLocation(server: Server) = forgetRoot(server.root)

    fun forgetRoot(root: String) {
        remote.library.choose(root, null)
        includeInGallery(root, false)
        if (clipboardState.value.files.any { it.path.connectedRoot() == root }) clearClipboard()
        if (fileListState.value.currentPath.connectedRoot() == root) loadFiles(getInternalStoragePath())
    }

    fun onFileRevealed() {
        _fileListState.value = _fileListState.value.copy(revealIndex = null)
    }

    fun refreshCurrentDirectory() {
        val currentPath = _fileListState.value.currentPath
        if (currentPath.isNotEmpty()) {
            loadFiles(currentPath)
        }
    }

    fun setSortType(sortType: SortType) {
        _fileListState.value = _fileListState.value.copy(sortType = sortType)
        preferences.setSortType(sortType.name)
        refreshCurrentDirectory()
    }

    fun setSortOrder(sortOrder: SortOrder) {
        _fileListState.value = _fileListState.value.copy(sortOrder = sortOrder)
        preferences.setSortOrder(sortOrder.name)
        refreshCurrentDirectory()
    }

    fun toggleSortOrder() {
        val newOrder = if (_fileListState.value.sortOrder == SortOrder.ASCENDING) {
            SortOrder.DESCENDING
        } else {
            SortOrder.ASCENDING
        }
        setSortOrder(newOrder)
    }

    fun setShowHidden(show: Boolean) {
        _fileListState.value = _fileListState.value.copy(showHidden = show)
        preferences.setShowHidden(show)
        refreshCurrentDirectory()
    }

    fun setViewMode(mode: ViewMode) {
        _fileListState.value = _fileListState.value.copy(viewMode = mode)
        preferences.setViewMode(mode.name)
    }

    // Selection operations
    fun toggleSelectionMode() {
        _selectionState.value = _selectionState.value.copy(
            isSelectionMode = !_selectionState.value.isSelectionMode,
            selectedFiles = emptySet()
        )
    }

    fun toggleFileSelection(path: String) {
        val currentSelection = _selectionState.value.selectedFiles.toMutableSet()
        if (currentSelection.contains(path)) {
            currentSelection.remove(path)
        } else {
            currentSelection.add(path)
        }
        _selectionState.value = _selectionState.value.copy(
            selectedFiles = currentSelection,
            isSelectionMode = currentSelection.isNotEmpty()
        )
    }

    private fun visibleFiles(): List<FileItem> {
        val search = _searchState.value
        return if (search.isSearching && search.query.isNotBlank()) search.results else _fileListState.value.files
    }

    fun selectAll() {
        val allPaths = visibleFiles().map { it.path }.toSet()
        _selectionState.value = _selectionState.value.copy(
            selectedFiles = allPaths,
            isSelectionMode = allPaths.isNotEmpty()
        )
    }

    fun clearSelection() {
        _selectionState.value = SelectionState()
    }

    fun getSelectedFileItems(): List<FileItem> {
        val paths = _selectionState.value.selectedFiles
        return visibleFiles().filter { it.path in paths }
    }

    // Clipboard operations
    fun copyToClipboard(files: List<FileItem>) {
        _clipboardState.value = ClipboardState(
            files = files,
            operation = ClipboardOperation.COPY,
            sourcePath = _fileListState.value.currentPath
        )
        clearSelection()
    }

    fun cutToClipboard(files: List<FileItem>) {
        _clipboardState.value = ClipboardState(
            files = files,
            operation = ClipboardOperation.MOVE,
            sourcePath = _fileListState.value.currentPath
        )
        clearSelection()
    }

    fun paste() {
        val clipboard = _clipboardState.value
        if (clipboard.files.isEmpty()) return
        
        val destinationPath = _fileListState.value.currentPath
        if (clipboard.files.any { it.path.connectedRoot() != null } || destinationPath.connectedRoot() != null) {
            remote.paste(clipboard, destinationPath) {
                clearClipboard()
                refreshCurrentDirectory()
                _operationResult.value = OperationResult.Success("Transfer complete")
            }
            return
        }
        
        viewModelScope.launch {
            _fileListState.value = _fileListState.value.copy(isLoading = true)
            
            val result = when (clipboard.operation) {
                ClipboardOperation.COPY -> {
                    repository.copy(
                        sources = clipboard.files.map { File(it.path) },
                        destinationPath = destinationPath
                    )
                }
                ClipboardOperation.MOVE -> {
                    repository.move(
                        sources = clipboard.files.map { File(it.path) },
                        destinationPath = destinationPath
                    )
                }
            }
            
            result.fold(
                onSuccess = { count ->
                    val operationName = if (clipboard.operation == ClipboardOperation.COPY) "Copied" else "Moved"
                    _operationResult.value = OperationResult.Success("$operationName $count item(s)")
                    if (clipboard.operation == ClipboardOperation.MOVE) {
                        clearClipboard()
                    }
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Operation failed")
                }
            )
            
            refreshCurrentDirectory()
        }
    }

    fun clearClipboard() {
        _clipboardState.value = ClipboardState()
    }

    fun hasClipboardContent(): Boolean = _clipboardState.value.files.isNotEmpty()

    // File operations
    fun createFolder(name: String) {
        val folder = fileListState.value.currentPath
        if (folder.connectedRoot() != null) return remote.create(folder, name, true, ::refreshCurrentDirectory)
        viewModelScope.launch {
            val result = repository.createFolder(_fileListState.value.currentPath, name)
            result.fold(
                onSuccess = {
                    _operationResult.value = OperationResult.Success("Folder created")
                    refreshCurrentDirectory()
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Failed to create folder")
                }
            )
        }
    }

    fun createFile(name: String) {
        val folder = fileListState.value.currentPath
        if (folder.connectedRoot() != null) return remote.create(folder, name, false, ::refreshCurrentDirectory)
        viewModelScope.launch {
            val result = repository.createFile(_fileListState.value.currentPath, name)
            result.fold(
                onSuccess = {
                    _operationResult.value = OperationResult.Success("File created")
                    refreshCurrentDirectory()
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Failed to create file")
                }
            )
        }
    }

    private fun refreshAfterItemChange(refreshGallery: Boolean, changed: List<FileItem> = emptyList()) {
        if (refreshGallery) {
            loadGallery()
            // Changing a photo must not sign in to an unrelated server open in Files.
            val filesRoot = fileListState.value.currentPath.connectedRoot()
            if (changed.none { it.path.connectedRoot() == filesRoot }) return
        }
        refreshCurrentDirectory()
        val currentSearch = _searchState.value
        if (currentSearch.isSearching && currentSearch.query.isNotBlank()) search(currentSearch.query)
    }

    fun rename(fileItem: FileItem, newName: String, refreshGallery: Boolean = false) {
        if (fileItem.path.connectedRoot() != null) return remote.rename(fileItem, newName) {
            if (!refreshGallery) stopSearch()
            refreshAfterItemChange(refreshGallery, listOf(fileItem))
        }
        viewModelScope.launch {
            val result = repository.rename(File(fileItem.path), newName)
            result.fold(
                onSuccess = {
                    _operationResult.value = OperationResult.Success("Renamed successfully")
                    refreshAfterItemChange(refreshGallery, listOf(fileItem))
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Failed to rename")
                }
            )
        }
    }

    fun deleteSelected() {
        val selectedItems = getSelectedFileItems()
        if (selectedItems.isEmpty()) return
        if (selectedItems.first().path.connectedRoot() != null) return remote.delete(selectedItems) {
            stopSearch()
            refreshCurrentDirectory()
        }
        
        viewModelScope.launch {
            _fileListState.value = _fileListState.value.copy(isLoading = true)
            
            val result = repository.delete(selectedItems.map { File(it.path) })
            result.fold(
                onSuccess = { count ->
                    _operationResult.value = OperationResult.Success("Deleted $count item(s)")
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Failed to delete")
                }
            )
            
            clearSelection()
            refreshAfterItemChange(refreshGallery = false)
        }
    }

    fun deleteFile(fileItem: FileItem) {
        viewModelScope.launch {
            val result = repository.delete(listOf(File(fileItem.path)))
            result.fold(
                onSuccess = {
                    _operationResult.value = OperationResult.Success("Deleted successfully")
                    refreshCurrentDirectory()
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Failed to delete")
                }
            )
        }
    }

    // Search operations
    fun startSearch() {
        _searchState.value = _searchState.value.copy(isSearching = true)
    }

    private var searching: Job? = null

    fun stopSearch() {
        searching?.cancel()
        _searchState.value = SearchState()
    }

    fun search(query: String) {
        searching?.cancel()
        _searchState.value = _searchState.value.copy(query = query)
        
        if (query.isBlank()) {
            _searchState.value = _searchState.value.copy(results = emptyList())
            return
        }
        
        val path = fileListState.value.currentPath
        if (path.connectedRoot() != null) {
            val results = fileListState.value.files.filter { it.name.contains(query, ignoreCase = true) }
            _searchState.value = _searchState.value.copy(results = results)
            return
        }
        searching = viewModelScope.launch {
            val results = repository.searchFiles(
                path = _fileListState.value.currentPath,
                query = query,
                recursive = _searchState.value.isRecursive
            )
            _searchState.value = _searchState.value.copy(results = results)
        }
    }

    fun setRecursiveSearch(recursive: Boolean) {
        _searchState.value = _searchState.value.copy(isRecursive = recursive)
        if (_searchState.value.query.isNotBlank()) {
            search(_searchState.value.query)
        }
    }

    // Gallery operations
    internal val gallerySources = combine(remote.trees.folders, remote.store.servers, remote.library.included,
        remote.library.folders) { folders, servers, included, choices ->
        fun location(root: String, title: String): GallerySource {
            val key = mediaKey(root)
            return GallerySource(root, title, root == LOCAL_STORAGE || key in included, choices[key])
        }
        listOf(location(LOCAL_STORAGE, "Internal Storage")) +
            folders.map { location(it.root, it.title) } + servers.map { location(it.root, it.name) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    internal fun chooseGalleryFolder(root: String, folder: String, open: Boolean = true) {
        val base = if (root == LOCAL_STORAGE) getInternalStoragePath() else root
        require(root != ALL_STORAGE && (folder == base || folder.startsWith("$base/")))
        remote.library.choose(root, folder)
        if (open) selectGallery(root)
        else {
            includeInGallery(root, true)
            val selected = galleryState.value.source
            if (selected == root || selected == ALL_STORAGE) selectGallery(selected)
        }
    }

    fun includeInGallery(root: String, enabled: Boolean) {
        remote.library.include(root, enabled)
        if (!enabled) when (galleryState.value.source) {
            root -> selectGallery(LOCAL_STORAGE)
            ALL_STORAGE -> selectGallery(ALL_STORAGE)
        }
    }

    fun selectGallery(root: String) {
        if (root != LOCAL_STORAGE && root != ALL_STORAGE) remote.library.include(root, true)
        val state = galleryState.value
        _galleryState.value = GalleryState(source = root, selectedTab = state.selectedTab,
            revision = state.revision + 1, isLoading = true)
    }

    fun loadGallery() {
        _galleryState.update { it.copy(revision = it.revision + 1) }
    }

    private data class Page(
        val root: String,
        val files: List<FileItem>,
        val replace: Boolean = false,
        val offline: Boolean = false,
        val cached: Boolean = false,
        val more: CompletableDeferred<Unit>? = null
    )

    // Each reader waits independently for the bottom of the visible grid. Cancel its wait when
    // switching locations, refreshing, or leaving Gallery. Never walk into a child directory.
    internal suspend fun scanGallery(source: String, sources: List<GallerySource>) {
        val listings = sources.associate { it.root to linkedMapOf<String, FileItem>() }
        val online = mutableSetOf<String>()
        val errors = mutableMapOf<String, String>()
        val names = sources.associate { it.root to it.title }
        val waiting = mutableMapOf<String, CompletableDeferred<Unit>>()
        val loading = names.keys.toMutableSet()
        suspend fun publish() {
            val folders = withContext(Dispatchers.Default) {
                val media = if (source == ALL_STORAGE) {
                    // A local folder can also have a tree grant, or several overlapping grants.
                    // Prefer the local entry when available. Never use document IDs for file access.
                    val local = getInternalStoragePath()
                    listings.values.flatMap { it.values }.distinctBy { item ->
                        if (!item.path.startsWith("saf://")) item.path
                        else {
                            val (authority, id) = TreePath.identity(item.path)
                            if (authority == "com.android.externalstorage.documents" && id.startsWith("primary:"))
                                local + "/" + id.removePrefix("primary:")
                            else authority to id
                        }
                    }
                } else listings.values.flatMap { it.values }
                // Keep earlier pages in place when a provider returns a newer file later.
                fun albums(video: Boolean): List<GalleryFolder> = media.filter { it.canPreviewVideo == video }
                    .groupBy { it.path.substringBeforeLast('/') }
                    .map { (path, items) ->
                        val root = path.connectedRoot()
                        val label = when {
                            root == null -> File(path).name.ifEmpty { "Root" }
                            root == path -> names[root].orEmpty()
                            root.startsWith("saf://") -> TreePath.name(path)
                            else -> path.substringAfterLast('/')
                        }
                        val name = if (source == ALL_STORAGE && root != null && path != root)
                            names[root] + " · " + label else label
                        GalleryFolder(name, path, items)
                    }
                albums(false) to albums(true)
            }
            val requests = waiting.values.filterNot { it.isCompleted }
            val more: (() -> Unit)? = if (requests.isEmpty()) null else ({
                requests.forEach { it.complete(Unit) }
            })
            _galleryState.update { current ->
                val collapsed = (current.imageFolders + current.videoFolders).filterNot { it.isExpanded }.map { it.path }.toSet()
                fun List<GalleryFolder>.restore() = map { if (it.path in collapsed) it.copy(isExpanded = false) else it }
                val selected = if (current.selectedItems.isEmpty()) emptySet() else
                    (folders.first + folders.second).asSequence().flatMap { it.items.asSequence() }
                        .map { it.path }.filter { it in current.selectedItems }.toSet()
                current.copy(imageFolders = folders.first.restore(), videoFolders = folders.second.restore(),
                    selectedItems = selected, isSelectionMode = selected.isNotEmpty(),
                    isLoading = loading.isNotEmpty(), nextPage = more, online = online.toSet(), offline = errors.toMap())
            }
        }

        _galleryState.update { it.copy(isLoading = sources.isNotEmpty(), offline = emptyMap(),
            online = emptySet(), nextPage = null) }
        if (sources.isEmpty()) {
            publish()
            return
        }
        channelFlow {
            for (location in sources) launch(Dispatchers.IO) {
                val root = location.root
                val folder = requireNotNull(location.folder)
                val library = remote.library
                val connected = root != LOCAL_STORAGE
                suspend fun show(page: Page) {
                    send(page)
                    page.more?.await()
                }
                if (connected) {
                    val first = library.cached(root)
                    if (first.isNotEmpty()) send(Page(root, first, replace = true, cached = true))
                }
                var number = 0
                try {
                    remote.volume(folder).use { volume ->
                        readGalleryPages(folder, volume) { items, more ->
                            ensureActive()
                            if (items.isEmpty()) number = 0
                            val page = Page(root, items, replace = number == 0,
                                more = if (more) CompletableDeferred() else null)
                            send(page)
                            if (connected) runCatching { library.savePage(root, folder, number, items, !more) }
                            number++
                            page.more?.await()
                        }
                    }
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    // Revert to read-only pages. A temporary outage never removes a location.
                    var index = 0
                    var cached = library.cached(root)
                    while (true) {
                        val following = if (cached.size == GALLERY_PAGE_SIZE) library.cached(root, index + 1)
                            else emptyList()
                        show(Page(root, cached, replace = index == 0, offline = true,
                            more = if (following.isNotEmpty()) CompletableDeferred() else null))
                        if (following.isEmpty()) break
                        index++
                        cached = following
                    }
                }
            }
        }.collect { page ->
            val root = page.root
            val listing = listings.getValue(root)
            if (page.replace) listing.clear()
            for (file in page.files) listing[file.path] = file
            if (!page.cached) {
                loading.remove(root)
                if (page.more != null) waiting[root] = page.more else waiting.remove(root)
                if (page.offline) {
                    online.remove(root)
                    val account = remote.store.server(root)
                    val message = if (account != null && remote.store.credentials(account) == null)
                        "Sign-in required" else "Offline or unavailable"
                    errors[root] = names[root] + " · " + message
                } else online.add(root)
            }
            publish()
        }
    }

    fun setGalleryTab(tab: Int) {
        _galleryState.value = _galleryState.value.copy(selectedTab = tab)
    }

    fun toggleGalleryFolderExpanded(folderPath: String) {
        val state = _galleryState.value
        val updatedImageFolders = state.imageFolders.map { folder ->
            if (folder.path == folderPath) folder.copy(isExpanded = !folder.isExpanded)
            else folder
        }
        val updatedVideoFolders = state.videoFolders.map { folder ->
            if (folder.path == folderPath) folder.copy(isExpanded = !folder.isExpanded)
            else folder
        }
        _galleryState.value = state.copy(
            imageFolders = updatedImageFolders,
            videoFolders = updatedVideoFolders
        )
    }

    // Gallery selection
    fun toggleGalleryItemSelection(path: String) {
        val currentSelection = _galleryState.value.selectedItems.toMutableSet()
        if (currentSelection.contains(path)) {
            currentSelection.remove(path)
        } else {
            currentSelection.add(path)
        }
        _galleryState.value = _galleryState.value.copy(
            selectedItems = currentSelection,
            isSelectionMode = currentSelection.isNotEmpty()
        )
    }

    fun clearGallerySelection() {
        _galleryState.value = _galleryState.value.copy(
            selectedItems = emptySet(),
            isSelectionMode = false
        )
    }

    fun getSelectedGalleryItems(): List<FileItem> {
        val selectedPaths = _galleryState.value.selectedItems
        val allItems = mutableListOf<FileItem>()
        _galleryState.value.imageFolders.forEach { allItems.addAll(it.items) }
        _galleryState.value.videoFolders.forEach { allItems.addAll(it.items) }
        return allItems.filter { selectedPaths.contains(it.path) }
    }

    fun deleteSelectedGalleryItems() {
        val selectedItems = getSelectedGalleryItems()
        if (selectedItems.isEmpty()) return
        if (selectedItems.any { it.path.connectedRoot() != null }) return remote.delete(selectedItems) {
            clearGallerySelection()
            refreshAfterItemChange(refreshGallery = true, changed = selectedItems)
        }
        
        viewModelScope.launch {
            val result = repository.delete(selectedItems.map { File(it.path) })
            result.fold(
                onSuccess = { count ->
                    _operationResult.value = OperationResult.Success("Deleted $count item(s)")
                    clearGallerySelection()
                    refreshAfterItemChange(refreshGallery = true, changed = selectedItems)
                },
                onFailure = { error ->
                    _operationResult.value = OperationResult.Error(error.message ?: "Failed to delete")
                }
            )
        }
    }

    // Utility
    fun getParentPath(): String? {
        val path = fileListState.value.currentPath
        if (path.connectedRoot() != null) return if (path == path.connectedRoot()) getInternalStoragePath() else path.substringBeforeLast('/')
        return repository.getParentPath(path)
    }

    fun isRootPath(): Boolean {
        val path = fileListState.value.currentPath
        return path.connectedRoot() == null && repository.isRootPath(path)
    }

    fun getInternalStoragePath(): String = repository.getInternalStoragePath()

    fun clearOperationResult() {
        _operationResult.value = null
    }

    fun getFileDetails(path: String): FileItem? = repository.getFileDetails(path)
}

sealed class OperationResult {
    data class Success(val message: String) : OperationResult()
    data class Error(val message: String) : OperationResult()
}
