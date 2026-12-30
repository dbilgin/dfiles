package com.dbilgin.dfiles

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dbilgin.dfiles.ui.screens.ImageViewerScreen
import com.dbilgin.dfiles.ui.screens.MainScreen
import com.dbilgin.dfiles.ui.screens.MainTab
import com.dbilgin.dfiles.ui.screens.PermissionScreen
import com.dbilgin.dfiles.ui.screens.VideoPlayerScreen
import com.dbilgin.dfiles.ui.theme.DfilesTheme
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.util.FileMimeTypes
import com.dbilgin.dfiles.util.PathUtils
import com.dbilgin.dfiles.util.PermissionUtils
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var request by mutableStateOf<Intent?>(null)
    private val legacyPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        request = intent
        setContent {
            DfilesTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    request?.let { incoming ->
                        key(incoming.action, incoming.data, incoming.type, incoming.categories) {
                            HandleRequest(incoming)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        request = intent
    }

    @Composable
    private fun HandleRequest(incoming: Intent) {
        val mime by produceState<String?>(null, incoming) {
            value = withContext(Dispatchers.IO) { incoming.requestType(this@MainActivity) }
        }
        val type = mime ?: return
        val uri = incoming.data
        if (incoming.action == Intent.ACTION_VIEW && uri != null &&
            (uri.scheme == "content" || uri.scheme == "file")
        ) {
            // Preserve the provider's read grant. A shared item may have no filesystem path.
            if (type.startsWith("image/")) {
                ImageViewerScreen(listOf(uri.toString()), 0, ::finish, externalUri = uri)
                return
            }
            if (type.startsWith("video/")) {
                VideoPlayerScreen(listOf(uri.toString()), 0, ::finish, externalUri = uri)
                return
            }
        }

        val picker = remember(incoming, type) {
            if (incoming.action == Intent.ACTION_GET_CONTENT || incoming.action == Intent.ACTION_PICK) {
                val types = PickerTypes(type, incoming.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList().orEmpty())
                Picker(types, { path, mimeType ->
                    if (types.accepts(mimeType)) returnFile(path, mimeType)
                }, ::finish)
            } else null
        }
        val prefs = remember { getSharedPreferences("navigation", MODE_PRIVATE) }
        val start = remember(incoming, picker) {
            val launch = incoming.selector ?: incoming
            when {
                picker != null -> if (picker.types.mediaOnly) MainTab.GALLERY else MainTab.FILES
                incoming.action == Intent.ACTION_VIEW -> MainTab.FILES
                launch.action == "com.dbilgin.dfiles.SHOW_GALLERY" ||
                    launch.hasCategory(Intent.CATEGORY_APP_GALLERY) -> MainTab.GALLERY
                launch.action == "com.dbilgin.dfiles.SHOW_FILES" ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && launch.hasCategory(Intent.CATEGORY_APP_FILES)) -> MainTab.FILES
                prefs.getString("lastTab", null) == MainTab.GALLERY.name -> MainTab.GALLERY
                else -> MainTab.FILES
            }
        }
        DfilesNavigation(
            onRequestPermission = ::requestStoragePermission,
            intent = incoming,
            initialTab = start,
            picker = picker,
            onTabSelected = { prefs.edit().putString("lastTab", it.name).apply() }
        )
    }

    private fun returnFile(path: String, mime: String) {
        val file = File(path)
        if (!file.isFile || !file.canRead()) {
            Toast.makeText(this, "File is no longer available", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
        setResult(Activity.RESULT_OK, Intent().apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        finish()
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            legacyPermissions.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
    }
}

private fun Intent.requestType(context: Context): String {
    val declared = type?.substringBefore(';')?.trim()?.lowercase()
    if (action != Intent.ACTION_PICK && action != Intent.ACTION_VIEW) return declared ?: "*/*"
    if (declared != null && declared != "*/*" && declared != FileMimeTypes.BINARY) return declared
    val uri = data ?: return declared ?: "*/*"
    val resolved = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    if (resolved != null && resolved != FileMimeTypes.BINARY && resolved != "*/*") return resolved.lowercase()
    if (action == Intent.ACTION_PICK) return declared ?: "*/*"
    return FileMimeTypes.resolve(uri.lastPathSegment?.substringAfterLast('.', "").orEmpty())
}

@Composable
private fun DfilesNavigation(
    onRequestPermission: () -> Unit,
    intent: Intent,
    initialTab: MainTab,
    picker: Picker?,
    onTabSelected: (MainTab) -> Unit
) {
    val navController = rememberNavController()
    val viewModel: FileViewModel = viewModel()
    val context = LocalContext.current
    val hasPermission = remember { PermissionUtils.hasStoragePermission(context) }
    val startRoute = "main"

    NavHost(
        navController = navController,
        startDestination = if (hasPermission) startRoute else "permission"
    ) {
        composable("permission") {
            PermissionScreen(
                onRequestPermission = onRequestPermission,
                onPermissionGranted = {
                    navController.navigate(startRoute) {
                        popUpTo("permission") { inclusive = true }
                    }
                }
            )
        }

        composable(startRoute) {
            var pendingFolder by rememberSaveable { mutableStateOf(intent.action == Intent.ACTION_VIEW) }
            if (pendingFolder) {
                LaunchedEffect(intent) {
                    val folder = withContext(Dispatchers.IO) {
                        PathUtils.browsingFolder(context, intent)
                    }
                    viewModel.loadFiles(folder ?: viewModel.getInternalStoragePath())
                    pendingFolder = false
                }
                return@composable
            }

            MainScreen(
                viewModel = viewModel,
                initialTab = initialTab,
                onNavigateToFolder = { path ->
                    viewModel.loadFiles(path)
                },
                onOpenImage = { images, index ->
                    val encodedImages = images.joinToString("|") { 
                        URLEncoder.encode(it, StandardCharsets.UTF_8.toString()) 
                    }
                    navController.navigate("imageViewer/$index/$encodedImages")
                },
                onOpenVideo = { videos, index ->
                    val encodedVideos = videos.joinToString("|") { 
                        URLEncoder.encode(it, StandardCharsets.UTF_8.toString()) 
                    }
                    navController.navigate("videoPlayer/$index/$encodedVideos")
                },
                picker = picker,
                onTabSelected = onTabSelected
            )
        }

        composable(
            route = "imageViewer/{index}/{images}",
            arguments = listOf(
                navArgument("index") { type = NavType.IntType },
                navArgument("images") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: 0
            val encodedImages = backStackEntry.arguments?.getString("images") ?: ""
            val images = encodedImages.split("|").map { 
                URLDecoder.decode(it, StandardCharsets.UTF_8.toString()) 
            }
            
            ImageViewerScreen(
                images = images,
                startIndex = index,
                onNavigateBack = { navController.popBackStack() },
                onDelete = { deletedPath ->
                    viewModel.getFileDetails(deletedPath)?.let { viewModel.deleteFile(it) }
                    navController.popBackStack()
                }
            )
        }

        composable(
            route = "videoPlayer/{index}/{videos}",
            arguments = listOf(
                navArgument("index") { type = NavType.IntType },
                navArgument("videos") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val index = backStackEntry.arguments?.getInt("index") ?: 0
            val encodedVideos = backStackEntry.arguments?.getString("videos") ?: ""
            val videos = encodedVideos.split("|").map { 
                URLDecoder.decode(it, StandardCharsets.UTF_8.toString()) 
            }
            
            VideoPlayerScreen(
                videos = videos,
                startIndex = index,
                onNavigateBack = { navController.popBackStack() },
                onDelete = { deletedPath ->
                    viewModel.getFileDetails(deletedPath)?.let { viewModel.deleteFile(it) }
                    navController.popBackStack()
                }
            )
        }
    }
}
