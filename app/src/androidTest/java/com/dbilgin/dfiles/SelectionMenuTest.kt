package com.dbilgin.dfiles

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.ui.screens.MainScreen
import com.dbilgin.dfiles.ui.theme.DfilesTheme
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.util.FileAppDefaults
import org.junit.After
import org.junit.Assert.assertEquals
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
        File(directory, "meeting.ics").createNewFile()
        File(directory, "sample.PDF").createNewFile()
        compose.setContent {
            DfilesTheme {
                model = viewModel()
                androidx.compose.runtime.LaunchedEffect(model) { model.loadFiles(directory.path) }
                if (model.fileListState.collectAsState().value.currentPath.isNotEmpty()) MainScreen(
                    viewModel = model,
                    onTabSelected = {},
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

    private fun assertStableSelection() {
        val first = compose.onNodeWithText("alpha.txt", useUnmergedTree = true)
        val second = compose.onNodeWithText("beta.txt", useUnmergedTree = true)
        val path = compose.onNodeWithContentDescription("Toggle view")
        fun positions() = listOf(first, second, path).map { it.fetchSemanticsNode().boundsInRoot }

        val before = positions()
        first.performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(before, positions())
        compose.onNodeWithText("beta.txt").performClick()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        assertEquals(before, positions())
        compose.onNodeWithContentDescription("Clear selection").performClick()
        assertEquals(before, positions())
    }

    @Test fun selectionKeepsPathAndItemsInPlaceInBothViews() {
        compose.onNodeWithContentDescription("Clear selection").performClick()
        assertStableSelection()
        compose.onNodeWithContentDescription("Toggle view").performClick()
        try {
            assertStableSelection()
        } finally {
            compose.onNodeWithContentDescription("Toggle view").performClick()
        }
    }

    @Test fun selectionKeepsSearchAndItsResultsInPlace() {
        compose.onNodeWithContentDescription("Clear selection").performClick()
        compose.onNodeWithContentDescription("Search").performClick()
        val search = compose.onNodeWithContentDescription("Close search")
        val item = compose.onNodeWithText("alpha.txt", useUnmergedTree = true)
        val before = item.fetchSemanticsNode().boundsInRoot
        item.performTouchInput { longClick() }
        search.assertIsDisplayed()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(before, item.fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithContentDescription("Clear selection").performClick()
        search.assertIsEnabled()
        assertEquals(before, item.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun incomingFileReplacesSelectionAndScrollsToExactMatch() {
        repeat(60) { File(directory, "middle-$it.txt").createNewFile() }
        val target = File(directory, "zulu.pdf").apply { createNewFile() }
        compose.runOnIdle { model.loadFiles(directory.path, selectPath = target.path) }
        compose.waitUntil(5000) { model.selectionState.value.selectedFiles == setOf(target.path) }
        compose.onNodeWithText(target.name).assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Open").assertIsDisplayed()
        val lastRow = compose.onNodeWithText(target.name, useUnmergedTree = true)
        val before = lastRow.fetchSemanticsNode().boundsInRoot
        compose.onNodeWithContentDescription("Clear selection").performClick()
        assertEquals(before, lastRow.fetchSemanticsNode().boundsInRoot)
        lastRow.performTouchInput { longClick() }
        assertEquals(before, lastRow.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { model.loadFiles(directory.path) }
        compose.waitUntil(5000) { !model.fileListState.value.isLoading }
        compose.onNodeWithText("1 selected").assertDoesNotExist()
    }

    private fun assertSuggestions(mimeType: String) {
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Suggested apps").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Suggested apps").assertIsDisplayed()
        compose.onNodeWithText(mimeType, substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open with").assertHasClickAction()
        compose.onNodeWithText("Search apps").assertDoesNotExist()
        compose.onNodeWithText("Other apps").assertDoesNotExist()
    }

    @Test fun quickOpenShowsSuggestionsBeforeSearch() {
        compose.onNodeWithText("Open").performClick()
        assertSuggestions("text/plain")
        compose.onNodeWithText("1 selected").assertDoesNotExist()
        compose.onNodeWithText("Open with").performClick()
        compose.onNodeWithText("Search apps").assertIsDisplayed()
        compose.onNodeWithText("text/plain", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Back to suggested apps").performClick()
        assertSuggestions("text/plain")
    }

    @Test fun calendarTapShowsSuggestionsAndFileType() {
        compose.onNodeWithContentDescription("Clear selection").performClick()
        compose.onNodeWithText("meeting.ics").performClick()
        assertSuggestions("text/calendar")
    }

    @Test fun pdfTapShowsSuggestionsAndFileType() {
        compose.onNodeWithContentDescription("Clear selection").performClick()
        compose.onNodeWithText("sample.PDF").performClick()
        assertSuggestions("application/pdf")
    }

    @Test fun explicitOpenWithBypassesSuggestions() {
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Open with").performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Search apps").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Search apps").assertIsDisplayed()
        compose.onNodeWithText("text/plain", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Suggested apps").assertDoesNotExist()
    }

    @Test fun unavailableDefaultFallsBackToSuggestionsAndIsCleared() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val defaults = FileAppDefaults(app)
        val type = ".dfilestest"
        val previous = defaults.get(type)
        try {
            defaults.set(type, "missing.dfiles.test.reader")
            File(directory, "document.dfilestest").createNewFile()
            compose.runOnIdle { model.refreshCurrentDirectory() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("document.dfilestest").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("document.dfilestest").performClick()
            assertSuggestions("application/octet-stream")
            assertEquals(null, defaults.get(type))
        } finally {
            if (previous != null) defaults.set(type, previous) else defaults.clear(type)
        }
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
