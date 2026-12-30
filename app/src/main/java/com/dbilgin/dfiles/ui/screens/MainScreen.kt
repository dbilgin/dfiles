package com.dbilgin.dfiles.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.dbilgin.dfiles.data.sftp.Server
import com.dbilgin.dfiles.data.storage.ConnectedFolder
import com.dbilgin.dfiles.data.storage.StorageApp
import com.dbilgin.dfiles.data.storage.connectedRoot
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.Picker
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel

enum class MainTab {
    FILES, GALLERY, SETTINGS
}

@Composable
fun MainScreen(
    viewModel: FileViewModel,
    initialTab: MainTab = MainTab.FILES,
    onNavigateToFolder: (String) -> Unit,
    onOpenImage: (images: List<String>, index: Int) -> Unit,
    onOpenVideo: (videos: List<String>, index: Int) -> Unit,
    onTabSelected: (MainTab) -> Unit,
    picker: Picker? = null
) {
    // Use initialTab as key to ensure tab resets when route changes
    var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    val storageVolumes by viewModel.storageVolumes.collectAsState()
    
    val fileListState by viewModel.fileListState.collectAsState()
    
    fun selectTab(tab: MainTab) {
        selectedTab = tab
        if (picker == null && tab != MainTab.SETTINGS) onTabSelected(tab)
    }

    LaunchedEffect(Unit) {
        if (fileListState.currentPath.isEmpty()) {
            viewModel.loadFiles(viewModel.getInternalStoragePath())
        }
    }

    // Each tab swaps navigation and actions in the same slot. A separate Scaffold
    // inset update would briefly grow the list and shift the last visible rows.
    val navigation: @Composable () -> Unit = {
        if (picker == null || picker.types.images || picker.types.videos) {
            NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
                NavigationBarItem(
                    icon = { Icon(Icons.Filled.Folder, contentDescription = "Files") },
                    label = { Text("Files") },
                    selected = selectedTab == MainTab.FILES,
                    onClick = { selectTab(MainTab.FILES) }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Filled.Photo, contentDescription = "Gallery") },
                    label = { Text("Gallery") },
                    selected = selectedTab == MainTab.GALLERY,
                    onClick = { selectTab(MainTab.GALLERY) }
                )
                if (picker == null) NavigationBarItem(
                    icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                    selected = selectedTab == MainTab.SETTINGS,
                    onClick = { selectedTab = MainTab.SETTINGS }
                )
            }
        }
    }

    var editing by remember { mutableStateOf(false) }
    var existing by remember { mutableStateOf<Server?>(null) }
    fun edit(server: Server?) {
        existing = server
        editing = true
    }
    val openFolder: (ConnectedFolder) -> Unit = {
        selectTab(MainTab.FILES)
        viewModel.loadFiles(it.root)
    }
    val connect = rememberFolderPicker(viewModel, openFolder)
    TransferDialog(viewModel) {
        if (selectedTab == MainTab.GALLERY) viewModel.loadGallery()
        else viewModel.refreshCurrentDirectory()
    }
    if (editing) ServerEditor(existing, viewModel, { editing = false }) {
        editing = false
        selectTab(MainTab.FILES)
        viewModel.loadFiles(it.root)
    }

    VerificationDialog(viewModel)

    Box(Modifier.fillMaxSize().navigationBarsPadding()) {
        when (selectedTab) {
            MainTab.FILES -> FilesTabContent(
                viewModel = viewModel,
                storageVolumes = storageVolumes,
                edit = ::edit,
                connect = connect,
                onNavigateToFolder = onNavigateToFolder,
                onOpenImage = onOpenImage,
                onOpenVideo = onOpenVideo,
                picker = picker,
                bottomBar = navigation
            )
            MainTab.GALLERY -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                GalleryScreen(
                    embedded = true,
                    picker = picker,
                    viewModel = viewModel,
                    onOpenImage = onOpenImage,
                    onOpenVideo = onOpenVideo,
                    bottomBar = navigation
                )
            }
            MainTab.SETTINGS -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.weight(1f)) { SettingsScreen(viewModel, ::edit, connect, openFolder) }
                navigation()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesTabContent(
    connect: (StorageApp?) -> Unit,
    edit: (Server?) -> Unit,
    bottomBar: @Composable () -> Unit,
    viewModel: FileViewModel,
    storageVolumes: List<com.dbilgin.dfiles.data.repository.FileRepository.StorageInfo>,
    onNavigateToFolder: (String) -> Unit,
    onOpenImage: (images: List<String>, index: Int) -> Unit,
    onOpenVideo: (videos: List<String>, index: Int) -> Unit,
    picker: Picker? = null
) {
    val fileListState by viewModel.fileListState.collectAsState()

    val folders by viewModel.remote.trees.folders.collectAsState()
    val selection by viewModel.selectionState.collectAsState()
    var showStorageSelector by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                if (selection.isSelectionMode) {
                    IconButton(onClick = viewModel::clearSelection) {
                        Icon(Icons.Filled.Close, "Clear selection")
                    }
                } else if (picker != null) {
                    IconButton(onClick = picker.cancel) {
                        Icon(Icons.Filled.Close, "Cancel")
                    }
                }
            },
            title = {
                val currentVolume = storageVolumes.find { fileListState.currentPath.startsWith(it.path) }
                val title = when {
                    selection.isSelectionMode -> "${selection.selectedFiles.size} selected"
                    picker != null -> "Choose a file"
                    else -> folders.find { it.root == fileListState.currentPath.connectedRoot() }?.title
                        ?: viewModel.remote.store.server(fileListState.currentPath)?.name ?: currentVolume?.name ?: "Files"
                }
                Text(title, maxLines = 1)
            },
            actions = {
                if (selection.isSelectionMode) {
                    IconButton(onClick = viewModel::selectAll) {
                        Icon(Icons.Filled.SelectAll, "Select all")
                    }
                } else {
                    if (picker == null || storageVolumes.size > 1) {
                        IconButton(onClick = { showStorageSelector = true }) {
                            Icon(Icons.Filled.Storage, "Select storage")
                        }
                    }
                    IconButton(onClick = viewModel::startSearch) {
                        Icon(Icons.Filled.Search, "Search")
                    }
                }
            }
        )

        // Embedded file list
        EmbeddedFileList(
            bottomBar = bottomBar,
            viewModel = viewModel,
            onNavigateToFolder = onNavigateToFolder,
            onOpenImage = onOpenImage,
            onOpenVideo = onOpenVideo,
            picker = picker
        )
    }

    // Storage selector dropdown
    if (showStorageSelector) {
        AlertDialog(
            onDismissRequest = { showStorageSelector = false },
            title = { Text("Select Storage") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    storageVolumes.forEach { volume ->
                        ListItem(
                            headlineContent = { Text(volume.name) },
                            supportingContent = { Text("${volume.formattedFree} free") },
                            leadingContent = {
                                Icon(
                                    if (volume.name.contains("SD", ignoreCase = true)) 
                                        Icons.Filled.SdCard 
                                    else 
                                        Icons.Filled.PhoneAndroid,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier.clickable {
                                viewModel.loadFiles(volume.path)
                                showStorageSelector = false
                            }
                        )
                    }
                    if (picker == null) {
                        HorizontalDivider()
                        ConnectedStorage(viewModel, { app ->
                            showStorageSelector = false
                            connect(app)
                        }, manage = false) { folder ->
                            showStorageSelector = false
                            viewModel.loadFiles(folder.root)
                        }
                        HorizontalDivider()
                        ServerList(viewModel, settings = false) { server ->
                            showStorageSelector = false
                            if (server == null || viewModel.remote.store.credentials(server) == null) edit(server)
                            else viewModel.loadFiles(server.root)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStorageSelector = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
