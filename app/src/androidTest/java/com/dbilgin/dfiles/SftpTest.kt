package com.dbilgin.dfiles

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.*
import com.dbilgin.dfiles.ui.screens.MainScreen
import com.dbilgin.dfiles.ui.theme.DfilesTheme
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import kotlinx.coroutines.Job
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

    @Test fun loginAndTransfer() {
        val pinned = verified()
        try {
            Connection(server.copy(fingerprint = "SHA256:changed"), auth).close()
            fail("Changed host accepted")
        } catch (_: ChangedHostKey) { }
        val privateKey = File(app.cacheDir, "fixture-key").readBytes()
        Connection(pinned.copy(useKey = true), Credentials("fixture", privateKey)).use {
            assertTrue(it.channel.isConnected)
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
            reloaded.volume(pinned.root).use { remote ->
                val path = pinned.root + "/" + dir.name
                remote.mkdir(path)
                val device = store.volume(dir.path)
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

    @Test fun addBrowseAndRemove() {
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
        listOf("Fixture", server.host, "19222", "tester", "fixture", "/docs").forEachIndexed { i, text ->
            fields[i].performScrollTo().performTextReplacement(text)
        }
        compose.onNodeWithText("Save").performClick()
        wait("Trust and connect")
        compose.onNodeWithText(InstrumentationRegistry.getArguments().getString("fingerprint")!!, substring = true).assertExists()
        compose.onNodeWithText("Trust and connect").performClick()
        wait("hello.txt")
        assertTrue(model.fileListState.value.currentPath.startsWith("sftp://"))
        tap("hello.txt")
        compose.waitUntil(15000) { File(app.cacheDir,"sftp").walk().any { it.name == "hello.txt" && it.readText() == "Generic SFTP test" } }
        compose.waitUntil(5000) { model.remote.progress.value == null && model.remote.ready.value == null }
        compose.waitForIdle()
        androidx.test.espresso.Espresso.pressBack()
        tap("Settings")
        compose.onNodeWithContentDescription("Remove Fixture").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.waitUntil(5000) { model.remote.store.servers.value.none { it.name == "Fixture" } }
    }
}
