package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.ActiveTabState
import com.example.browser.AppThemeMode
import com.example.browser.BrowserViewModel
import com.example.browser.UrlUtils
import com.example.privacy.UrlSanitizer
import com.example.ui.components.FindInPageBar
import com.example.ui.components.WebViewContainer

/**
 * Minimal browser chrome for links opened by other apps: one top toolbar plus
 * a single WebView. Deliberately has no dashboard, tab strip, bottom dock or
 * full-browser panels — the toolbar back arrow closes back to the calling app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactBrowserScreen(
    viewModel: BrowserViewModel,
    onClose: () -> Unit,
    onOpenFullBrowser: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTab by viewModel.activeTabState.collectAsStateWithLifecycle()
    val currentProfile by viewModel.currentProfile.collectAsStateWithLifecycle()
    val isFindInPageActive by viewModel.isFindInPageActive.collectAsStateWithLifecycle()
    val findQuery by viewModel.findQuery.collectAsStateWithLifecycle()
    val isCurrentUrlBookmarked by viewModel.isCurrentUrlBookmarked.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val isAdBlockEnabled by viewModel.isAdBlockEnabled.collectAsStateWithLifecycle()
    val blockThirdPartyCookies by viewModel.blockThirdPartyCookies.collectAsStateWithLifecycle()
    val httpsMode by viewModel.httpsMode.collectAsStateWithLifecycle()
    val enableBackgroundPlay by viewModel.enableBackgroundPlay.collectAsStateWithLifecycle()
    val stripTrackingParams by viewModel.stripTrackingParams.collectAsStateWithLifecycle()
    val sendPrivacySignals by viewModel.sendPrivacySignals.collectAsStateWithLifecycle()
    val hideCookieBanners by viewModel.hideCookieBanners.collectAsStateWithLifecycle()
    val pageTextZoom by viewModel.pageTextZoom.collectAsStateWithLifecycle()
    val profileIdentityVersion by viewModel.profileIdentityVersion.collectAsStateWithLifecycle()
    val adBlockExceptions by viewModel.adBlockExceptions.collectAsStateWithLifecycle()

    val whitelistedDomains = remember(adBlockExceptions) {
        adBlockExceptions.filter { it.isAdBlockDisabled }.map { it.domain }.toSet()
    }
    val systemInDark = isSystemInDarkTheme()
    val isDarkTheme = when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
        AppThemeMode.SYSTEM -> systemInDark
    }
    val browserProfileColor = try {
        Color(android.graphics.Color.parseColor(currentProfile?.colorHex ?: "#3B82F6"))
    } catch (e: Exception) {
        MaterialTheme.colorScheme.primary
    }
    val density = LocalDensity.current
    val navBarBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }

    var isAddressEditing by remember { mutableStateOf(false) }
    var isMenuExpanded by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    val currentUrl = activeTab?.url ?: ""
    val hasPage = currentUrl.isNotBlank() && currentUrl != "about:blank"

    // System Back walks the page history first; the toolbar arrow always closes.
    // While the overflow menu is open, let it consume Back to dismiss itself.
    BackHandler(enabled = !isMenuExpanded) {
        when {
            isFindInPageActive -> viewModel.closeFindInPage()
            isAddressEditing -> {
                isAddressEditing = false
                focusManager.clearFocus(force = true)
            }
            activeTab?.canGoBack == true -> viewModel.goBack()
            else -> onClose()
        }
    }

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
            )

            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                shadowElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("compact_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to app"
                            )
                        }

                        CompactAddressBar(
                            tab = activeTab,
                            isEditing = isAddressEditing,
                            onEditingChanged = { isAddressEditing = it },
                            stripTrackingParams = stripTrackingParams,
                            onNavigate = { url ->
                                isAddressEditing = false
                                focusManager.clearFocus(force = true)
                                viewModel.navigateTo(url)
                            },
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = {
                                if (activeTab?.isLoading == true) viewModel.stopLoading() else viewModel.reload()
                            },
                            enabled = hasPage
                        ) {
                            Icon(
                                imageVector = if (activeTab?.isLoading == true) Icons.Default.Close else Icons.Default.Refresh,
                                contentDescription = if (activeTab?.isLoading == true) "Stop loading" else "Reload page"
                            )
                        }

                        Box {
                            IconButton(onClick = { isMenuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More options")
                            }
                            DropdownMenu(
                                expanded = isMenuExpanded,
                                onDismissRequest = { isMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Open in full browser") },
                                    onClick = {
                                        isMenuExpanded = false
                                        onOpenFullBrowser(currentUrl)
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(if (isCurrentUrlBookmarked) "Remove bookmark" else "Add bookmark")
                                    },
                                    enabled = hasPage,
                                    onClick = {
                                        isMenuExpanded = false
                                        viewModel.toggleBookmarkCurrentUrl()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share page") },
                                    enabled = hasPage,
                                    onClick = {
                                        isMenuExpanded = false
                                        viewModel.shareCurrentPage()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Find in page") },
                                    enabled = hasPage,
                                    onClick = {
                                        isMenuExpanded = false
                                        viewModel.startFindInPage()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (activeTab?.isDesktopMode == true) "Mobile site" else "Desktop site")
                                    },
                                    enabled = hasPage,
                                    onClick = {
                                        isMenuExpanded = false
                                        viewModel.toggleDesktopMode()
                                    }
                                )
                            }
                        }
                    }

                    val isPageLoading = hasPage && activeTab?.isLoading == true &&
                        (activeTab?.progress ?: 0) in 1..99
                    val progressRatio = ((activeTab?.progress ?: 0) / 100f).coerceIn(0.08f, 1f)
                    val animatedProgress by animateFloatAsState(
                        targetValue = progressRatio,
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                        label = "compactLoadProgress"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    ) {
                        if (isPageLoading) {
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier.fillMaxSize(),
                                color = browserProfileColor,
                                trackColor = browserProfileColor.copy(alpha = 0.12f)
                            )
                        }
                    }

                    if (isFindInPageActive) {
                        FindInPageBar(
                            query = findQuery,
                            matchCurrent = activeTab?.searchMatchCurrent ?: 0,
                            matchTotal = activeTab?.searchMatchCount ?: 0,
                            onQueryChange = { viewModel.setFindQuery(it) },
                            onFindNext = { forward -> viewModel.findNext(forward) },
                            onClose = { viewModel.closeFindInPage() }
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        thickness = 1.dp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = navBarBottomDp)
            ) {
                WebViewContainer(
                    tabId = activeTab?.id ?: "",
                    initialUrl = currentUrl.ifBlank { "about:blank" },
                    isDesktopMode = activeTab?.isDesktopMode ?: false,
                    isAdBlockEnabled = isAdBlockEnabled,
                    whitelistedDomains = whitelistedDomains,
                    blockThirdPartyCookies = blockThirdPartyCookies,
                    enableBackgroundPlay = enableBackgroundPlay,
                    httpsMode = httpsMode,
                    isDarkTheme = isDarkTheme,
                    currentProfile = currentProfile,
                    viewModel = viewModel,
                    actions = viewModel.webViewActionEvent,
                    isActive = true,
                    isPrivate = false,
                    profileIdentityVersion = profileIdentityVersion,
                    stripTrackingParams = stripTrackingParams,
                    sendPrivacySignals = sendPrivacySignals,
                    hideCookieBanners = hideCookieBanners,
                    pageTextZoom = pageTextZoom,
                    isAddressBarEditing = isAddressEditing,
                    onDismissAddressBar = {
                        if (isAddressEditing) {
                            isAddressEditing = false
                            focusManager.clearFocus(force = true)
                        }
                    },
                    enableLinkContextMenu = false
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactAddressBar(
    tab: ActiveTabState?,
    isEditing: Boolean,
    onEditingChanged: (Boolean) -> Unit,
    stripTrackingParams: Boolean,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var text by remember { mutableStateOf(TextFieldValue(tab?.url ?: "")) }
    val shape = RoundedCornerShape(20.dp)

    LaunchedEffect(tab?.url) {
        if (!isEditing) text = TextFieldValue(tab?.url ?: "")
    }
    LaunchedEffect(isEditing) {
        if (isEditing) focusRequester.requestFocus()
    }

    val submit: () -> Unit = {
        val entered = text.text.trim()
        if (entered.isNotBlank()) {
            onEditingChanged(false)
            focusManager.clearFocus(force = true)
            onNavigate(entered)
        }
    }

    if (isEditing) {
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = TextStyle(
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Go,
                keyboardType = KeyboardType.Uri
            ),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            decorationBox = { innerTextField ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    innerTextField()
                }
            },
            modifier = modifier
                .height(40.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), shape)
                .focusRequester(focusRequester)
                .padding(horizontal = 12.dp)
                .testTag("compact_address_input")
        )
        return
    }

    val hasUrl = !tab?.url.isNullOrBlank() && tab?.url != "about:blank"
    val displayText = remember(tab?.url, tab?.title) {
        val domain = UrlUtils.extractDomain(tab?.url ?: "")
        domain.ifBlank { tab?.title ?: "" }
    }

    Row(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), shape)
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = ripple(bounded = true, radius = 20.dp),
                onClick = {
                    onEditingChanged(true)
                    text = TextFieldValue(tab?.url ?: "")
                },
                onLongClick = {
                    val raw = tab?.url
                    if (!raw.isNullOrBlank() && raw != "about:blank") {
                        val clean = UrlSanitizer.sanitize(raw, stripTrackingParams)
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("URL", clean))
                        Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                    }
                }
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasUrl) {
            Icon(
                imageVector = if (tab?.isSecure == true) Icons.Default.Lock else Icons.Default.LockOpen,
                contentDescription = if (tab?.isSecure == true) "Secure HTTPS" else "Insecure HTTP",
                tint = if (tab?.isSecure == true) Color(0xFF10B981) else Color(0xFFEF4444),
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = displayText,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Search or enter URL",
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
