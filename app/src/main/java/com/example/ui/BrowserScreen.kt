package com.example.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.browser.*
import com.example.data.model.*
import com.example.media.MediaSessionManager
import com.example.ui.components.*
import com.example.ui.theme.FeatherDimensions
import com.example.ui.theme.PrivateModePurple
import kotlinx.coroutines.delay

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    modifier: Modifier = Modifier
) {
    val activeTabState by viewModel.activeTabState.collectAsStateWithLifecycle()
    val activeTabOpenedFromAnother by viewModel.activeTabOpenedFromAnother.collectAsStateWithLifecycle()
    val currentProfile by viewModel.currentProfile.collectAsStateWithLifecycle()
    val isPrivateMode by viewModel.isPrivateMode.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val currentTabs by viewModel.currentTabs.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val isBookmarked by viewModel.isCurrentUrlBookmarked.collectAsStateWithLifecycle()
    val activeSheet by viewModel.activeSheet.collectAsStateWithLifecycle()
    val isFindInPageActive by viewModel.isFindInPageActive.collectAsStateWithLifecycle()
    val findQuery by viewModel.findQuery.collectAsStateWithLifecycle()
    val isBarsVisible by viewModel.isBarsVisible.collectAsStateWithLifecycle()
    val contextMenuData by viewModel.contextMenuData.collectAsStateWithLifecycle()
    val toolbarPosition by viewModel.toolbarPosition.collectAsStateWithLifecycle()
    val readerArticle by viewModel.readerArticle.collectAsStateWithLifecycle()
    val readerTheme by viewModel.readerTheme.collectAsStateWithLifecycle()
    val readerFontSize by viewModel.readerFontSize.collectAsStateWithLifecycle()
    val readerIsSerif by viewModel.readerIsSerif.collectAsStateWithLifecycle()
    var isAddressBarEditing by remember { mutableStateOf(false) }

    // Settings
    val searchEngine by viewModel.searchEngine.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val useMaterialYou by viewModel.useMaterialYou.collectAsStateWithLifecycle()
    val newTabStyle by viewModel.newTabStyle.collectAsStateWithLifecycle()
    val isAdBlockEnabled by viewModel.isAdBlockEnabled.collectAsStateWithLifecycle()
    val blockThirdPartyCookies by viewModel.blockThirdPartyCookies.collectAsStateWithLifecycle()
    val httpsMode by viewModel.httpsMode.collectAsStateWithLifecycle()
    val enableBackgroundPlay by viewModel.enableBackgroundPlay.collectAsStateWithLifecycle()
    val profileIdentityVersion by viewModel.profileIdentityVersion.collectAsStateWithLifecycle()
    val downloadProvider by viewModel.downloadProvider.collectAsStateWithLifecycle()
    val isWeatherEnabled by viewModel.isWeatherOnNewTab.collectAsStateWithLifecycle()
    val isWeatherFahrenheit by viewModel.isWeatherFahrenheit.collectAsStateWithLifecycle()
    val weatherUiState by viewModel.weatherUiState.collectAsStateWithLifecycle()
    val adBlockExceptions by viewModel.adBlockExceptions.collectAsStateWithLifecycle()
    val quickShortcuts by viewModel.quickShortcuts.collectAsStateWithLifecycle()
    val stripTrackingParams by viewModel.stripTrackingParams.collectAsStateWithLifecycle()
    val sendPrivacySignals by viewModel.sendPrivacySignals.collectAsStateWithLifecycle()
    val hideCookieBanners by viewModel.hideCookieBanners.collectAsStateWithLifecycle()
    val pageTextZoom by viewModel.pageTextZoom.collectAsStateWithLifecycle()
    val hibernatedTabIds by viewModel.hibernatedTabIds.collectAsStateWithLifecycle()
    val tabUnloadTimeoutMinutes by viewModel.tabUnloadTimeoutMinutes.collectAsStateWithLifecycle()
    val maxLiveTabs by viewModel.maxLiveTabs.collectAsStateWithLifecycle()
    val unloadInBatterySaver by viewModel.unloadInBatterySaver.collectAsStateWithLifecycle()
    val canReopenClosedTab by viewModel.canReopenClosedTab.collectAsStateWithLifecycle()
    val pendingUnlockProfile by viewModel.pendingUnlockProfile.collectAsStateWithLifecycle()
    val activeMediaTabId by MediaSessionManager.activeMediaTabId.collectAsStateWithLifecycle()

    var showMenuSheet by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var qrCodePayload by remember { mutableStateOf<Pair<String, String>?>(null) }

    val authContext = LocalContext.current
    val pendingProfileRef by rememberUpdatedState(pendingUnlockProfile)
    val deviceAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = pendingProfileRef ?: return@rememberLauncherForActivityResult
        viewModel.onProfileUnlockResult(target.id, result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingUnlockProfile?.id) {
        val target = pendingUnlockProfile ?: return@LaunchedEffect
        val keyguard = authContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard == null || !keyguard.isDeviceSecure) {
            // If user removed their Android screen lock after locking a profile, unlock gracefully
            viewModel.onProfileUnlockResult(target.id, true)
            return@LaunchedEffect
        }
        @Suppress("DEPRECATION")
        val confirmIntent = keyguard.createConfirmDeviceCredentialIntent(
            "Unlock ${target.displayName}",
            "Authenticate with your device PIN, pattern, or biometric to open this isolated profile."
        )
        if (confirmIntent != null) {
            try {
                deviceAuthLauncher.launch(confirmIntent)
            } catch (_: Exception) {
                viewModel.onProfileUnlockResult(target.id, false)
            }
        } else {
            viewModel.onProfileUnlockResult(target.id, true)
        }
    }

    LaunchedEffect(activeSheet == ActiveSheet.DOWNLOADS) {
        if (activeSheet == ActiveSheet.DOWNLOADS) {
            while (true) {
                viewModel.refreshDownloadStates()
                delay(1500)
            }
        }
    }

    // Hibernate idle background tabs once a minute. On battery saver the ViewModel
    // shortens the timeout and lowers the live-tab cap automatically. This keeps ticking
    // while the browser is in the background on purpose: eviction releases the WebView
    // natively (see BrowserViewModel.releaseHibernatedWebViews), so the memory is returned
    // even though Compose is not recomposing. Only the placeholder rendering waits for the
    // user to come back.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            // A periodic maintenance tick must never be able to crash the browser.
            runCatching { viewModel.evictIdleTabs() }
        }
    }

    // Android's own memory-pressure callbacks: free background WebViews before the
    // system kills the process, so the tab rows survive and reload on demand. Like the
    // periodic tick, this works while the process is backgrounded.
    LaunchedEffect(Unit) {
        com.example.browser.MemoryPressureRelay.events.collect { level ->
            runCatching {
                viewModel.evictIdleTabs(
                    aggressive = level >= com.example.browser.MemoryPressureRelay.LEVEL_CRITICAL
                )
            }
        }
    }

    val whitelistedDomains = remember(adBlockExceptions) {
        adBlockExceptions.filter { it.isAdBlockDisabled }.map { it.domain }.toSet()
    }

    val currentUrl = activeTabState?.url ?: ""
    val isHome = currentUrl.isBlank() || currentUrl == "about:blank"
    val isSiteWhitelisted = remember(currentUrl, whitelistedDomains) {
        val domain = UrlUtils.extractDomain(currentUrl)
        whitelistedDomains.any { UrlUtils.isSameOrSubdomain(domain, it) }
    }

    // Compact tab strip that rides with the address bar / bottom dock. It stays hidden
    // for a single tab (nothing to switch between) and while Find in Page owns the bar.
    val showTabStrip = currentTabs.size >= 2 && !isFindInPageActive
    val browserProfileColor = if (isPrivateMode) {
        PrivateModePurple
    } else {
        try {
            Color(android.graphics.Color.parseColor(currentProfile?.colorHex ?: "#3B82F6"))
        } catch (e: Exception) {
            MaterialTheme.colorScheme.primary
        }
    }
    val onTabStripClose: (String) -> Unit = { tabId -> viewModel.closeTab(tabId) }

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val dismissAddressBar: () -> Unit = {
        if (isAddressBarEditing) {
            isAddressBarEditing = false
            focusManager.clearFocus(force = true)
        }
    }

    val onTabStripSelect: (String) -> Unit = { tabId ->
        dismissAddressBar()
        viewModel.selectTab(tabId, autoDismiss = false)
    }
    val onTabStripNew: () -> Unit = {
        dismissAddressBar()
        viewModel.createNewTab(autoDismiss = false)
    }
    val onTabStripLongPress: (String) -> Unit = {
        dismissAddressBar()
        viewModel.openSheet(ActiveSheet.TABS)
    }

    // Chrome-style Back: a tab opened from another tab closes on Back once its
    // history is exhausted, returning to the page that opened it.
    val onBackPressed: () -> Unit = {
        if (activeTabState?.canGoBack == true) viewModel.goBack()
        else viewModel.closeActiveTabIfOpenedFromAnother()
    }
    val canGoBackOrCloseOpenedTab = activeTabState?.canGoBack == true || activeTabOpenedFromAnother

    // Holding Back lists the pages behind this one, so a long chain (for example
    // 30 items opened from one list) can be skipped in a single tap.
    val onBackHistoryPressed: () -> Unit = {
        if (activeTabState?.canGoBack == true) {
            viewModel.openSheet(ActiveSheet.BACK_HISTORY)
        }
    }

    LaunchedEffect(activeSheet) {
        if (activeSheet != ActiveSheet.NONE) {
            dismissAddressBar()
        }
    }

    val systemInDark = isSystemInDarkTheme()
    val isDarkTheme = when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
        AppThemeMode.SYSTEM -> systemInDark
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Hardware back press handling for main browser
        BackHandler(enabled = activeSheet == ActiveSheet.NONE) {
            if (isAddressBarEditing) {
                dismissAddressBar()
            } else if (isFindInPageActive) {
                viewModel.closeFindInPage()
            } else if (activeTabState?.canGoBack == true) {
                viewModel.goBack()
            } else if (viewModel.closeActiveTabIfOpenedFromAnother()) {
                // Back closed a tab that was opened from another tab (target=_blank,
                // window.open, "open in new tab") and activated its opener.
            } else if (!isHome) {
                viewModel.goHome()
            } else {
                // An empty/new-tab browser should still obey Android back
                // instead of consuming the gesture with no visible effect.
                (context as? android.app.Activity)?.finish()
            }
        }

        Scaffold(
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    // Persistent Status Bar protection area: Keeps phone status bar visible at all times
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                    )

                    if (toolbarPosition == ToolbarPosition.TOP) {
                        AnimatedVisibility(
                            visible = isBarsVisible || isHome || isFindInPageActive || isAddressBarEditing,
                            enter = slideInVertically(
                                initialOffsetY = { -it },
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                            ),
                            exit = slideOutVertically(
                                targetOffsetY = { -it },
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                            )
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 2.dp,
                                shadowElevation = 3.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    if (showTabStrip) {
                                        CompactTabStrip(
                                            tabs = currentTabs,
                                            activeTabId = activeTabState?.id ?: "",
                                            profileColor = browserProfileColor,
                                            isPrivateMode = isPrivateMode,
                                            onSelectTab = onTabStripSelect,
                                            onCloseTab = onTabStripClose,
                                            onNewTab = onTabStripNew,
                                            onLongPressTab = onTabStripLongPress,
                                            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
                                        )
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                            thickness = 0.5.dp
                                        )
                                    }

                                    if (isFindInPageActive) {
                                        FindInPageBar(
                                            query = findQuery,
                                            matchCurrent = activeTabState?.searchMatchCurrent ?: 0,
                                            matchTotal = activeTabState?.searchMatchCount ?: 0,
                                            onQueryChange = { viewModel.setFindQuery(it) },
                                            onFindNext = { forward -> viewModel.findNext(forward) },
                                            onClose = { viewModel.closeFindInPage() }
                                        )
                                    } else {
                                        // Top URL Bar
                                        AddressBar(
                                            activeTab = activeTabState,
                                            currentProfile = currentProfile,
                                            isPrivateMode = isPrivateMode,
                                            tabCount = currentTabs.size,
                                            isBookmarked = isBookmarked,
                                            searchEngine = searchEngine,
                                            isEditingExternally = isAddressBarEditing,
                                            isBottomPosition = false,
                                            onOpenReaderMode = { viewModel.openReaderMode() },
                                            onEditingChanged = { isAddressBarEditing = it },
                                            onShowQrCode = { url, title ->
                                                val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(url, stripTrackingParams)
                                                if (cleanUrl.isNotBlank()) qrCodePayload = cleanUrl to title
                                            },
                                            onNavigate = {
                                                focusManager.clearFocus(force = true)
                                                viewModel.navigateTo(it)
                                            },
                                            onReload = { viewModel.reload() },
                                            onHardReload = { viewModel.hardReload() },
                                            onStop = { viewModel.stopLoading() },
                                            onToggleBookmark = { viewModel.toggleBookmarkCurrentUrl() },
                                            onOpenTabs = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.TABS) },
                                            onOpenProfiles = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PROFILES) },
                                            onOpenPrivacyShield = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PRIVACY_SHIELD) },
                                            onOpenMenu = { dismissAddressBar(); showMenuSheet = true },
                                            onGoHome = { dismissAddressBar(); viewModel.goHome() },
                                            onSwipeTab = { next -> viewModel.switchAdjacentTab(next) },
                                            stripTrackingParams = stripTrackingParams,
                                            localBookmarks = bookmarks,
                                            localHistory = history
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Bottom toolbar mode: topBar hosts status bar, plus FindInPage if active
                        AnimatedVisibility(
                            visible = isFindInPageActive,
                            enter = slideInVertically(
                                initialOffsetY = { -it },
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                            ),
                            exit = slideOutVertically(
                                targetOffsetY = { -it },
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                            )
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 2.dp,
                                shadowElevation = 3.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FindInPageBar(
                                    query = findQuery,
                                    matchCurrent = activeTabState?.searchMatchCurrent ?: 0,
                                    matchTotal = activeTabState?.searchMatchCount ?: 0,
                                    onQueryChange = { viewModel.setFindQuery(it) },
                                    onFindNext = { forward -> viewModel.findNext(forward) },
                                    onClose = { viewModel.closeFindInPage() }
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = !isFindInPageActive && (isBarsVisible || isHome || isAddressBarEditing),
                    enter = slideInVertically(
                        initialOffsetY = { it },
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                    ),
                    exit = slideOutVertically(
                        targetOffsetY = { it },
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                    )
                ) {
                    if (toolbarPosition == ToolbarPosition.BOTTOM) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (showTabStrip) {
                                CompactTabStrip(
                                    tabs = currentTabs,
                                    activeTabId = activeTabState?.id ?: "",
                                    profileColor = browserProfileColor,
                                    isPrivateMode = isPrivateMode,
                                    onSelectTab = onTabStripSelect,
                                    onCloseTab = onTabStripClose,
                                    onNewTab = onTabStripNew,
                                    onLongPressTab = onTabStripLongPress,
                                    containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
                                )
                            }
                            UnifiedBottomCommandBar(
                                activeTab = activeTabState,
                                currentProfile = currentProfile,
                                isPrivateMode = isPrivateMode,
                                tabCount = currentTabs.size,
                                canGoBack = canGoBackOrCloseOpenedTab,
                                canGoForward = activeTabState?.canGoForward == true,
                                isBookmarked = isBookmarked,
                                searchEngine = searchEngine,
                                isEditingExternally = isAddressBarEditing,
                                onGoBack = onBackPressed,
                                onGoBackLongClick = onBackHistoryPressed,
                                onGoForward = { viewModel.goForward() },
                                onGoHome = { dismissAddressBar(); viewModel.goHome() },
                                onOpenTabs = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.TABS) },
                                onOpenMenu = { dismissAddressBar(); showMenuSheet = true },
                                onOpenPrivacyShield = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PRIVACY_SHIELD) },
                                onOpenProfiles = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PROFILES) },
                                onNavigate = {
                                    focusManager.clearFocus(force = true)
                                    viewModel.navigateTo(it)
                                },
                                onReload = { viewModel.reload() },
                                onHardReload = { viewModel.hardReload() },
                                onStop = { viewModel.stopLoading() },
                                onToggleBookmark = { viewModel.toggleBookmarkCurrentUrl() },
                                onEditingChanged = { isAddressBarEditing = it },
                                onShowQrCode = { url, title ->
                                    val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(url, stripTrackingParams)
                                    if (cleanUrl.isNotBlank()) qrCodePayload = cleanUrl to title
                                },
                                onOpenReaderMode = { viewModel.openReaderMode() },
                                onSwipeTab = { next -> viewModel.switchAdjacentTab(next) },
                                stripTrackingParams = stripTrackingParams,
                                localBookmarks = bookmarks,
                                localHistory = history
                            )
                        }
                    } else {
                        BrowserBottomBar(
                            canGoBack = canGoBackOrCloseOpenedTab,
                            canGoForward = activeTabState?.canGoForward == true,
                            tabCount = currentTabs.size,
                            isPrivateMode = isPrivateMode,
                            currentProfile = currentProfile,
                            onGoBack = onBackPressed,
                            onGoBackLongClick = onBackHistoryPressed,
                            onGoForward = { viewModel.goForward() },
                            onGoHome = { dismissAddressBar(); viewModel.goHome() },
                            onOpenTabs = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.TABS) },
                            onOpenProfiles = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PROFILES) },
                            onNextProfile = { viewModel.switchToNextProfile() },
                            onPrevProfile = { viewModel.switchToPrevProfile() },
                            onOpenMenu = { dismissAddressBar(); showMenuSheet = true }
                        )
                    }
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            val activeTabId = activeTabState?.id ?: ""
            val activeTabProfileId = activeTabState?.profileId
            val activeTabUrl = activeTabState?.url
            val activeTabTitle = activeTabState?.title
            val activeTabIsDesktop = activeTabState?.isDesktopMode
            val activeTabIsPrivate = activeTabState?.isPrivate

            val openTabs = remember(
                currentTabs,
                activeTabId,
                activeTabUrl,
                activeTabTitle,
                activeTabIsDesktop,
                activeTabIsPrivate
            ) {
                val map = linkedMapOf<String, BrowserTab>()
                currentTabs.forEach { tab ->
                    if (tab.id == activeTabId && activeTabUrl != null) {
                        map[tab.id] = tab.copy(
                            url = activeTabUrl,
                            title = activeTabTitle ?: tab.title,
                            isDesktopMode = activeTabIsDesktop ?: tab.isDesktopMode,
                            isPrivate = activeTabIsPrivate ?: tab.isPrivate
                        )
                    } else {
                        map[tab.id] = tab
                    }
                }
                if (activeTabId.isNotBlank() && !map.containsKey(activeTabId)) {
                    map[activeTabId] = BrowserTab(
                        id = activeTabId,
                        profileId = activeTabProfileId ?: "default",
                        url = activeTabUrl ?: "",
                        title = activeTabTitle ?: "New Tab",
                        isDesktopMode = activeTabIsDesktop ?: false,
                        isPrivate = activeTabIsPrivate ?: false
                    )
                }
                map.values.toList()
            }

            // Keep status bar and navigation bar insets cleanly separated from web content
            // so web page elements (like YouTube's bottom navigation menu) never collide with browser toolbars.
            // Decoupled from intermediate frame-by-frame innerPadding animations so WebView does NOT thrash layout
            // or trigger progressive space reclamation during scroll or address bar dismiss.
            val density = androidx.compose.ui.platform.LocalDensity.current
            val statusBarTopDp = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
            val navBarBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            val areBarsVisible = isBarsVisible || isHome || isFindInPageActive || isAddressBarEditing
            // The strip is part of the animated bar, so it only claims space while that bar is shown.
            val tabStripPadding = if (showTabStrip && areBarsVisible) FeatherDimensions.TabStripHeight else 0.dp

            val effectiveTopPadding = when {
                isFindInPageActive -> statusBarTopDp + 56.dp
                toolbarPosition == ToolbarPosition.TOP ->
                    (if (areBarsVisible) statusBarTopDp + 56.dp else statusBarTopDp) + tabStripPadding
                else -> statusBarTopDp
            }
            val effectiveBottomPadding = when {
                toolbarPosition == ToolbarPosition.BOTTOM ->
                    if (areBarsVisible && !isFindInPageActive) navBarBottomDp + 56.dp + tabStripPadding else 0.dp
                toolbarPosition == ToolbarPosition.TOP -> if (areBarsVisible) navBarBottomDp + 48.dp else 0.dp
                else -> 0.dp
            }

            // The soft keyboard is part of the visible area, not an overlay we can ignore: the
            // activity is edge-to-edge (enableEdgeToEdge in MainActivity), which makes
            // android:windowSoftInputMode="adjustResize" inert, so nothing resizes the WebView
            // unless we do it here. Without this, pages whose composer/input sits at the bottom
            // (chats, forms) stay hidden behind the IME.
            //
            // While the address bar itself is being edited the dock already lifts above the
            // keyboard (see UnifiedBottomCommandBar) and the page must not reflow underneath it,
            // so the IME inset only applies when the keyboard belongs to in-page content.
            val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }
            val imeContentPadding = if (isAddressBarEditing) 0.dp else imeBottomDp
            // maxOf (not sum): the IME covers the navigation bar, so the two insets overlap.
            // It also keeps API 29 and below safe, where WindowInsets.ime falls back to the
            // system-window bottom inset (the nav bar height while the keyboard is closed).
            val contentBottomPadding = maxOf(effectiveBottomPadding, imeContentPadding)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = effectiveTopPadding, bottom = contentBottomPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Tabs that have been hibernated keep their Room row and reload on selection;
                // only the tabs that are active or recently used hold a live WebView.
                for (tab in openTabs) {
                    val isActive = (tab.id == activeTabId && !isHome)
                    val isHibernated = tab.id in hibernatedTabIds && tab.id != activeTabId
                    key(tab.id) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(if (isActive) 1f else 0f)
                                .then(
                                    if (!isActive) Modifier.pointerInput(Unit) {} else Modifier
                                )
                        ) {
                            if (isHibernated) {
                                // Cheap placeholder instead of a live WebView. It sits under
                                // the active page and is replaced by the real view as soon as
                                // the tab is selected (eviction never includes the active tab).
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.background)
                                )
                            } else {
                                WebViewContainer(
                                    tabId = tab.id,
                                    initialUrl = tab.url,
                                    isDesktopMode = tab.isDesktopMode,
                                    isAdBlockEnabled = isAdBlockEnabled,
                                    whitelistedDomains = whitelistedDomains,
                                    blockThirdPartyCookies = blockThirdPartyCookies,
                                    enableBackgroundPlay = enableBackgroundPlay,
                                    httpsMode = httpsMode,
                                    isDarkTheme = isDarkTheme,
                                    currentProfile = currentProfile,
                                    viewModel = viewModel,
                                    actions = viewModel.webViewActionEvent,
                                    isActive = isActive,
                                    isPrivate = tab.isPrivate,
                                    profileIdentityVersion = profileIdentityVersion,
                                    stripTrackingParams = stripTrackingParams,
                                    sendPrivacySignals = sendPrivacySignals,
                                    hideCookieBanners = hideCookieBanners,
                                    pageTextZoom = pageTextZoom,
                                    isAddressBarEditing = isAddressBarEditing,
                                    onDismissAddressBar = {
                                        if (isAddressBarEditing) {
                                            isAddressBarEditing = false
                                            focusManager.clearFocus(force = true)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (isHome) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(10f)
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        NewTabPage(
                            currentProfile = currentProfile,
                            isPrivateMode = isPrivateMode,
                            searchEngine = searchEngine,
                            bookmarks = bookmarks,
                            shortcuts = quickShortcuts,
                            newTabStyle = newTabStyle,
                            weatherState = weatherUiState,
                            isWeatherEnabled = isWeatherEnabled,
                            isWeatherFahrenheit = isWeatherFahrenheit,
                            onRefreshWeather = { viewModel.refreshWeather(forceNetwork = true) },
                            onNavigate = { viewModel.navigateTo(it) },
                            onAddShortcut = { title, url -> viewModel.addQuickShortcut(title, url) },
                            onEditShortcut = { id, title, url -> viewModel.editQuickShortcut(id, title, url) },
                            onRemoveShortcut = { id -> viewModel.removeQuickShortcut(id) },
                            onOpenProfiles = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PROFILES) },
                            onOpenPrivacyShield = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PRIVACY_SHIELD) },
                            onOpenBookmarks = { viewModel.openSheet(ActiveSheet.BOOKMARKS) },
                            onOpenHistory = { viewModel.openSheet(ActiveSheet.HISTORY) },
                            onOpenDownloads = { viewModel.openSheet(ActiveSheet.DOWNLOADS) }
                        )
                    }
                }
            }
        }

        // Full Screen Overlay Sheets (Keeps underlying WebViews alive and unpaused)
        AnimatedVisibility(
            visible = activeSheet == ActiveSheet.TABS,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 4 }
        ) {
            BackHandler(enabled = true) {
                viewModel.dismissSheet()
            }
            TabsManagerScreen(
                tabs = currentTabs,
                activeTabId = activeTabState?.id ?: "",
                currentProfile = currentProfile,
                isPrivateMode = isPrivateMode,
                profiles = profiles,
                onSelectProfile = { viewModel.switchProfile(it) },
                onSelectTab = { viewModel.selectTab(it) },
                onCloseTab = { viewModel.closeTab(it) },
                onNewTab = { viewModel.createNewTab() },
                onCloseAllTabs = { viewModel.closeAllTabs() },
                onTogglePrivateMode = { viewModel.togglePrivateMode() },
                canReopenClosedTab = canReopenClosedTab,
                onReopenClosedTab = { viewModel.reopenLastClosedTab() },
                hibernatedTabIds = hibernatedTabIds,
                onDismiss = { viewModel.dismissSheet() },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = activeSheet == ActiveSheet.SETTINGS,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 4 }
        ) {
            BackHandler(enabled = true) {
                viewModel.dismissSheet()
            }
            SettingsScreen(
                searchEngine = searchEngine,
                onSearchEngineChange = { viewModel.setSearchEngine(it) },
                themeMode = themeMode,
                onThemeModeChange = { viewModel.setThemeMode(it) },
                useMaterialYou = useMaterialYou,
                onToggleMaterialYou = { viewModel.setUseMaterialYou(it) },
                newTabStyle = newTabStyle,
                onNewTabStyleChange = { viewModel.setNewTabStyle(it) },
                toolbarPosition = toolbarPosition,
                onToolbarPositionChange = { viewModel.setToolbarPosition(it) },
                isWeatherEnabled = isWeatherEnabled,
                onToggleWeather = { viewModel.setWeatherOnNewTab(it) },
                isWeatherFahrenheit = isWeatherFahrenheit,
                onToggleWeatherFahrenheit = { viewModel.setWeatherFahrenheit(it) },
                isAdBlockEnabled = isAdBlockEnabled,
                onToggleAdBlock = { viewModel.setAdBlockEnabled(it) },
                blockThirdPartyCookies = blockThirdPartyCookies,
                onToggleBlockThirdPartyCookies = { viewModel.setBlockThirdPartyCookies(it) },
                httpsMode = httpsMode,
                onHttpsModeChange = { viewModel.setHttpsMode(it) },
                enableBackgroundPlay = enableBackgroundPlay,
                onToggleBackgroundPlay = { viewModel.setBackgroundPlay(it) },
                downloadProvider = downloadProvider,
                onDownloadProviderChange = { viewModel.setDownloadProvider(it) },
                stripTrackingParams = stripTrackingParams,
                onToggleStripTrackingParams = { viewModel.setStripTrackingParams(it) },
                sendPrivacySignals = sendPrivacySignals,
                onToggleSendPrivacySignals = { viewModel.setSendPrivacySignals(it) },
                hideCookieBanners = hideCookieBanners,
                onToggleHideCookieBanners = { viewModel.setHideCookieBanners(it) },
                pageTextZoom = pageTextZoom,
                onPageTextZoomChange = { viewModel.setPageTextZoom(it) },
                tabUnloadTimeoutMinutes = tabUnloadTimeoutMinutes,
                onTabUnloadTimeoutChange = { viewModel.setTabUnloadTimeoutMinutes(it) },
                maxLiveTabs = maxLiveTabs,
                onMaxLiveTabsChange = { viewModel.setMaxLiveTabs(it) },
                unloadInBatterySaver = unloadInBatterySaver,
                onToggleUnloadInBatterySaver = { viewModel.setUnloadInBatterySaver(it) },
                onOpenRepository = {
                    val repoUrl = "https://github.com/aanneion/feather_browser"
                    viewModel.dismissSheet()
                    if (activeTabState?.url.isNullOrBlank() || activeTabState?.url == "about:blank") {
                        viewModel.navigateTo(repoUrl)
                    } else {
                        viewModel.openLinkInNewTab(url = repoUrl, openInBackground = false, isPrivate = isPrivateMode)
                    }
                },
                onOpenClearData = { showClearDataDialog = true },
                onDismiss = { viewModel.dismissSheet() },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = activeSheet == ActiveSheet.BOOKMARKS,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 4 }
        ) {
            BackHandler(enabled = true) {
                viewModel.dismissSheet()
            }
            BookmarksScreen(
                bookmarks = bookmarks,
                profileName = currentProfile?.displayName ?: "Personal",
                onNavigate = {
                    viewModel.navigateTo(it)
                    viewModel.dismissSheet()
                },
                onDeleteBookmark = { viewModel.deleteBookmark(it) },
                onUpdateBookmark = { viewModel.updateBookmark(it) },
                onExportBookmarks = {
                    viewModel.exportBookmarksHtml(currentProfile?.displayName ?: "Feather")
                },
                onImportBookmarks = { content ->
                    viewModel.importBookmarks(content) { count ->
                        Toast.makeText(context, "Imported $count bookmarks successfully", Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { viewModel.dismissSheet() },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = activeSheet == ActiveSheet.HISTORY,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 4 }
        ) {
            BackHandler(enabled = true) {
                viewModel.dismissSheet()
            }
            HistoryScreen(
                history = history,
                profileName = currentProfile?.displayName ?: "Personal",
                onNavigate = {
                    viewModel.navigateTo(it)
                    viewModel.dismissSheet()
                },
                onDeleteHistoryItem = { viewModel.deleteHistoryItem(it) },
                onClearAllHistory = { viewModel.clearAllHistory() },
                onDismiss = { viewModel.dismissSheet() },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = activeSheet == ActiveSheet.DOWNLOADS,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 4 }
        ) {
            BackHandler(enabled = true) {
                viewModel.dismissSheet()
            }
            DownloadsScreen(
                downloads = downloads,
                onOpenFile = { viewModel.openDownloadedFile(it) },
                onDeleteDownload = { viewModel.deleteDownloadItem(it) },
                onDismiss = { viewModel.dismissSheet() },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = activeSheet == ActiveSheet.READER_MODE,
            enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 4 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 4 }
        ) {
            BackHandler(enabled = true) {
                viewModel.dismissSheet()
            }
            ReaderModeSheet(
                article = readerArticle,
                theme = readerTheme,
                fontSize = readerFontSize,
                isSerif = readerIsSerif,
                onThemeChange = { viewModel.setReaderTheme(it) },
                onFontSizeChange = { viewModel.setReaderFontSize(it) },
                onSerifChange = { viewModel.setReaderIsSerif(it) },
                onDismiss = { viewModel.dismissSheet() },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Bottom Dialogs
        if (activeSheet == ActiveSheet.PROFILES) {
            ProfileManagerDialog(
                profiles = profiles,
                currentProfileId = viewModel.currentProfileId.collectAsStateWithLifecycle().value,
                onSelectProfile = { viewModel.switchProfile(it) },
                onCreateProfile = { name, icon, color, preset -> viewModel.createNewProfile(name, icon, color, preset) },
                onUpdateProfile = { viewModel.updateProfile(it) },
                onDeleteProfile = { viewModel.deleteProfile(it) },
                onClearProfileData = { viewModel.clearProfileData(it) },
                onRotateFingerprintSeed = { viewModel.rotateProfileFingerprintSeed(it) },
                onDismiss = { viewModel.dismissSheet() }
            )
        } else if (activeSheet == ActiveSheet.PRIVACY_SHIELD) {
            PrivacyShieldDialog(
                activeTab = activeTabState,
                isGlobalBlockerEnabled = isAdBlockEnabled,
                isSiteWhitelisted = isSiteWhitelisted,
                stripTrackingParams = stripTrackingParams,
                onToggleStripTrackingParams = { viewModel.setStripTrackingParams(it) },
                hideCookieBanners = hideCookieBanners,
                onToggleHideCookieBanners = { viewModel.setHideCookieBanners(it) },
                onToggleGlobalBlocker = { viewModel.setAdBlockEnabled(it) },
                onToggleSiteException = { viewModel.toggleCurrentSiteAdBlockException() },
                onDismiss = { viewModel.dismissSheet() }
            )
        }
    }

    // Context Menu for Link / Image Long-Press
    contextMenuData?.let { menuData ->
        ContextMenuSheet(
            data = menuData,
            onOpenInNewTab = { url ->
                viewModel.openLinkInNewTab(url = url, openInBackground = false)
            },
            onOpenInBackground = { url ->
                viewModel.openLinkInNewTab(url = url, openInBackground = true)
                android.widget.Toast.makeText(context, "Opened in background tab", android.widget.Toast.LENGTH_SHORT).show()
            },
            onOpenInPrivateTab = { url ->
                viewModel.openLinkInNewTab(url = url, openInBackground = false, isPrivate = true)
            },
            onCopyLinkAddress = { url ->
                val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(url, stripTrackingParams)
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("URL", cleanUrl))
                android.widget.Toast.makeText(context, "Link address copied", android.widget.Toast.LENGTH_SHORT).show()
            },
            onCopyLinkText = { text ->
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Link Text", text))
                android.widget.Toast.makeText(context, "Link text copied", android.widget.Toast.LENGTH_SHORT).show()
            },
            onShareLink = { url ->
                val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(url, stripTrackingParams)
                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, cleanUrl)
                }
                context.startActivity(android.content.Intent.createChooser(shareIntent, "Share link"))
            },
            onShowQrCode = { url, title ->
                val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(url, stripTrackingParams)
                qrCodePayload = cleanUrl to title
            },
            onOpenImageInNewTab = { imageUrl ->
                viewModel.openLinkInNewTab(url = imageUrl, openInBackground = false)
            },
            onDownloadImage = { imageUrl ->
                viewModel.handleDownloadRequest(
                    url = imageUrl,
                    userAgent = "",
                    contentDisposition = "",
                    mimetype = "image/*",
                    contentLength = 0L
                )
            },
            onCopyImageAddress = { imageUrl ->
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Image URL", imageUrl))
                android.widget.Toast.makeText(context, "Image address copied", android.widget.Toast.LENGTH_SHORT).show()
            },
            onShareImage = { imageUrl ->
                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, imageUrl)
                }
                context.startActivity(android.content.Intent.createChooser(shareIntent, "Share image"))
            },
            onDismiss = { viewModel.dismissContextMenu() }
        )
    }

    // Overlays / Sheets
    if (showMenuSheet) {
        BrowserMenuSheet(
            isDesktopMode = activeTabState?.isDesktopMode == true,
            isBookmarked = isBookmarked,
            isPrivateMode = isPrivateMode,
            hasActiveUrl = !isHome,
            canReopenClosedTab = canReopenClosedTab,
            onNewTab = { viewModel.createNewTab() },
            onNewPrivateTab = { viewModel.togglePrivateMode() },
            onReopenClosedTab = { viewModel.reopenLastClosedTab() },
            onOpenProfiles = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PROFILES) },
            onOpenReaderMode = { viewModel.openReaderMode() },
            onToggleBookmark = { viewModel.toggleBookmarkCurrentUrl() },
            onOpenBookmarks = { viewModel.openSheet(ActiveSheet.BOOKMARKS) },
            onOpenHistory = { viewModel.openSheet(ActiveSheet.HISTORY) },
            onOpenDownloads = { viewModel.openSheet(ActiveSheet.DOWNLOADS) },
            onStartFindInPage = { viewModel.startFindInPage() },
            onToggleDesktopMode = { viewModel.toggleDesktopMode() },
            onSharePage = { viewModel.shareCurrentPage() },
            onCopyLink = {
                val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(currentUrl, stripTrackingParams)
                if (cleanUrl.isNotBlank()) {
                    copyToClipboard(
                        context = context,
                        text = cleanUrl,
                        isPrivateMode = isPrivateMode
                    )
                }
            },
            onShowQrCode = {
                val cleanUrl = com.example.privacy.UrlSanitizer.sanitize(currentUrl, stripTrackingParams)
                if (cleanUrl.isNotBlank()) {
                    qrCodePayload = cleanUrl to (activeTabState?.title ?: "")
                }
            },
            onPrintPage = { viewModel.printCurrentPage() },
            onSaveOfflinePage = { viewModel.saveCurrentPageOffline() },
            onAddToHomeScreen = { viewModel.addCurrentPageToHomeScreen() },
            pageTextZoom = pageTextZoom,
            onPageTextZoomChange = { viewModel.setPageTextZoom(it) },
            onOpenPrivacyShield = { dismissAddressBar(); viewModel.openSheet(ActiveSheet.PRIVACY_SHIELD) },
            onOpenClearData = { showClearDataDialog = true },
            onOpenSettings = { viewModel.openSheet(ActiveSheet.SETTINGS) },
            onExitBrowser = {
                MediaSessionManager.stopPlayback(context)
                val activity = context as? android.app.Activity
                activity?.finishAndRemoveTask()
            },
            onDismiss = { showMenuSheet = false }
        )
    }

    qrCodePayload?.let { (qrUrl, qrTitle) ->
        QrCodeDialog(
            url = qrUrl,
            title = qrTitle,
            onDismiss = { qrCodePayload = null }
        )
    }

    if (activeSheet == ActiveSheet.BACK_HISTORY) {
        BackHistorySheet(
            currentTitle = activeTabState?.title.orEmpty(),
            currentUrl = activeTabState?.url.orEmpty(),
            entries = activeTabState?.backEntries.orEmpty(),
            onSelect = { entry ->
                viewModel.goBackTo(entry.stepsBack)
                viewModel.dismissSheet()
            },
            onDismiss = { viewModel.dismissSheet() }
        )
    }

    if (showClearDataDialog) {
        ClearBrowsingDataDialog(
            activeProfileName = currentProfile?.displayName ?: "Active Profile",
            onConfirm = { history, cookies, cache, siteData, downloads, currentProfileOnly ->
                viewModel.executeClearData(history, cookies, cache, siteData, downloads, currentProfileOnly)
                showClearDataDialog = false
            },
            onDismiss = { showClearDataDialog = false }
        )
    }
}
