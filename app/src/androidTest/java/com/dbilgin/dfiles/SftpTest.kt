package com.dbilgin.dfiles

import android.app.Application
import android.graphics.Bitmap
import com.dbilgin.dfiles.data.storage.GalleryLibrary
import com.dbilgin.dfiles.data.storage.GallerySource
import com.dbilgin.dfiles.data.storage.LOCAL_STORAGE
import com.dbilgin.dfiles.ui.screens.galleryThumbnail
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.*
import com.dbilgin.dfiles.ui.screens.MainScreen
import com.dbilgin.dfiles.ui.theme.DfilesTheme
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.UUID

/** Explicit opt-in. The only endpoint used by this test is the disposable loopback fixture. */
class SftpTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val server = Server(name = "Fixture", host = "127.0.0.1", port = 19222, username = "tester",
        directory = "/", useKey = false, remember = false)
    private val auth = Credentials("fixture")

    @Before fun enabled() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("sftpFixture") == "true")
    }

    private fun verified(): Server {
        try {
            Connection(server, auth).close()
            error("Unknown key accepted")
        } catch (e: UnknownHostKey) {
            assertEquals(InstrumentationRegistry.getArguments().getString("fingerprint"), e.fingerprint)
            return server.copy(fingerprint = e.fingerprint)
        }
    }

    @Test fun galleryPreviewsSeekingAndOfflineCache() = runBlocking {
        val pinned = verified()
        val root = pinned.root
        val album = "$root/trips"
        val bytes = ByteArray(170_000) { (it * 31).toByte() }
        lateinit var model: FileViewModel
        compose.setContent { model = viewModel() }
        val remote = model.remote
        remote.store.load()
        remote.store.save(pinned, auth)
        val library = remote.library
        val source = GallerySource(root, pinned.name, true, album)
        val work = File(app.cacheDir, UUID.randomUUID().toString())
        try {
            assertFalse(library.isIncluded(root))
            model.chooseGalleryFolder(root, album)
            assertEquals(album, GalleryLibrary(app, this).folder(root))
            assertTrue(library.isIncluded(root))
            remote.volume(root).use { volume ->
                volume.mkdir(album)
                volume.write("$album/image.png").use {
                    assertTrue(Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                volume.write("$album/movie.mp4").use { it.write(bytes) }
                volume.mkdir("$album/sub")
                volume.write("$album/sub/outside.jpg").close()
                volume.mkdir("$album/private")
                volume.write("$album/private/.nomedia").close()
                volume.write("$album/private/hidden.jpg").close()
                volume.write("$album/.hidden.jpg").close()
            }
            model.scanGallery(root, listOf(source))
            val state = model.galleryState.value
            assertEquals(setOf(root), state.online)
            val photo = state.imageFolders.single().items.single()
            assertEquals("image.png", photo.name)
            val preview = galleryThumbnail(remote, app.contentResolver, photo, true)!!
            assertEquals(320, preview.width)
            assertEquals(160, preview.height)
            val downloaded = File(remote.previewImage(photo, work))
            assertEquals(photo.size, downloaded.length())

            val movie = state.videoFolders.single().items.single()
            SftpMediaSource(remote.volume(root) as SftpVolume, movie).use { input ->
                val buffer = ByteArray(32)
                for (offset in listOf(0, 153000, 900)) {
                    assertEquals(32, input.readAt(offset.toLong(), buffer, 0, 32))
                    assertArrayEquals(bytes.copyOfRange(offset, offset + 32), buffer)
                }
                assertEquals(-1, input.readAt(movie.size, buffer, 0, 32))
            }
            // Simulate a saved location with no available connection. No successful
            // scan may be replaced by an empty or partially read directory.
            remote.store.save(pinned, null)
            model.scanGallery(root, listOf(source))
            val offline = model.galleryState.value
            assertTrue(root in offline.offline)
            val cached = offline.imageFolders.single().items.single()
            assertFalse(cached.canDelete || cached.canRename || cached.canMove)
            assertEquals(photo.path, cached.path)
            assertNotNull(galleryThumbnail(remote, app.contentResolver, cached, false))
            assertEquals(2, GalleryLibrary(app, this).cached(root).size)
            library.choose(root, "$album/sub")
            assertTrue(library.cached(root).isEmpty())
            library.choose(root, album)
            model.includeInGallery(root, false)
            assertTrue(library.cached(root).isEmpty())
            assertEquals(LOCAL_STORAGE, model.galleryState.value.source)
        } finally {
            remote.store.save(pinned, null)
            library.include(root, false)
            library.choose(root, null)
            work.deleteRecursively()
            SftpVolume(Connection(pinned, auth)).use { volume ->
                volume.stat(album)?.let { Transfers(Job()) {}.delete(volume, it) }
            }
        }
        Unit
    }

    @Test fun galleryCountsBothTypesBeforeScrollingAndRevealsThemIndependently() = runBlocking {
        val pinned = verified()
        val root = pinned.root
        val album = "$root/large"
        lateinit var model: FileViewModel
        compose.setContent { model = viewModel() }
        val remote = model.remote
        remote.store.load()
        remote.store.save(pinned, auth)
        try {
            remote.volume(root).use { volume ->
                volume.mkdir(album)
                repeat(85) { volume.write("$album/$it.jpg").close() }
                repeat(53) { volume.write("$album/$it.mp4").close() }
            }
            model.chooseGalleryFolder(root, album)
            val requested = listOf(GallerySource(root, pinned.name, true, album))
            withTimeout(10_000) { model.scanGallery(root, requested) }
            val first = model.galleryState.value
            assertFalse(first.isLoading)
            assertEquals(85, first.imageFolders.single().total)
            assertEquals(53, first.videoFolders.single().total)
            assertEquals(40, first.imageFolders.single().visibleItems.size)
            assertEquals(40, first.videoFolders.single().visibleItems.size)
            model.revealGalleryPage(album, videos = true)
            val second = model.galleryState.value
            assertEquals(53, second.videoFolders.single().visibleItems.size)
            assertEquals(40, second.imageFolders.single().visibleItems.size)
            model.revealGalleryPage(album, videos = false)
            assertEquals(80, model.galleryState.value.imageFolders.single().visibleItems.size)
            assertEquals(85, model.galleryState.value.imageFolders.single().total)
            assertEquals(53, model.galleryState.value.videoFolders.single().total)
            assertEquals(138, remote.library.cached(root).size)
            remote.volume(root).use { assertTrue(it.stat(album)!!.isDirectory) }
        } finally {
            remote.store.save(pinned, null)
            model.forgetLocation(pinned)
            SftpVolume(Connection(pinned, auth)).use { volume ->
                volume.stat(album)?.let { Transfers(Job()) {}.delete(volume, it) }
            }
        }
        Unit
    }

    @Test fun loginAndTransfer() {
        val pinned = verified()
        try {
            Connection(server.copy(fingerprint = "SHA256:changed"), auth).close()
            fail("Changed host accepted")
        } catch (_: ChangedHostKey) { }
        val privateKey = File(app.cacheDir, "fixture-key").readBytes()
        Connection(pinned.copy(useKey = true), Credentials("fixture", privateKey)).use {
            it.openChannel().apply { assertTrue(isConnected); disconnect() }
        }
        val store = ServerStore(app)
        store.load()
        store.save(pinned.copy(remember = true), auth)
        try {
            val reloaded = ServerStore(app).apply { load() }
            assertEquals("fixture", reloaded.credentials(pinned)?.password)
            val dir = File(app.cacheDir, UUID.randomUUID().toString()).apply { mkdir() }
            val local = File(dir, "upload").apply { mkdir() }
            val bytes = ByteArray(150000) { it.toByte() }
            File(local, "file*?.txt").writeBytes(bytes)
            File(local, "file01.txt").writeText("Keep")
            val transfer = Transfers(Job()) {}
            SftpVolume(Connection(pinned, reloaded.credentials(pinned)!!)).use { remote ->
                val path = pinned.root + "/" + dir.name
                remote.mkdir(path)
                val device = Device
                val cancel = Job()
                try {
                    Transfers(cancel) { if (it.done > 0) cancel.cancel() }
                        .transfer(device, remote, FileItem.fromFile(local), path, true)
                    fail("Cancelled transfer completed")
                } catch (_: kotlinx.coroutines.CancellationException) { }
                assertTrue(remote.children(path).isEmpty())
                assertArrayEquals(bytes, File(local, "file*?.txt").readBytes())
                transfer.transfer(device, remote, FileItem.fromFile(local), path, false)
                val upload = path + "/upload"
                assertEquals(2, remote.children(upload).size)
                try {
                    transfer.transfer(device, remote, FileItem.fromFile(local), path, false)
                    fail("Overwrote an existing folder")
                } catch (_: IllegalStateException) { }
                remote.rename(upload + "/file*?.txt", upload + "/renamed.bin")
                assertEquals("Keep", remote.read(upload + "/file01.txt").bufferedReader().use { it.readText() })
                val file = remote.stat(upload + "/renamed.bin")!!
                transfer.transfer(remote, device, file, dir.path, true)
                assertArrayEquals(bytes, File(dir, "renamed.bin").readBytes())
                assertNull(remote.stat(file.path))
                transfer.delete(remote, remote.stat(path)!!)
                assertNull(remote.stat(path))
            }
            dir.deleteRecursively()
        } finally { store.save(pinned, null) }
    }

    @Test fun keyThenCodeAndSessionExpiry() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val sessions = SftpSessions(scope, idleMillis = 2000)
        val profile = verified().copy(username = "key-otp", useKey = true)
        val credentials = Credentials("fixture", File(app.cacheDir, "fixture-key").readBytes())
        suspend fun signIn() {
            val result = async(Dispatchers.IO) {
                sessions.open(profile, credentials).use { it.children(profile.root) }
            }
            val request = withTimeout(12_000) { sessions.challenge.filterNotNull().first() }
            assertEquals(profile.address, request.address)
            request.respond("012345")
            assertEquals("docs", result.await().single().name)
            assertNull(sessions.challenge.value)
        }
        try {
            signIn()
            withTimeout(5_000) {
                sessions.open(profile, credentials).use {
                    assertEquals("hello.txt", it.children(profile.root + "/docs").single().name)
                }
            }
            delay(2600)
            signIn()
        } finally { scope.cancel() }
    }

    @Test fun cancelledAndIncorrectCodeDoNotFallBack() {
        val profile = verified().copy(username = "password-otp")
        for (code in listOf(null, "123456")) {
            var requests = 0
            try {
                Connection(profile, auth) { ++requests; code }.close()
                fail("Invalid or cancelled sign-in succeeded")
            } catch (e: java.io.IOException) {
                assertTrue(e.message.orEmpty().contains(if (code == null) "cancelled" else "fresh"))
            }
            assertEquals(1, requests)
        }
    }

    @Test fun addBrowseAndRemove() = browse("tester")
    @Test fun interactivePasswordAndCode() = browse("password-otp")

    private fun browse(username: String) {
        lateinit var model: FileViewModel
        compose.setContent {
            DfilesTheme {
                model = viewModel()
                MainScreen(model, onTabSelected = {}, onNavigateToFolder = {}, onOpenImage = { _, _ -> },
                    onOpenVideo = { _, _ -> })
            }
        }
        fun tap(label: String) = compose.onNodeWithText(label).performClick()
        fun wait(label: String) = compose.waitUntil(20000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
        tap("Settings")
        tap("Add SFTP server")
        val fields = compose.onAllNodes(hasSetTextAction())
        listOf("Fixture", server.host, "19222", username, "fixture", "/docs").forEachIndexed { i, text ->
            fields[i].performScrollTo().performTextReplacement(text)
        }
        val interactive = username == "password-otp"
        tap(if (interactive) "Test" else "Save")
        wait("Trust and connect")
        compose.onNodeWithText(InstrumentationRegistry.getArguments().getString("fingerprint")!!, substring = true).assertExists()
        compose.onNodeWithText("Trust and connect").performClick()
        if (interactive) {
            wait("Verification code")
            compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("012345")
            tap("Verify")
            wait("Connection successful")
            tap("Save")
        }
        wait("hello.txt")
        assertTrue(model.fileListState.value.currentPath.startsWith("sftp://"))
        tap("hello.txt")
        compose.waitUntil(15000) { File(app.cacheDir,"sftp").walk().any { it.name == "hello.txt" && it.readText() == "Generic SFTP test" } }
        compose.waitUntil(5000) { model.remote.progress.value == null && model.remote.ready.value == null }
        compose.waitForIdle()
        androidx.test.espresso.Espresso.pressBack()
        if (interactive) {
            val profile = model.remote.store.servers.value.single { it.name == "Fixture" }
            runBlocking(Dispatchers.IO) { model.remote.sessions.forget(profile.id) }
            tap("Gallery")
            compose.onNodeWithContentDescription("Select gallery storage").performClick()
            tap("Fixture")
            wait("Verification code")
            compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("012345")
            tap("Verify")
            wait("No subfolders")
            tap("Use this folder")
            compose.waitUntil(15000) { profile.root in model.galleryState.value.online }
            assertEquals(profile.root, model.remote.library.folder(profile.root))
            assertTrue(model.remote.library.isIncluded(profile.root))
            assertEquals(profile.root, model.galleryState.value.source)
        }
        tap("Settings")
        compose.onNodeWithContentDescription("Remove Fixture").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.waitUntil(5000) { model.remote.store.servers.value.none { it.name == "Fixture" } }
    }
}
