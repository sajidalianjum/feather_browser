package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.browser.UrlUtils

/**
 * Long-press sheet for the address / search pill, shown while NOT editing.
 *
 * Gives the current page URL the same copy / paste / share affordances a link inside a
 * web page already gets through [ContextMenuSheet].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddressActionsSheet(
    url: String,
    title: String? = null,
    isPrivateMode: Boolean = false,
    onCopyLink: (String) -> Unit,
    onPasteAndGo: (String) -> Unit,
    onShareLink: (String) -> Unit,
    onHardReload: (() -> Unit)? = null,
    onShowQrCode: ((String, String) -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val modalBottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    var clipboardText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        clipboardText = readClipboardText(context)
    }

    val domain = remember(url) { if (url.isNotBlank()) UrlUtils.extractDomain(url) else "" }
    val clip = clipboardText?.takeIf { it.isNotBlank() }
    val clipLooksLikeUrl = clip?.let {
        it.startsWith("http://", ignoreCase = true) ||
            it.startsWith("https://", ignoreCase = true) ||
            (!it.contains(" ") && it.contains("."))
    } == true

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalBottomSheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.testTag("address_actions_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(scrollState)
        ) {
            // Header preview: icon + title/domain + full URL
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Link,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title?.takeIf { it.isNotBlank() } ?: domain.ifBlank { "Address" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (url.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = url,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (onHardReload != null && url.isNotBlank()) {
                AddressActionItem(
                    icon = Icons.Default.Refresh,
                    title = "Hard reload",
                    subtitle = "Reload without cache",
                    testTag = "address_actions_hard_reload",
                    onClick = {
                        onDismiss()
                        onHardReload()
                    }
                )
            }

            AddressActionItem(
                icon = Icons.Outlined.ContentCopy,
                title = "Copy link",
                enabled = url.isNotBlank(),
                testTag = "address_actions_copy_link",
                onClick = {
                    onDismiss()
                    onCopyLink(url)
                }
            )

            AddressActionItem(
                icon = Icons.Outlined.ContentPaste,
                title = when {
                    clip == null -> "Paste"
                    clipLooksLikeUrl -> "Paste & go"
                    else -> "Paste & search"
                },
                subtitle = clip?.take(90),
                enabled = clip != null,
                testTag = "address_actions_paste",
                onClick = {
                    val pasted = clip ?: return@AddressActionItem
                    onDismiss()
                    onPasteAndGo(pasted)
                }
            )

            AddressActionItem(
                icon = Icons.Outlined.Share,
                title = "Share link",
                enabled = url.isNotBlank(),
                testTag = "address_actions_share_link",
                onClick = {
                    onDismiss()
                    onShareLink(url)
                }
            )

            if (onShowQrCode != null && url.isNotBlank()) {
                AddressActionItem(
                    icon = Icons.Outlined.QrCode2,
                    title = "Show QR code",
                    testTag = "address_actions_qr_code",
                    onClick = {
                        onDismiss()
                        onShowQrCode(url, title ?: "")
                    }
                )
            }

            if (isPrivateMode) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Private tab · content you copy is marked sensitive on Android 13+",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AddressActionItem(
    icon: ImageVector,
    title: String,
    testTag: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    subtitle: String? = null
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else contentColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null && subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
