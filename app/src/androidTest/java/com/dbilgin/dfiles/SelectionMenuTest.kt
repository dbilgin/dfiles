package com.dbilgin.dfiles

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.ui.screens.EmbeddedFileList
import com.dbilgin.dfiles.ui.theme.DfilesTheme
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class SelectionMenuTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var directory: File
    private lateinit var model: FileViewModel

    @Before fun setUp() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        directory = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "selection").toFile()
        File(directory, "alpha.txt").createNewFile()
        File(directory, "beta.txt").createNewFile()
        compose.setContent {
            DfilesTheme {
                model = viewModel()
                androidx.compose.runtime.LaunchedEffect(model) { model.loadFiles(directory.path) }
                EmbeddedFileList(
                    viewModel = model,
                    onNavigateToFolder = {},
                    onOpenImage = { _, _ -> },
                    onOpenVideo = { _, _ -> }
                )
            }
        }
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("alpha.txt").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("alpha.txt").performTouchInput { longClick() }
    }

    @After fun tearDown() {
        if (::directory.isInitialized) directory.deleteRecursively()
    }

    @Test fun longPressSelectsImmediatelyAndMoreRevealsSingleFileActions() {
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        listOf("Open", "Details", "Share", "Delete", "More").forEach {
            compose.onNodeWithText(it).assertHasClickAction().assertIsDisplayed()
        }
        compose.onNodeWithText("Copy").assertDoesNotExist()
        compose.onNodeWithText("More").performClick()
        listOf("Open with", "Rename", "Copy", "Cut").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("Select").assertDoesNotExist()
    }

    @Test fun incomingFileReplacesSelectionAndScrollsToExactMatch() {
        repeat(60) { File(directory, "middle-$it.txt").createNewFile() }
        val target = File(directory, "zulu.pdf").apply { createNewFile() }
        compose.runOnIdle { model.loadFiles(directory.path, selectPath = target.path) }
        compose.waitUntil(5000) { model.selectionState.value.selectedFiles == setOf(target.path) }
        compose.onNodeWithText(target.name).assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Open").assertIsDisplayed()
        compose.runOnIdle { model.loadFiles(directory.path) }
        compose.waitUntil(5000) { !model.fileListState.value.isLoading }
        compose.onNodeWithText("1 selected").assertDoesNotExist()
    }

    @Test fun quickOpenLaunchesDocumentChooser() {
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Open with").assertIsDisplayed()
        compose.onNodeWithText("1 selected").assertDoesNotExist()
    }

    @Test fun batchActionsApplyToAllSelectedItems() {
        compose.onNodeWithText("beta.txt").performClick()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        compose.onNodeWithText("Open").assertDoesNotExist()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("delete 2 items", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Rename").assertDoesNotExist()
        compose.onNodeWithText("Open").assertDoesNotExist()
        compose.onNodeWithText("Copy").performClick()
        compose.onNodeWithText("2 item(s)").assertIsDisplayed()
        compose.onNodeWithText("More").assertDoesNotExist()
    }
}
