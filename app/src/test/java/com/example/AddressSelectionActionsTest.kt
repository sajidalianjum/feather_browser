package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.ui.components.AddressSelectionActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The address bar's Copy / Cut / Paste strip. The Compose text field only offers its
 * floating selection toolbar for a long-press gesture, so these buttons are the
 * guaranteed way to copy or paste a URL.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class AddressSelectionActionsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun ClipboardManager.readText(): String? =
        primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    private fun clipboard(context: Context) =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    @Test
    fun copyUrl_copiesWholeField() {
        var value by mutableStateOf(TextFieldValue("https://local.softlitude.com/?port=8899"))
        var capturedContext: Context? = null

        composeTestRule.setContent {
            capturedContext = LocalContext.current
            AddressSelectionActions(
                text = value.text,
                selection = value.selection,
                onApply = { value = it }
            )
        }

        composeTestRule.onNodeWithTag("address_action_copy_url").performClick()

        composeTestRule.runOnIdle {
            assertEquals(
                "https://local.softlitude.com/?port=8899",
                clipboard(capturedContext!!).readText()
            )
        }
    }

    @Test
    fun copy_copiesOnlySelectedText() {
        var value by mutableStateOf(
            TextFieldValue("https://example.com/page", TextRange(8, 19))
        )
        var capturedContext: Context? = null

        composeTestRule.setContent {
            capturedContext = LocalContext.current
            AddressSelectionActions(
                text = value.text,
                selection = value.selection,
                onApply = { value = it }
            )
        }

        composeTestRule.onNodeWithTag("address_action_copy").performClick()

        composeTestRule.runOnIdle {
            assertEquals("example.com", clipboard(capturedContext!!).readText())
        }
    }

    @Test
    fun cut_removesSelectionAndCopiesIt() {
        var value by mutableStateOf(
            TextFieldValue("https://example.com/page", TextRange(8, 19))
        )
        var capturedContext: Context? = null

        composeTestRule.setContent {
            capturedContext = LocalContext.current
            AddressSelectionActions(
                text = value.text,
                selection = value.selection,
                onApply = { value = it }
            )
        }

        composeTestRule.onNodeWithTag("address_action_cut").performClick()

        composeTestRule.runOnIdle {
            assertEquals("https:///page", value.text)
            assertEquals(TextRange(8), value.selection)
            assertEquals("example.com", clipboard(capturedContext!!).readText())
        }
    }

    @Test
    fun paste_replacesSelectionWithClipboardText() {
        // Seed the clipboard before the strip composes: it samples the clipboard on show.
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        clipboard(context).setPrimaryClip(ClipData.newPlainText("URL", "pasted.example"))

        var value by mutableStateOf(TextFieldValue("go:", TextRange(3, 3)))

        composeTestRule.setContent {
            AddressSelectionActions(
                text = value.text,
                selection = value.selection,
                onApply = { value = it }
            )
        }

        composeTestRule.onNodeWithTag("address_action_paste").performClick()

        composeTestRule.runOnIdle {
            assertEquals("go:pasted.example", value.text)
            assertEquals(TextRange(17), value.selection)
        }
    }

    @Test
    fun selectAll_coversWholeField() {
        var value by mutableStateOf(TextFieldValue("https://example.com", TextRange(5)))

        composeTestRule.setContent {
            AddressSelectionActions(
                text = value.text,
                selection = value.selection,
                onApply = { value = it }
            )
        }

        composeTestRule.onNodeWithTag("address_action_select_all").performClick()

        composeTestRule.runOnIdle {
            assertEquals(TextRange(0, "https://example.com".length), value.selection)
        }
    }

    @Test
    fun cut_isInertWithoutSelection() {
        var value by mutableStateOf(TextFieldValue("https://example.com", TextRange(4)))

        composeTestRule.setContent {
            AddressSelectionActions(
                text = value.text,
                selection = value.selection,
                onApply = { value = it }
            )
        }

        composeTestRule.onNodeWithTag("address_action_cut").performClick()

        composeTestRule.runOnIdle {
            assertEquals("https://example.com", value.text)
            assertNotEquals(TextRange(0, 19), value.selection)
        }
    }
}
