package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.browser.UrlUtils
import com.example.browser.rememberFavicon
import com.example.data.model.BrowserTab
import com.example.ui.theme.FeatherDimensions
import com.example.ui.theme.PrivateModePurple

/**
 * Compact, horizontally scrolling tab strip that rides directly above the browser bar
 * and disappears with it while the page is scrolled down.
 *
 * Each chip is a single favicon-sized circle (no labels) so many pages fit on a phone
 * width; the active chip grows a small close badge. Long-pressing any chip opens the
 * full tab manager for bulk management.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactTabStrip(
    tabs: List<BrowserTab>,
    activeTabId: String,
    profileColor: Color,
    isPrivateMode: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onLongPressTab: (String) -> Unit,
    modifier: Modifier = Modifier,
    // Matches the tonal elevation of the bar the strip rides on, so there is no seam.
    containerColor: Color = MaterialTheme.colorScheme.surface
) {
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var hasPositionedInitialTab by remember { mutableStateOf(false) }

    // Keep the active page visible: jump on first composition, animate afterwards.
    LaunchedEffect(activeTabId, tabs.size) {
        val activeIndex = tabs.indexOfFirst { it.id == activeTabId }
        if (activeIndex < 0) return@LaunchedEffect
        if (!hasPositionedInitialTab) {
            listState.scrollToItem(activeIndex)
            hasPositionedInitialTab = true
        } else if (listState.layoutInfo.visibleItemsInfo.none { it.index == activeIndex }) {
            listState.animateScrollToItem(activeIndex)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(FeatherDimensions.TabStripHeight)
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("tab_strip"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(tabs, key = { it.id }) { tab ->
                    TabStripChip(
                        tab = tab,
                        isActive = tab.id == activeTabId,
                        profileColor = profileColor,
                        isPrivateMode = isPrivateMode,
                        onSelect = { onSelectTab(tab.id) },
                        onClose = { onCloseTab(tab.id) },
                        onLongPress = { onLongPressTab(tab.id) }
                    )
                }
            }

            // Only fade the edge that actually has more pages behind it.
            if (listState.canScrollBackward) {
                StripEdgeFade(start = true, color = containerColor)
            }
            if (listState.canScrollForward) {
                StripEdgeFade(start = false, color = containerColor)
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Box(
            modifier = Modifier
                .size(FeatherDimensions.TabChipSize)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNewTab()
                }
                .semantics { contentDescription = "New tab" }
                .testTag("tab_strip_new_tab"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabStripChip(
    tab: BrowserTab,
    isActive: Boolean,
    profileColor: Color,
    isPrivateMode: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onLongPress: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val label = remember(tab.url, tab.title) {
        when {
            tab.url.isBlank() || tab.url == "about:blank" -> "New Tab"
            else -> UrlUtils.extractDomain(tab.url).ifBlank { tab.title.ifBlank { "Tab" } }
        }
    }

    Box(modifier = Modifier.size(FeatherDimensions.TabChipSize)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    if (isActive) profileColor.copy(alpha = 0.22f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
                .border(
                    width = if (isActive) 2.dp else 1.dp,
                    color = if (isActive) profileColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = CircleShape
                )
                .combinedClickable(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect()
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress()
                    }
                )
                .semantics { contentDescription = "Switch to $label" }
                .testTag("tab_strip_chip_${tab.id}"),
            contentAlignment = Alignment.Center
        ) {
            TabStripIcon(tab = tab, isPrivateMode = isPrivateMode, profileColor = profileColor)
        }

        // Close affordance on the selected page only, matching the compact tab preview.
        // Other tabs can be closed from the tab manager (long-press any chip).
        if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClose()
                    }
                    .semantics { contentDescription = "Close $label" }
                    .testTag("tab_strip_close_${tab.id}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(10.dp)
                )
            }
        }
    }
}

@Composable
private fun TabStripIcon(
    tab: BrowserTab,
    isPrivateMode: Boolean,
    profileColor: Color
) {
    val isHome = tab.url.isBlank() || tab.url == "about:blank"
    if (isHome) {
        Icon(
            imageVector = Icons.Default.Home,
            contentDescription = null,
            tint = if (isPrivateMode) PrivateModePurple else profileColor,
            modifier = Modifier.size(16.dp)
        )
    } else {
        val domain = remember(tab.url) { UrlUtils.extractDomain(tab.url) }
        // Favicons are suppressed in private mode by the loader, so private tabs fall
        // back to a letter badge instead of revealing cached site icons.
        val faviconState = rememberFavicon(tab.url, tab.profileId, tab.isPrivate)
        val favicon = faviconState.value

        if (favicon != null) {
            Image(
                bitmap = favicon,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
            )
        } else {
            Text(
                text = domain.firstOrNull()?.uppercase() ?: "•",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (isPrivateMode) PrivateModePurple else profileColor
            )
        }
    }
}

@Composable
private fun BoxScope.StripEdgeFade(start: Boolean, color: Color) {
    Box(
        modifier = Modifier
            .align(if (start) Alignment.CenterStart else Alignment.CenterEnd)
            .fillMaxHeight()
            .width(12.dp)
            .background(
                Brush.horizontalGradient(
                    colors = if (start) {
                        listOf(color, color.copy(alpha = 0f))
                    } else {
                        listOf(color.copy(alpha = 0f), color)
                    }
                )
            )
    )
}
