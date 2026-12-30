package com.dbilgin.dfiles

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.screens.FolderHeader
import com.dbilgin.dfiles.ui.screens.MediaTabLabel
import com.dbilgin.dfiles.ui.viewmodel.GalleryFolder
import org.junit.Rule
import org.junit.Test

class GalleryDisplayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun loaderReplacesThePartialCountUntilTheListingFinishes() {
        val files = List(53) { FileItem("$it.mp4", "/Trips/$it.mp4", false, 1, 0, "mp4", "video/mp4") }
        val state = mutableStateOf(GalleryFolder("Trips", "/Trips", files.take(40), counting = true))
        compose.setContent {
            val album = state.value
            Column {
                MediaTabLabel("Videos", listOf(album), true, album.counting, album.cached)
                FolderHeader(album) {}
            }
        }
        compose.onNodeWithContentDescription("Counting Videos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Counting Trips", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Videos (40)").assertDoesNotExist()
        compose.onNodeWithText("40 items").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(items = files, counting = false) }
        compose.onNodeWithText("Videos (53)").assertIsDisplayed()
        compose.onNodeWithText("53 items").assertIsDisplayed()
        compose.onNodeWithContentDescription("Counting Videos").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(limit = 80) }
        compose.onNodeWithText("Videos (53)").assertIsDisplayed()
        compose.onNodeWithText("53 items").assertIsDisplayed()
    }
}
