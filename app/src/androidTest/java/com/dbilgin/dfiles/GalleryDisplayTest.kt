package com.dbilgin.dfiles

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.TabRow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.screens.FolderHeader
import com.dbilgin.dfiles.ui.screens.GalleryMediaTab
import com.dbilgin.dfiles.ui.screens.MediaTabLabel
import com.dbilgin.dfiles.ui.theme.DfilesTheme
import com.dbilgin.dfiles.ui.viewmodel.GalleryFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class GalleryDisplayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowTabsShowBothTotals() = checkTotals(1f)
    @Test fun largeTextKeepsBothTotalsVisible() = checkTotals(1.5f)

    private fun checkTotals(fontScale: Float) {
        val photo = FileItem("p.jpg", "/p.jpg", false, 1, 0, "jpg", "image/jpeg")
        val video = FileItem("v.mp4", "/v.mp4", false, 1, 0, "mp4", "video/mp4")
        val images = listOf(GalleryFolder("Photos", "/", List(12345) { photo }))
        val videos = listOf(GalleryFolder("Clips", "/", List(123) { video }))
        compose.setContent {
            DfilesTheme {
                val density = Density(LocalDensity.current.density, fontScale)
                CompositionLocalProvider(LocalDensity provides density) {
                    // A 336 dp screen leaves 240 dp between the storage and refresh buttons.
                    TabRow(selectedTabIndex = 0, modifier = Modifier.width(240.dp)) {
                        GalleryMediaTab(true, {}, Icons.Filled.Image) {
                            MediaTabLabel("Images", images, true, false, false)
                        }
                        GalleryMediaTab(false, {}, Icons.Filled.VideoLibrary) {
                            MediaTabLabel("Videos", videos, true, false, false)
                        }
                    }
                }
            }
        }
        for (label in listOf("Videos (123)", "Images (12345)")) {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            assertFalse(label, layout.didOverflowHeight)
            assertEquals(label, label.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        }
    }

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
