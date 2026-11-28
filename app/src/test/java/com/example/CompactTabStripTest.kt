package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.data.model.BrowserTab
import com.example.ui.components.CompactTabStrip
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class CompactTabStripTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun tab(
        id: String,
        url: String = "",
        title: String = "New Tab",
        isPrivate: Boolean = false
    ) = BrowserTab(
        id = id,
        profileId = if (isPrivate) "private_session" else "default_personal",
        url = url,
        title = title,
        isPrivate = isPrivate
    )

    @Test
    fun chips_select_close_and_openNewTab() {
        // Private/blank URLs keep the test offline: the favicon loader short-circuits
        // before touching the network.
        val tabs = listOf(
            tab("a"),
            tab("b", url = "https://example.com", title = "Example", isPrivate = true),
            tab("c")
        )
        var selected: String? = null
        var closed: String? = null
        var newTab = false
        var longPressed: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                CompactTabStrip(
                    tabs = tabs,
                    activeTabId = "b",
                    profileColor = Color(0xFF3B82F6),
                    isPrivateMode = false,
                    onSelectTab = { selected = it },
                    onCloseTab = { closed = it },
                    onNewTab = { newTab = true },
                    onLongPressTab = { longPressed = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("tab_strip").assertExists()

        composeTestRule.onNodeWithTag("tab_strip_chip_a").performClick()
        assertEquals("a", selected)

        // The close badge belongs to the active chip only.
        composeTestRule.onNodeWithTag("tab_strip_close_a").assertDoesNotExist()
        composeTestRule.onNodeWithTag("tab_strip_close_b").performClick()
        assertEquals("b", closed)

        composeTestRule.onNodeWithTag("tab_strip_new_tab").performClick()
        assertTrue(newTab)

        composeTestRule.onNodeWithTag("tab_strip_chip_c").performTouchInput { longClick() }
        assertEquals("c", longPressed)
    }
}
