package com.example.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Label applied to clipboard entries produced by the address / search bar. */
private const val ADDRESS_CLIP_LABEL = "URL"

/**
 * Reads the current clipboard text, or null when the clipboard is empty or holds
 * something that cannot be turned into text.
 */
fun readClipboardText(context: Context): String? {
    return try {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = manager?.primaryClip
        if (clip == null || clip.itemCount == 0) return null
        clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }
}

/**
 * Copies [text] to the clipboard. In private mode the clip is flagged as sensitive
 * (API 33+) so it is not offered in the system clipboard preview.
 */
fun copyToClipboard(
    context: Context,
    text: String,
    label: String = ADDRESS_CLIP_LABEL,
    isPrivateMode: Boolean = false
) {
    if (text.isBlank()) return
    try {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (isPrivateMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        manager.setPrimaryClip(clip)
        // Android 13+ shows its own clipboard confirmation overlay; a Toast would duplicate it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }
    } catch (_: Throwable) {
        // Clipboard access can be denied by the system; nothing useful to show the user.
    }
}

/**
 * Compact Copy / Cut / Paste / Select-all strip shown under the address bar while it is
 * being edited.
 *
 * The Compose text field only offers its floating selection toolbar for a long-press
 * gesture, and that toolbar anchors to the selection rect — which sits outside the pill
 * for long URLs. This strip gives the selection actions a stable, always-visible home.
 *
 * Buttons never take focus so the keyboard and the field selection stay put.
 */
@Composable
fun AddressSelectionActions(
    text: String,
    selection: TextRange,
    onApply: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    isPrivateMode: Boolean = false,
    enabled: Boolean = true
) {
    val context = LocalContext.current
    var clipboardText by remember { mutableStateOf<String?>(null) }

    // Re-read whenever the strip appears (start of editing) so "Paste" is accurate.
    LaunchedEffect(Unit) {
        clipboardText = readClipboardText(context)
    }

    val start = selection.min.coerceIn(0, text.length)
    val end = selection.max.coerceIn(0, text.length)
    val hasSelection = end > start
    val hasText = text.isNotBlank()
    val canPaste = enabled && !clipboardText.isNullOrBlank() && clipboardText!!.length <= 8192
    val everythingSelected = text.isNotEmpty() && start == 0 && end == text.length

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SelectionActionChip(
            icon = Icons.Filled.Link,
            label = "Copy URL",
            enabled = enabled && hasText,
            testTag = "address_action_copy_url",
            onClick = {
                copyToClipboard(context, text, isPrivateMode = isPrivateMode)
                clipboardText = text
            }
        )
        SelectionActionChip(
            icon = Icons.Filled.ContentCopy,
            label = "Copy",
            enabled = enabled && hasSelection,
            testTag = "address_action_copy",
            onClick = {
                val copied = text.substring(start, end)
                copyToClipboard(context, copied, isPrivateMode = isPrivateMode)
                clipboardText = copied
            }
        )
        SelectionActionChip(
            icon = Icons.Filled.ContentCut,
            label = "Cut",
            enabled = enabled && hasSelection,
            testTag = "address_action_cut",
            onClick = {
                val copied = text.substring(start, end)
                copyToClipboard(context, copied, isPrivateMode = isPrivateMode)
                clipboardText = copied
                val remaining = text.removeRange(start, end)
                onApply(TextFieldValue(remaining, TextRange(start)))
            }
        )
        SelectionActionChip(
            icon = Icons.Filled.ContentPaste,
            label = "Paste",
            enabled = canPaste,
            testTag = "address_action_paste",
            onClick = {
                val pasted = clipboardText ?: return@SelectionActionChip
                val updated = text.replaceRange(start, end, pasted)
                onApply(TextFieldValue(updated, TextRange(start + pasted.length)))
            }
        )
        SelectionActionChip(
            icon = Icons.Filled.SelectAll,
            label = "Select all",
            enabled = enabled && hasText && !everythingSelected,
            testTag = "address_action_select_all",
            onClick = {
                onApply(TextFieldValue(text, TextRange(0, text.length)))
            }
        )
    }
}

@Composable
private fun SelectionActionChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.85f else 0.4f),
        modifier = Modifier
            .height(32.dp)
            .focusProperties { canFocus = false }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
