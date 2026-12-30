package com.dbilgin.dfiles

import android.app.Application
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.dbilgin.dfiles.data.storage.ALL_STORAGE
import com.dbilgin.dfiles.data.storage.LOCAL_STORAGE
import com.dbilgin.dfiles.data.storage.GallerySource
import com.dbilgin.dfiles.data.storage.GalleryLibrary
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import kotlinx.coroutines.runBlocking
import android.database.MatrixCursor
import android.os.Bundle
import android.provider.DocumentsContract
import com.dbilgin.dfiles.data.storage.readProviderCursor
import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.Device
import com.dbilgin.dfiles.data.sftp.Transfers
import com.dbilgin.dfiles.data.storage.ConnectedFolders
import com.dbilgin.dfiles.data.storage.DocumentVolume
import com.dbilgin.dfiles.data.storage.TreePath
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Optional test on a disposable emulator with a folder granted through the system picker. */
class ConnectedStorageTest {
    @Test fun discoversInstalledProviderBeforeAnyFolderGrant() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val trees = ConnectedFolders(app).apply { refresh() }
        val providers = trees.storageApps.value
        val fixture = providers.single { it.packageName == "com.dbilgin.dfiles.test" }
        assertEquals("Fixture Storage", fixture.label)
        assertEquals(listOf("com.dbilgin.dfiles.test.documents"), fixture.authorities)
        assertTrue(providers.none { "com.android.externalstorage.documents" in it.authorities })
        assertEquals(providers.size, providers.distinctBy { it.packageName }.size)
    }

    @Test fun waitsForCompleteProviderListing() {
        val columns = arrayOf("name")
        var requests = 0
        val initial = object : MatrixCursor(columns) {
            override fun registerContentObserver(observer: ContentObserver) {
                super.registerContentObserver(observer)
                assertFalse(isClosed)
                observer.onChange(false)
            }
        }.apply {
            extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) }
        }
        val count = readProviderCursor({
            if (++requests == 1) initial else MatrixCursor(columns).apply { addRow(arrayOf("ready")) }
        }) { it.count }
        assertEquals(1, count)
        assertTrue(initial.isClosed)
        assertEquals(2, requests)
    }

    @Test fun returningFromConnectedStorageRestoresIndexedAlbumsWithinChosenFolder() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("treeFixture") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val owner = ViewModelStore()
        val model = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(app))[FileViewModel::class.java]
        val library = model.remote.library
        val saved = library.folder(LOCAL_STORAGE)
        val connected = model.remote.trees.apply { refresh() }.folders.value.single {
            it.uri.authority == "com.android.externalstorage.documents" &&
                DocumentsContract.getTreeDocumentId(it.uri) == "primary:Documents/CloudDemo"
        }
        val root = connected.root
        val wasIncluded = library.isIncluded(root)
        val parent = File(model.getInternalStoragePath(), "Pictures/test-${UUID.randomUUID()}")
        val album = File(parent, "Chosen/Camera")
        val image = File(album, "photo.png")
        val sibling = File(parent, "Chosen-other/Camera/photo.png")
        val paths = arrayOf(image.path, sibling.path)
        fun index() {
            val scanned = CountDownLatch(paths.size)
            MediaScannerConnection.scanFile(app, paths, null) { _, _ -> scanned.countDown() }
            assertTrue(scanned.await(10, TimeUnit.SECONDS))
        }
        try {
            for (file in listOf(image, sibling)) {
                assertTrue(file.parentFile!!.mkdirs())
                file.outputStream().use {
                    assertTrue(Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            index()
            model.chooseGalleryFolder(LOCAL_STORAGE, album.parent!!)
            model.selectGallery(root)
            model.scanGallery(root, listOf(GallerySource(root, connected.title, true, root)))
            model.selectGallery(LOCAL_STORAGE)
            val chosen = GalleryLibrary(app, this).folder(LOCAL_STORAGE)
            assertEquals(album.parent, chosen)
            model.scanGallery(LOCAL_STORAGE, listOf(GallerySource(LOCAL_STORAGE, "Phone", true, chosen)))
            val state = model.galleryState.value
            assertFalse(state.isLoading)
            assertEquals(setOf(LOCAL_STORAGE), state.online)
            assertEquals(image.path, state.imageFolders.single().items.single().path)
        } finally {
            library.choose(LOCAL_STORAGE, saved)
            model.includeInGallery(root, wasIncluded)
            owner.clear()
            parent.deleteRecursively()
            index()
        }
    }

    @Test fun galleryScansOnlyIncludedTreesAndCombinesOverlappingMediaOnce() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("treeFixture") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val owner = ViewModelStore()
        val model = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory(app))[FileViewModel::class.java]
        val folders = model.remote.trees.apply { refresh() }
        val folder = folders.folders.value.single { it.uri.authority == "com.android.externalstorage.documents" &&
            DocumentsContract.getTreeDocumentId(it.uri) == "primary:Documents/CloudDemo" }
        val root = folder.root
        val included = model.remote.library.isIncluded(root)
        val oldFolder = model.remote.library.folder(root)
        val tree = folders.volume(root)
        val name = "album-" + UUID.randomUUID()
        tree.mkdir(tree.child(root, name))
        val parent = tree.children(root).single { it.name == name }
        try {
            tree.write(tree.child(parent.path, "photo.png")).use {
                assertTrue(Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
                    .compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            tree.write(tree.child(parent.path, "clip.mp4")).close()
            tree.write(tree.child(parent.path, "notes.txt")).close()
            assertEquals(LOCAL_STORAGE, model.galleryState.value.source)
            val requested = listOf(GallerySource(root, folder.title, true, parent.path))
            model.chooseGalleryFolder(root, parent.path)
            assertEquals(parent.path, GalleryLibrary(app, this).folder(root))
            model.scanGallery(root, requested)
            val gallery = model.galleryState.value
            assertEquals("photo.png", gallery.imageFolders.single { it.name == name }.items.single().name)
            assertEquals("clip.mp4", gallery.videoFolders.single { it.name == name }.items.single().name)
            assertEquals(setOf(root), gallery.online)
            model.selectGallery(ALL_STORAGE)
            val localPath = model.getInternalStoragePath() + "/Documents/CloudDemo/" + name
            model.scanGallery(ALL_STORAGE, listOf(GallerySource(LOCAL_STORAGE, "Phone", true, localPath)) + requested)
            assertEquals(1, model.galleryState.value.imageFolders.count { it.name.endsWith(name) })
            model.includeInGallery(root, false)
            assertFalse(model.remote.library.isIncluded(root))
            assertTrue(model.remote.library.cached(root).isEmpty())
            assertEquals(parent.path, model.remote.library.folder(root))
            assertNotNull(folders.find(root))
        } finally {
            Transfers(Job()) {}.delete(tree, parent)
            model.remote.library.choose(root, oldFolder)
            model.includeInGallery(root, included)
            owner.clear()
        }
    }

    @Test fun persistedTreeAndFileOperations() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("treeFixture") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val folders = ConnectedFolders(app).apply { refresh(); loadNames() }
        val folder = folders.folders.value.single { it.uri.authority == "com.android.externalstorage.documents" &&
            android.provider.DocumentsContract.getTreeDocumentId(it.uri) == "primary:Documents/CloudDemo" }
        assertEquals("CloudDemo", folder.name)
        val root = folder.root
        val tree = folders.volume(root)
        val readOnly = DocumentVolume(app.contentResolver, folder.copy(writable = false))
        assertFalse(readOnly.stat(root)!!.canCreate)
        assertTrue(tree.stat(root)!!.canCreate)
        val work = File(app.cacheDir, UUID.randomUUID().toString()).apply { mkdir() }
        val source = File(work, "example ü 100%.txt").apply { writeText("Cloud transfer") }
        val local = Device
        val transfer = Transfers(Job()) {}
        val testName = "test-" + UUID.randomUUID()
        tree.mkdir(tree.child(root, testName))
        val parent = tree.children(root).single { it.name == testName }
        try {
            val path = parent.path
            assertEquals("/$testName", TreePath.display(path))
            assertTrue(readOnly.children(root).none { it.canDelete || it.canRename || it.canMove })
            transfer.transfer(local, tree, FileItem.fromFile(source), path, false)
            val item = tree.children(path).single()
            assertEquals(source.name, item.name)
            assertEquals("Cloud transfer", tree.read(item.path).bufferedReader().use { it.readText() })
            try {
                transfer.transfer(local, tree, FileItem.fromFile(source), path, false)
                fail("Should preserve existing file")
            } catch (_: IllegalStateException) { }
            tree.rename(item.path, tree.child(path, "renamed.txt"))
            val renamed = tree.children(path).single()
            assertEquals("renamed.txt", renamed.name)
            tree.mkdir(tree.child(path, "subfolder"))
            val target = tree.children(path).single { it.isDirectory }
            // The same directory reached through a different breadcrumb must not recurse.
            val alias = TreePath.child(root, TreePath.id(target.path.substringAfterLast('/')), "alias")
            try {
                transfer.transfer(tree, tree, parent, alias, false)
                fail("Should reject a destination inside the source")
            } catch (e: IllegalStateException) {
                assertTrue(e.message.orEmpty().contains("outside the source"))
            }
            transfer.transfer(tree, tree, renamed, target.path, true)
            val moved = tree.children(target.path).single()
            transfer.transfer(tree, local, moved, work.path, true)
            assertEquals("Cloud transfer", File(work, "renamed.txt").readText())
            assertTrue(tree.children(target.path).isEmpty())
            transfer.transfer(local, tree, FileItem.fromFile(source), path, true)
            assertFalse(source.exists())
            transfer.transfer(tree, local, parent, work.path, false)
            assertEquals("Cloud transfer", File(work, "$testName/${source.name}").readText())
        } finally {
            transfer.delete(tree, parent)
            work.deleteRecursively()
        }
        assertTrue(tree.children(root).none { it.name == testName })
    }
}
