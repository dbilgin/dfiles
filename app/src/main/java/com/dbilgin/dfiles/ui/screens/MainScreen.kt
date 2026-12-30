package com.dbilgin.dfiles.ui.screens

import androidx.compose.foundation.clickable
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
    val selecting = when (selectedTab) {
        MainTab.FILES -> viewModel.selectionState.collectAsState().value.isSelectionMode
        MainTab.GALLERY -> viewModel.galleryState.collectAsState().value.isSelectionMode
        MainTab.SETTINGS -> false
    }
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

    Scaffold(
        bottomBar = {
            if (!selecting && (picker == null || picker.types.images || picker.types.videos)) NavigationBar {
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
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = paddingValues.calculateBottomPadding())
        ) {
            when (selectedTab) {
                MainTab.FILES -> {
                    // Files tab - TopAppBar handles status bar insets automatically
                    FilesTabContent(
                        viewModel = viewModel,
                        storageVolumes = storageVolumes,
                        onNavigateToFolder = onNavigateToFolder,
                        onOpenImage = onOpenImage,
                        onOpenVideo = onOpenVideo,
                        picker = picker
                    )
                }
                MainTab.GALLERY -> {
                    // Gallery needs status bar padding (no TopAppBar when embedded)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        GalleryScreen(
                            embedded = true,
                            picker = picker,
                            viewModel = viewModel,
                            onOpenImage = onOpenImage,
                            onOpenVideo = onOpenVideo
                        )
                    }
                }
                MainTab.SETTINGS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        SettingsScreen()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesTabContent(
    viewModel: FileViewModel,
    storageVolumes: List<com.dbilgin.dfiles.data.repository.FileRepository.StorageInfo>,
    onNavigateToFolder: (String) -> Unit,
    onOpenImage: (images: List<String>, index: Int) -> Unit,
    onOpenVideo: (videos: List<String>, index: Int) -> Unit,
    picker: Picker? = null
) {
    val fileListState by viewModel.fileListState.collectAsState()

    val selection by viewModel.selectionState.collectAsState()
    var showStorageSelector by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selection.isSelectionMode) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
        } else TopAppBar(
            navigationIcon = {
                if (picker != null) IconButton(onClick = picker.cancel) {
                    Icon(Icons.Filled.Close, "Cancel")
                }
            },
            title = {
                val currentVolume = storageVolumes.find { 
                    fileListState.currentPath.startsWith(it.path) 
                }
                Text(if (picker != null) "Choose a file" else currentVolume?.name ?: "Files")
            },
            actions = {
                // Storage selector (only show if multiple volumes)
                if (storageVolumes.size > 1) {
                    IconButton(onClick = { showStorageSelector = true }) {
                        Icon(Icons.Filled.Storage, contentDescription = "Select storage")
                    }
                }
                IconButton(onClick = { viewModel.startSearch() }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search")
                }
            }
        )

        // Embedded file list
        EmbeddedFileList(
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
                Column {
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
