package com.example.ui.components

import android.app.Activity
import android.content.ContextWrapper
import android.view.ContextThemeWrapper
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.example.R
import com.example.browser.BrowserViewModel
import com.example.browser.FingerprintPreset
import com.example.browser.WebViewAction
import com.example.data.model.BrowserProfile
import com.example.privacy.ContentBlocker
import com.example.privacy.FingerprintScriptGenerator
import com.example.privacy.UrlSanitizer
import com.example.privacy.WebViewProfileManager
import com.example.privacy.YouTubeAdBlocker
import com.example.media.BackgroundPlaybackHost
import com.example.media.MediaControlAction
import com.example.media.MediaSessionManager
import com.example.media.BrowserPlaybackState
import kotlinx.coroutines.flow.SharedFlow
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.HapticFeedbackConstants
import androidx.webkit.WebViewCompat
import com.example.browser.ContextMenuData
import com.example.browser.ContextMenuType
import com.example.browser.HttpsMode

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

/**
 * Reads the WebView's own back/forward list so the browser can offer a
 * Chrome/Firefox-style "hold Back to pick a page" list. [BackHistoryBuilder]
 * filters out the home page and collapses repeated addresses; the resulting
 * `stepsBack` values are passed straight to `goBackOrForward`.
 */
private fun WebView.readBackHistory(): List<com.example.browser.BackHistoryEntry> {
    val list = try { copyBackForwardList() } catch (_: Throwable) { return emptyList() }
    val size = list.size
    if (size <= 0) return emptyList()
    val urls = ArrayList<String?>(size)
    val titles = ArrayList<String?>(size)
    for (index in 0 until size) {
        val item = try { list.getItemAtIndex(index) } catch (_: Throwable) { null }
        urls.add(item?.url)
        titles.add(item?.title)
    }
    return com.example.browser.BackHistoryBuilder.build(urls, titles, list.currentIndex)
}

private fun isMediaSite(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val host = try { Uri.parse(url).host?.lowercase() ?: "" } catch (e: Exception) { "" }
    return host.contains("youtube.com") || host.contains("youtube-nocookie.com") ||
           host.contains("youtu.be") ||
           host.contains("soundcloud.com") || host.contains("spotify.com") ||
           host.contains("twitch.tv") || host.contains("vimeo.com") ||
           host.contains("bandcamp.com") || host.contains("dailymotion.com") ||
           host.contains("mixcloud.com") || host.contains("audiomack.com") ||
           host.contains("deezer.com")
}

private val MEDIA_SCRIPT_ORIGINS: Set<String> = setOf(
    "https://*.youtube.com", "https://youtube.com", "https://*.youtu.be", "https://youtu.be",
    "https://*.youtube-nocookie.com", "https://youtube-nocookie.com",
    "https://*.soundcloud.com", "https://soundcloud.com",
    "https://*.spotify.com", "https://spotify.com",
    "https://*.twitch.tv", "https://twitch.tv",
    "https://*.vimeo.com", "https://vimeo.com",
    "https://*.bandcamp.com", "https://bandcamp.com",
    "https://*.dailymotion.com", "https://dailymotion.com",
    "https://*.mixcloud.com", "https://mixcloud.com",
    "https://*.audiomack.com", "https://audiomack.com",
    "https://*.deezer.com", "https://deezer.com"
)

private val YOUTUBE_SCRIPT_ORIGINS: Set<String> = setOf(
    "https://*.youtube.com", "https://youtube.com",
    "https://*.youtube-nocookie.com", "https://youtube-nocookie.com",
    "https://*.youtu.be", "https://youtu.be"
)

private val documentStartHandlers =
    java.util.Collections.synchronizedMap(java.util.WeakHashMap<WebView, MutableList<ScriptHandler>>())

private fun removeDocumentStartScripts(webView: WebView) {
    documentStartHandlers.remove(webView)?.forEach { handler ->
        try { handler.remove() } catch (t: Throwable) { }
    }
}

private val ephemeralPrivateSeed: Long by lazy {
    var s = java.security.SecureRandom().nextLong()
    while (s == 0L) s = java.security.SecureRandom().nextLong()
    s
}

private fun installDocumentStartScripts(
    webView: WebView,
    profileId: String,
    adBlockEnabled: Boolean,
    backgroundPlayEnabled: Boolean,
    sendPrivacySignals: Boolean,
    hideCookieBanners: Boolean,
    preset: FingerprintPreset,
    customUserAgent: String?,
    fingerprintSeed: Long,
    webRtcProtectionEnabled: Boolean,
    isPrivate: Boolean
) {
    val oldHandlers = documentStartHandlers[webView]?.toList().orEmpty()
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        removeDocumentStartScripts(webView)
        return
    }
    val scripts = mutableListOf<Pair<String, Set<String>>>()
    if (adBlockEnabled) {
        scripts += YouTubeAdBlocker.getYouTubeAdBlockScript() to YOUTUBE_SCRIPT_ORIGINS
    }
    // The media-session bridge is independent of background play. It must be present so
    // the notification, lock screen, Bluetooth controls, and seek bar work even when the
    // user has not opted into background playback.
    scripts += FingerprintScriptGenerator.generateMediaSessionScript() to MEDIA_SCRIPT_ORIGINS
    if (backgroundPlayEnabled) {
        scripts += FingerprintScriptGenerator.generateBackgroundPlayShimScript() to MEDIA_SCRIPT_ORIGINS
    }
    if (sendPrivacySignals) {
        scripts += FingerprintScriptGenerator.generatePrivacySignalsScript() to setOf("*")
    }
    if (hideCookieBanners) {
        scripts += FingerprintScriptGenerator.generateCookieBannerHiderScript() to setOf("*")
    }
    // Always install per-profile seeded hardware anti-fingerprinting (Canvas, WebGL, AudioContext,
    // Battery, and WebRTC IP leak guard) so every profile & private session has an isolated hardware hash!
    val shouldSpoofNavigator = !isPrivate &&
        (preset != FingerprintPreset.DEFAULT || !customUserAgent.isNullOrBlank())
    scripts += FingerprintScriptGenerator.generateInjectionScript(
        preset = preset,
        customUserAgent = customUserAgent,
        enableCanvasNoise = true,
        fingerprintSeed = fingerprintSeed,
        enableWebRtcProtection = webRtcProtectionEnabled,
        spoofNavigatorIdentity = shouldSpoofNavigator
    ) to setOf("*")
    val handlers = mutableListOf<ScriptHandler>()
    try {
        scripts.forEach { (script, origins) ->
            handlers += WebViewCompat.addDocumentStartJavaScript(webView, script, origins)
        }
        documentStartHandlers[webView] = handlers
        // Remove the previous generation only after the replacement is live, so a failed
        // update can never leave the tab without document-start protection.
        oldHandlers.forEach { runCatching { it.remove() } }
    } catch (t: Throwable) {
        android.util.Log.w("FeatherWebView", "Document-start script installation failed for $profileId", t)
        handlers.forEach { runCatching { it.remove() } }
    }
}

class PersistentWebView(context: Context) : WebView(context), BackgroundPlaybackHost {
    override var allowBackgroundPlayback: Boolean = true
        set(value) {
            val wasAllowed = field
            field = value
            // Replaying visibility on a torn-down WebView is invalid.
            if (released) return
            if (!wasAllowed && value) {
                // Re-assert the faked visibility immediately. Compose may not call
                // setVisibility() with a new value when a hidden tab starts playing, so
                // without this Chromium would keep throttling the audio tab's timers.
                try {
                    if (lastRealViewVisibility != null) super.onVisibilityChanged(this, View.VISIBLE)
                    if (lastRealWindowVisibility != null) super.onWindowVisibilityChanged(View.VISIBLE)
                } catch (e: Throwable) { }
            } else if (wasAllowed && !value) {
                // When background playback stops (tab close / pause / another tab takes
                // over), re-sync real visibility so Chromium can release compositor/GPU
                // resources.
                restoreRealVisibility()
            }
        }

    private var released = false

    override val isReleased: Boolean get() = released

    /** True while a hard reload is in flight; the cache mode is restored when it finishes. */
    var isHardReloading: Boolean = false

    /**
     * Tab hibernation teardown. Called by the composition when it can recompose, and by
     * [com.example.media.MediaSessionManager.releaseWebViewForHibernation] when the browser
     * is in the background (Compose does not recompose below STARTED).
     */
    override fun releaseForHibernation() {
        destroySafely()
    }

    /**
     * Idempotent teardown for WebView recreation flows (browser theme flip / renderer crash
     * recreation / tab close / hibernation). Several flows may race to destroy the same
     * instance, e.g. the AndroidView onRelease firing after the tab-close cleanup, so a
     * second call is a no-op.
     */
    fun destroySafely() {
        if (released) return
        released = true
        try {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        } catch (e: Throwable) { }
    }

    var onScrollChangedListener: ((deltaY: Int, scrollY: Int) -> Unit)? = null
    var isAddressBarEditing: Boolean = false
    var onDismissAddressBar: (() -> Unit)? = null

    // Tracks the real (suppressed) visibility values while background playback fakes VISIBLE,
    // so we can replay them once suppression is turned off again.
    private var lastRealViewVisibility: Int? = null
    private var lastRealWindowVisibility: Int? = null

    fun restoreRealVisibility() {
        try {
            lastRealViewVisibility?.let { super.onVisibilityChanged(this, it) }
            lastRealWindowVisibility?.let { super.onWindowVisibilityChanged(it) }
        } catch (e: Throwable) { }
    }

    private var touchStartX = 0f
    private var touchStartY = 0f
    private var lastTouchY = 0f
    private var isTouchDragging = false
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                touchStartX = event.x
                touchStartY = event.y
                lastTouchY = event.rawY
                isTouchDragging = false
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val currentY = event.rawY
                val deltaY = (lastTouchY - currentY).toInt()
                val dx = event.x - touchStartX
                val dy = event.y - touchStartY
                if (kotlin.math.hypot(dx, dy) > touchSlop) {
                    isTouchDragging = true
                }
                if (isTouchDragging && kotlin.math.abs(deltaY) >= 10) {
                    onScrollChangedListener?.invoke(deltaY, scrollY)
                    lastTouchY = currentY
                }
            }
            android.view.MotionEvent.ACTION_UP -> {
                if (!isTouchDragging && isAddressBarEditing) {
                    checkAndDismissAddressBar(event.x, event.y)
                }
                isTouchDragging = false
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                isTouchDragging = false
            }
        }
        return super.onTouchEvent(event)
    }

    private fun checkAndDismissAddressBar(x: Float, y: Float) {
        if (!isAddressBarEditing) return
        val hit = hitTestResult
        val hitType = hit?.type ?: HitTestResult.UNKNOWN_TYPE
        if (hitType == HitTestResult.SRC_ANCHOR_TYPE ||
            hitType == HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
            hitType == HitTestResult.PHONE_TYPE ||
            hitType == HitTestResult.GEO_TYPE ||
            hitType == HitTestResult.EMAIL_TYPE ||
            hitType == HitTestResult.EDIT_TEXT_TYPE) {
            post { onDismissAddressBar?.invoke() }
            return
        }

        val density = resources.displayMetrics.density
        val cssX = (x / density).toInt()
        val cssY = (y / density).toInt()
        val js = "(function(){" +
                "var el = document.elementFromPoint($cssX, $cssY);" +
                "if (!el) return 'non-interactive';" +
                "var interactive = el.closest('a, button, input, textarea, select, [role=\"button\"], [role=\"link\"], [contenteditable=\"true\"]');" +
                "return interactive ? 'interactive' : 'non-interactive';" +
                "})()"
        evaluateJavascript(js) {
            post { onDismissAddressBar?.invoke() }
        }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (!isTouchDragging) {
            val deltaY = t - oldt
            if (deltaY != 0) {
                onScrollChangedListener?.invoke(deltaY, t)
            }
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        try {
            if (released) return
            // Always remember the real value so the spoof can be turned back on later
            // (e.g. playback resumes from the lock screen) without waiting for another
            // visibility callback.
            lastRealViewVisibility = visibility
            if (allowBackgroundPlayback) {
                super.onVisibilityChanged(changedView, View.VISIBLE)
            } else {
                super.onVisibilityChanged(changedView, visibility)
            }
        } catch (e: Throwable) { }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        try {
            if (released) return
            lastRealWindowVisibility = visibility
            if (allowBackgroundPlayback) {
                super.onWindowVisibilityChanged(View.VISIBLE)
            } else {
                super.onWindowVisibilityChanged(visibility)
            }
        } catch (e: Throwable) { }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (released) return
        if (allowBackgroundPlayback && w <= 0 && h <= 0 && ow > 0 && oh > 0) {
            return
        }
        super.onSizeChanged(w, h, ow, oh)
    }

    override fun onPause() {
        if (!allowBackgroundPlayback) {
            try {
                super.onPause()
            } catch (e: Throwable) { }
        }
    }

    override fun onResume() {
        try {
            super.onResume()
        } catch (e: Throwable) { }
    }
}

/** Restores normal caching after a one-shot hard reload, if one is still in flight. */
private fun restoreDefaultCacheMode(view: WebView?) {
    val persistent = view as? PersistentWebView ?: return
    if (!persistent.isHardReloading) return
    persistent.isHardReloading = false
    try {
        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
    } catch (t: Throwable) { }
}

class FeatherMediaBridge(
    private val context: Context,
    private val tabId: String
) {
    @JavascriptInterface
    fun updateMetadata(title: String, artist: String, album: String, artworkUrl: String) {
        try {
            MediaSessionManager.updateMetadata(context, tabId, title, artist, album, artworkUrl)
        } catch (e: Throwable) { }
    }

    @JavascriptInterface
    fun updatePlaybackState(stateStr: String) {
        try {
            val state = when (stateStr.trim().uppercase()) {
                "PLAYING", "TRUE" -> BrowserPlaybackState.PLAYING
                "BUFFERING" -> BrowserPlaybackState.BUFFERING
                "STOPPED", "ENDED" -> BrowserPlaybackState.ENDED
                else -> BrowserPlaybackState.PAUSED
            }
            MediaSessionManager.updatePlaybackState(context, tabId, state)
        } catch (e: Throwable) { }
    }

    @JavascriptInterface
    fun updateProgress(positionMs: Long, durationMs: Long) {
        try {
            MediaSessionManager.updateProgress(context, tabId, positionMs, durationMs)
        } catch (e: Throwable) { }
    }

    @JavascriptInterface
    fun updatePlaybackRate(rate: Double) {
        try {
            MediaSessionManager.updatePlaybackRate(context, tabId, rate.toFloat())
        } catch (e: Throwable) { }
    }

    @JavascriptInterface
    fun onMediaPlaying(title: String, artist: String) {
        try {
            MediaSessionManager.updateMetadata(context, tabId, title, artist)
            MediaSessionManager.updatePlaybackState(context, tabId, BrowserPlaybackState.PLAYING)
        } catch (e: Throwable) { }
    }

    @JavascriptInterface
    fun onMediaPaused() {
        try {
            MediaSessionManager.updatePlaybackState(context, tabId, BrowserPlaybackState.PAUSED)
        } catch (e: Throwable) { }
    }

    @JavascriptInterface
    fun onMediaEnded() {
        try {
            MediaSessionManager.onMediaEnded(context, tabId)
        } catch (e: Throwable) { }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun WebViewContainer(
    tabId: String,
    initialUrl: String,
    isDesktopMode: Boolean,
    isAdBlockEnabled: Boolean,
    whitelistedDomains: Set<String>,
    blockThirdPartyCookies: Boolean,
    enableBackgroundPlay: Boolean,
    httpsMode: HttpsMode,
    isDarkTheme: Boolean,
    currentProfile: BrowserProfile?,
    viewModel: BrowserViewModel,
    actions: SharedFlow<WebViewAction>,
    isActive: Boolean = true,
    isPrivate: Boolean = false,
    profileIdentityVersion: Int = 0,
    stripTrackingParams: Boolean = true,
    sendPrivacySignals: Boolean = true,
    hideCookieBanners: Boolean = true,
    pageTextZoom: Int = 100,
    isAddressBarEditing: Boolean = false,
    onDismissAddressBar: (() -> Unit)? = null,
    /** Compact external mode uses the WebView's native selection menu instead. */
    enableLinkContextMenu: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val playbackOwnerTabId by MediaSessionManager.playbackOwnerTabId.collectAsStateWithLifecycle()
    // Ownership is authoritative: it is cleared when the owning page pauses/ends, and a
    // stray pause report from a different tab cannot take visible-forever privilege away
    // from the tab that is actually playing.
    val isAudibleMediaTab = playbackOwnerTabId == tabId
    // Background playback is a per-tab privilege, not a global one: only the tab that
    // actually owns the audio session may pretend to be visible once it is hidden. Every
    // other tab (including the selected one while the app is in Recents) stays genuinely
    // hidden so Chromium can throttle its timers, animations, and compositor.
    val allowBackgroundPlaybackHere = enableBackgroundPlay && isAudibleMediaTab
    // The JS shim is pre-installed on the visible media tab so switching away cannot fire
    // a visibilitychange before the tab is recognised as the audio owner. The shim itself
    // only spoofs visibility while [allowBackgroundPlaybackHere] is true.
    val installPlaybackShim =
        enableBackgroundPlay && (isAudibleMediaTab || isActive)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var defaultUserAgent by remember { mutableStateOf<String?>(null) }
    var customVideoView by remember { mutableStateOf<View?>(null) }
    var customVideoCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var uploadMessageCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val fileChooserLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = uploadMessageCallback
        uploadMessageCallback = null
        if (result.resultCode == Activity.RESULT_OK) {
            val intentData = result.data
            val results: Array<Uri>? = when {
                intentData?.clipData != null -> {
                    val clip = intentData.clipData!!
                    Array(clip.itemCount) { clip.getItemAt(it).uri }
                }
                intentData?.data != null -> {
                    arrayOf(intentData.data!!)
                }
                else -> null
            }
            callback?.onReceiveValue(results)
        } else {
            callback?.onReceiveValue(null)
        }
    }

    val currentLauncher by rememberUpdatedState(fileChooserLauncher)

    val onShowFileChooserImpl = remember {
        { filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: WebChromeClient.FileChooserParams? ->
            uploadMessageCallback?.onReceiveValue(null)
            uploadMessageCallback = filePathCallback

            val contentIntent = try {
                fileChooserParams?.createIntent()?.apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    if (type.isNullOrBlank()) {
                        type = "*/*"
                    }
                } ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
            } catch (e: Throwable) {
                Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
            }

            if (fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                contentIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }

            val acceptTypes = fileChooserParams?.acceptTypes?.filter { it.isNotBlank() }
            if (!acceptTypes.isNullOrEmpty()) {
                if (acceptTypes.size == 1) {
                    contentIntent.type = acceptTypes[0]
                } else {
                    contentIntent.type = "*/*"
                    contentIntent.putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes.toTypedArray())
                }
            }

            val chooserTitle = fileChooserParams?.title?.ifBlank { "Select File" } ?: "Select File"
            val chooserIntent = Intent.createChooser(contentIntent, chooserTitle)

            try {
                currentLauncher.launch(chooserIntent)
                true
            } catch (e: Throwable) {
                uploadMessageCallback?.onReceiveValue(null)
                uploadMessageCallback = null
                false
            }
        }
    }

    // Web content always follows the active browser theme:
    // light browser -> websites render with prefers-color-scheme: light,
    // dark browser -> websites render with prefers-color-scheme: dark.
    // This is enforced via the ContextThemeWrapper used to create the WebView below.
    val effectiveDark = isDarkTheme

    val effectiveProfileId = if (isPrivate) {
        WebViewProfileManager.PRIVATE_PROFILE_ID
    } else {
        currentProfile?.id ?: WebViewProfileManager.DEFAULT_PROFILE_ID
    }
    val profilePreset = remember(currentProfile?.fingerprintPreset) {
        FingerprintPreset.fromString(currentProfile?.fingerprintPreset)
    }
    val activePreset = if (isPrivate) FingerprintPreset.DEFAULT else profilePreset
    val effectiveCustomUserAgent = if (isPrivate) "" else currentProfile?.customUserAgent
    val effectiveFingerprintSeed = if (isPrivate) {
        ephemeralPrivateSeed
    } else {
        (currentProfile?.fingerprintSeed?.takeIf { it != 0L }) ?: (effectiveProfileId.hashCode().toLong() or 0x100000001L)
    }
    val effectiveWebRtcProtection = if (isPrivate) {
        true
    } else {
        currentProfile?.webRtcProtectionEnabled ?: true
    }

    val activeSearchEngine = viewModel.searchEngine.collectAsState().value
    val currentHttpsMode by rememberUpdatedState(httpsMode)
    // WebViewClient instances outlive recomposition. Always read the latest values instead
    // of the ones captured when the WebView was first constructed.
    val currentAdBlockEnabled by rememberUpdatedState(isAdBlockEnabled)
    val currentWhitelistedDomains by rememberUpdatedState(whitelistedDomains)
    val currentBlockThirdPartyCookies by rememberUpdatedState(blockThirdPartyCookies)
    val currentEnableBackgroundPlayState by rememberUpdatedState(enableBackgroundPlay)
    val currentInstallPlaybackShim by rememberUpdatedState(installPlaybackShim)
    val currentStripTrackingParams by rememberUpdatedState(stripTrackingParams)
    val currentSendPrivacySignals by rememberUpdatedState(sendPrivacySignals)
    val currentHideCookieBanners by rememberUpdatedState(hideCookieBanners)
    val currentPresetState by rememberUpdatedState(activePreset)
    val currentCustomUserAgentState by rememberUpdatedState(effectiveCustomUserAgent)
    val currentFingerprintSeed by rememberUpdatedState(effectiveFingerprintSeed)
    val currentWebRtcProtection by rememberUpdatedState(effectiveWebRtcProtection)

    var renderCrashCount by remember(tabId) { mutableStateOf(0) }

    // Handle incoming actions from ViewModel
    LaunchedEffect(tabId, webViewRef) {
        val webView = webViewRef ?: return@LaunchedEffect
        actions.collect { action ->
            // A tab hibernated while the app was in the background has already been torn
            // down natively (the composition catches up when it resumes), so a queued
            // action must not touch the dead WebView.
            if ((webView as? PersistentWebView)?.isReleased == true) return@collect
            if (action.targetTabId != null && action.targetTabId != tabId) {
                return@collect
            }
            when (action) {
                is WebViewAction.LoadUrl -> {
                    val safeOfflineRoot = "file://${context.filesDir.absolutePath}/offline_pages/"
                    val safeProfileOffline = "${safeOfflineRoot}${effectiveProfileId}/"
                    webView.settings.allowFileAccess = action.url.startsWith(safeProfileOffline) ||
                        (action.url.startsWith(safeOfflineRoot) && !action.url.removePrefix(safeOfflineRoot).contains('/'))
                    val headers = if (currentSendPrivacySignals &&
                        (action.url.startsWith("http://", ignoreCase = true) ||
                            action.url.startsWith("https://", ignoreCase = true))
                    ) {
                        mapOf("Sec-GPC" to "1", "DNT" to "1")
                    } else {
                        emptyMap()
                    }
                    if (headers.isNotEmpty()) {
                        webView.loadUrl(action.url, headers)
                    } else {
                        webView.loadUrl(action.url)
                    }
                }
                is WebViewAction.Reload -> {
                    webView.reload()
                }
                is WebViewAction.HardReload -> {
                    // Drop cached resources for this profile, then force a cache-free reload.
                    // restoreDefaultCacheMode() puts normal caching back once the load ends.
                    try {
                        webView.clearCache(true)
                    } catch (t: Throwable) { }
                    webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    (webView as? PersistentWebView)?.isHardReloading = true
                    webView.reload()
                }
                is WebViewAction.StopLoading -> {
                    webView.stopLoading()
                }
                is WebViewAction.GoBack -> {
                    if (webView.canGoBack()) webView.goBack()
                }
                is WebViewAction.GoBackTo -> {
                    if (action.stepsBack > 0) webView.goBackOrForward(-action.stepsBack)
                }
                is WebViewAction.GoForward -> {
                    if (webView.canGoForward()) webView.goForward()
                }
                is WebViewAction.SetDesktopMode -> {
                    val ua = when {
                        action.enabled -> DESKTOP_USER_AGENT
                        !currentCustomUserAgentState.isNullOrBlank() -> currentCustomUserAgentState
                        currentPresetState.userAgent.isNotBlank() -> currentPresetState.userAgent
                        else -> defaultUserAgent
                    }
                    if (!ua.isNullOrBlank()) {
                        webView.settings.userAgentString = ua
                    }
                    webView.reload()
                }
                is WebViewAction.FindAllAsync -> {
                    if (action.query.isNotBlank()) {
                        webView.findAllAsync(action.query)
                    } else {
                        webView.clearMatches()
                    }
                }
                is WebViewAction.FindNext -> {
                    webView.findNext(action.forward)
                }
                is WebViewAction.ClearFindMatches -> {
                    webView.clearMatches()
                }
                is WebViewAction.PrintPage -> {
                    try {
                        val activity = context.findActivity()
                        val printManager = (activity ?: context)
                            .getSystemService(Context.PRINT_SERVICE) as? android.print.PrintManager
                        if (printManager != null) {
                            val safeJobName = action.documentName
                                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                .take(60)
                                .ifBlank { "Feather_Page" }
                            val printAdapter = webView.createPrintDocumentAdapter(safeJobName)
                            printManager.print(
                                safeJobName,
                                printAdapter,
                                android.print.PrintAttributes.Builder().build()
                            )
                        } else {
                            android.widget.Toast.makeText(context, "Print service unavailable on this device", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Throwable) {
                        android.widget.Toast.makeText(context, "Unable to print page: ${e.localizedMessage}", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                is WebViewAction.SaveOfflineArchive -> {
                    try {
                        webView.saveWebArchive(action.destinationPath, false) { savedPath ->
                            action.onResult(savedPath)
                        }
                    } catch (e: Throwable) {
                        action.onResult(null)
                    }
                }
                is WebViewAction.ExtractReaderContent -> {
                    val script = """
                        (function() {
                            try {
                                var title = document.querySelector('h1')?.innerText || document.title || '';
                                var byline = document.querySelector('.byline, .author, [rel="author"], [itemprop="author"]')?.innerText || '';
                                var article = document.querySelector('article, main, [role="main"], .post-content, .article-body, .entry-content');
                                var text = '';
                                if (article) {
                                    text = article.innerText;
                                } else {
                                    var paragraphs = Array.from(document.querySelectorAll('p'))
                                        .map(function(p) { return p.innerText.trim(); })
                                        .filter(function(t) { return t.length > 25; });
                                    text = paragraphs.join('\n\n');
                                }
                                if (!text || text.length < 50) {
                                    text = document.body ? document.body.innerText : '';
                                }
                                return JSON.stringify({
                                    title: title.trim(),
                                    byline: byline.trim(),
                                    text: text.substring(0, 50000).trim()
                                });
                            } catch (e) {
                                return JSON.stringify({ title: document.title, byline: '', text: '' });
                            }
                        })();
                    """.trimIndent()
                    webView.evaluateJavascript(script) { result ->
                        try {
                            val parsedJson = if (result != null && result.startsWith("\"") && result.endsWith("\"")) {
                                org.json.JSONObject(org.json.JSONTokener(result).nextValue().toString())
                            } else if (result != null && result != "null") {
                                org.json.JSONObject(result)
                            } else null

                            if (parsedJson != null) {
                                val currentTitle = webView.title ?: ""
                                val title = parsedJson.optString("title", currentTitle)
                                val byline = parsedJson.optString("byline", "")
                                val text = parsedJson.optString("text", "")
                                val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }.size
                                val minutes = (words / 200).coerceAtLeast(1)
                                val article = com.example.browser.ReaderArticle(
                                    title = if (title.isNotBlank()) title else currentTitle,
                                    byline = byline,
                                    domain = com.example.browser.UrlUtils.extractDomain(webView.url ?: ""),
                                    contentText = text,
                                    wordCount = words,
                                    readingTimeMinutes = minutes
                                )
                                action.callback(article)
                            } else {
                                action.callback(null)
                            }
                        } catch (e: Exception) {
                            action.callback(null)
                        }
                    }
                }
            }
        }
    }

    // A tab can keep its WebView alive while it is hidden. Re-sync navigation
    // controls when it becomes visible again instead of waiting for a new page
    // callback that may never arrive.
    LaunchedEffect(tabId, isActive, webViewRef) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (!isActive) return@LaunchedEffect
        viewModel.onNavigationStateChanged(
            tabId = tabId,
            canGoBack = webView.canGoBack(),
            canGoForward = webView.canGoForward(),
            backEntries = webView.readBackHistory()
        )
        webView.url?.takeIf { it.isNotBlank() }?.let { viewModel.onUrlChanged(tabId, it) }
        webView.title?.takeIf { it.isNotBlank() }?.let { viewModel.onTitleChanged(tabId, it) }
    }

    // Clean up WebView memory, media players, and textures when tab is closed
    LaunchedEffect(effectiveDark) {
        val webView = webViewRef ?: return@LaunchedEffect
        try {
            val themeScript = FingerprintScriptGenerator.generateThemeScript(effectiveDark)
            webView.evaluateJavascript(themeScript, null)
        } catch (e: Exception) { }
    }

    val supportsDocumentStart = remember {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) } catch (t: Throwable) { false }
    }

    // Profile edits and privacy toggles should affect future navigations immediately. The
    // factory installs these scripts before the first load; this effect replaces the
    // handlers when the profile/settings change and also applies them to the current page.
    LaunchedEffect(
        tabId,
        webViewRef,
        effectiveProfileId,
        isAdBlockEnabled,
        installPlaybackShim,
        sendPrivacySignals,
        hideCookieBanners,
        activePreset,
        effectiveCustomUserAgent,
        effectiveFingerprintSeed,
        effectiveWebRtcProtection,
        isPrivate
    ) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (supportsDocumentStart) {
            installDocumentStartScripts(
                webView = webView,
                profileId = effectiveProfileId,
                adBlockEnabled = isAdBlockEnabled,
                backgroundPlayEnabled = installPlaybackShim,
                sendPrivacySignals = sendPrivacySignals,
                hideCookieBanners = hideCookieBanners,
                preset = activePreset,
                customUserAgent = effectiveCustomUserAgent,
                fingerprintSeed = effectiveFingerprintSeed,
                webRtcProtectionEnabled = effectiveWebRtcProtection,
                isPrivate = isPrivate
            )
        }
        val currentUrl = webView.url ?: return@LaunchedEffect
        try {
            if (sendPrivacySignals) {
                webView.evaluateJavascript(FingerprintScriptGenerator.generatePrivacySignalsScript(), null)
            }
            if (hideCookieBanners) {
                webView.evaluateJavascript(FingerprintScriptGenerator.generateCookieBannerHiderScript(), null)
            }
            if (isMediaSite(currentUrl)) {
                webView.evaluateJavascript(FingerprintScriptGenerator.generateMediaSessionScript(), null)
                if (installPlaybackShim) {
                    webView.evaluateJavascript(FingerprintScriptGenerator.generateBackgroundPlayShimScript(), null)
                }
            }
            if (isAdBlockEnabled && YouTubeAdBlocker.isYouTube(currentUrl)) {
                webView.evaluateJavascript(YouTubeAdBlocker.getYouTubeAdBlockScript(), null)
            }
            val shouldSpoofNavigator = !isPrivate &&
                (activePreset != FingerprintPreset.DEFAULT || !effectiveCustomUserAgent.isNullOrBlank())
            webView.evaluateJavascript(
                FingerprintScriptGenerator.generateInjectionScript(
                    preset = activePreset,
                    customUserAgent = effectiveCustomUserAgent,
                    enableCanvasNoise = true,
                    fingerprintSeed = effectiveFingerprintSeed,
                    enableWebRtcProtection = effectiveWebRtcProtection,
                    spoofNavigatorIdentity = shouldSpoofNavigator
                ),
                null
            )
        } catch (t: Throwable) { }
    }

    LaunchedEffect(blockThirdPartyCookies, webViewRef) {
        val webView = webViewRef ?: return@LaunchedEffect
        WebViewProfileManager.configureCookies(webView, effectiveProfileId, blockThirdPartyCookies)
    }

    // Keep the page-visibility shim in sync with native visibility. When this tab stops
    // owning the audio session, the shim reports real visibility again so page timers and
    // the injected media polls can be throttled while the tab is hidden.
    LaunchedEffect(webViewRef, allowBackgroundPlaybackHere) {
        val view = webViewRef ?: return@LaunchedEffect
        // The WebView may already be torn down (hibernation, tab close) when this effect
        // resumes, and evaluateJavascript() is not valid after destroy().
        try {
            view.evaluateJavascript(
                FingerprintScriptGenerator.generateBackgroundPlayActiveScript(allowBackgroundPlaybackHere),
                null
            )
        } catch (e: Throwable) { }
    }

    DisposableEffect(tabId) {
        onDispose {
            try {
                uploadMessageCallback?.onReceiveValue(null)
                uploadMessageCallback = null
                if (viewModel.hibernatedTabIds.value.contains(tabId)) {
                    // The offset is normally saved when the tab is hibernated (see
                    // BrowserViewModel.releaseHibernatedWebViews); only a still-live
                    // WebView has to be read here.
                    val disposedView = webViewRef
                    if ((disposedView as? PersistentWebView)?.isReleased != true) {
                        viewModel.saveTabScrollPosition(tabId, disposedView?.scrollY ?: 0)
                    }
                }
                if (MediaSessionManager.activeMediaTabId.value == tabId) {
                    MediaSessionManager.onMediaEnded(context.applicationContext, tabId)
                }
                MediaSessionManager.unregisterWebView(tabId)
                webViewRef?.let { removeDocumentStartScripts(it) }
                webViewRef?.apply {
                    if (this is PersistentWebView) {
                        this.allowBackgroundPlayback = false
                        webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean = true
                        }
                        webChromeClient = WebChromeClient()
                        clearHistory()
                        this.destroySafely()
                    }
                }
                webViewRef = null
            } catch (e: Throwable) { }
        }
    }

    // Key includes `effectiveDark`: `prefers-color-scheme` is resolved by Chromium once,
    // from the theme of the context the WebView is created with, so flipping the browser
    // theme must recreate the WebView (reloading the tab's current URL) to re-resolve it.
    key(tabId, renderCrashCount, effectiveDark, profileIdentityVersion) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            AndroidView<PersistentWebView>(
                factory = { ctx ->
                    // Direct Activity reference so WebView retains a valid WindowManager token for HTML <select> dropdowns and dialogs
                    val activity = ctx.findActivity() ?: ctx

                    // Chromium derives `prefers-color-scheme` solely from the `android:isLightTheme`
                    // attribute of the theme on the context the WebView is created with — not from
                    // the system day/night setting and not from the Compose theme. Wrapping the
                    // activity context in a pinned theme (see themes.xml) makes websites follow the
                    // browser theme: light browser -> light sites, dark browser -> dark sites.
                    // https://developer.android.com/develop/ui/views/layout/webapps/dark-theme
                    val webThemeContext = ContextThemeWrapper(
                        activity,
                        if (effectiveDark) R.style.Theme_Feather_Web_Dark else R.style.Theme_Feather_Web_Light
                    )

                    PersistentWebView(webThemeContext).apply {
                        // Must happen before the first navigation / JavaScript evaluation.
                        WebViewProfileManager.applyToWebView(this, effectiveProfileId)
                        this.isAddressBarEditing = isAddressBarEditing
                        this.onDismissAddressBar = onDismissAddressBar
                        this.allowBackgroundPlayback = allowBackgroundPlaybackHere
                        visibility = if (isActive) View.VISIBLE else View.GONE
                        // Hidden tabs are de-prioritised by Chromium under memory pressure.
                        // The one audio tab stays "visible" through the shim, so its
                        // renderer keeps the normal priority it needs for playback.
                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        onScrollChangedListener = { deltaY, scrollY ->
                            viewModel.onWebScroll(deltaY, scrollY)
                        }
                        addJavascriptInterface(FeatherMediaBridge(ctx.applicationContext, tabId), "FeatherMediaBridge")
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )

                        // Set opaque background matching current theme to avoid transparent surface compositor overhead
                        val initialBgColor = if (effectiveDark) android.graphics.Color.parseColor("#121212") else android.graphics.Color.WHITE
                        setBackgroundColor(initialBgColor)

                        // High refresh rate (90Hz/120Hz) nested scrolling optimization
                        isNestedScrollingEnabled = true
                        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                        isVerticalScrollBarEnabled = true
                        isHorizontalScrollBarEnabled = false

                        // Touch listener to gain focus away from address bar on tap
                        setOnTouchListener { v, event ->
                            if (event.action == MotionEvent.ACTION_DOWN) {
                                v.requestFocus()
                            }
                            false
                        }

                        // Long-press context menu for links, images, and image-links
                        isLongClickable = true
                        setOnLongClickListener { v ->
                            if (!enableLinkContextMenu) return@setOnLongClickListener false
                            val hitTest = hitTestResult ?: return@setOnLongClickListener false
                            val type = hitTest.type
                            val extra = hitTest.extra

                            when (type) {
                                WebView.HitTestResult.SRC_ANCHOR_TYPE,
                                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
                                WebView.HitTestResult.IMAGE_TYPE -> {
                                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    val msg = Message.obtain()
                                    msg.target = object : Handler(Looper.getMainLooper()) {
                                        override fun handleMessage(m: Message) {
                                            val linkUrl = m.data.getString("url")?.takeIf { it.isNotBlank() } ?: (if (type != WebView.HitTestResult.IMAGE_TYPE) extra else null)
                                            val title = m.data.getString("title")?.takeIf { it.isNotBlank() }
                                            val src = m.data.getString("src")?.takeIf { it.isNotBlank() } ?: (if (type == WebView.HitTestResult.IMAGE_TYPE) extra else null)

                                            val menuType = when {
                                                type == WebView.HitTestResult.IMAGE_TYPE -> ContextMenuType.IMAGE
                                                type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> ContextMenuType.IMAGE_LINK
                                                else -> ContextMenuType.LINK
                                            }

                                            viewModel.showContextMenu(
                                                ContextMenuData(
                                                    url = linkUrl,
                                                    title = title,
                                                    imageUrl = src,
                                                    type = menuType
                                                )
                                            )
                                        }
                                    }
                                    requestFocusNodeHref(msg)
                                    true
                                }
                                else -> false
                            }
                        }

                        // Default user agent capture - sanitize Version/4.0 and wv tags for Google sign-in compatibility
                        if (defaultUserAgent == null) {
                            val raw = settings.userAgentString
                            defaultUserAgent = raw.replace("; wv", "")
                                .replace("; wv;", ";")
                                .replace("Version/4.0 ", "")
                        }

                        // Configure Settings
                        settings.apply {
                            javaScriptEnabled = true
                            javaScriptCanOpenWindowsAutomatically = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            textZoom = pageTextZoom.coerceIn(50, 200)
                            val safeOfflineRoot = "file://${context.filesDir.absolutePath}/offline_pages/"
                            val safeProfileOffline = "${safeOfflineRoot}${effectiveProfileId}/"
                            allowFileAccess = initialUrl.startsWith(safeProfileOffline) ||
                                (initialUrl.startsWith(safeOfflineRoot) && !initialUrl.removePrefix(safeOfflineRoot).contains('/'))
                            allowContentAccess = false
                            setSupportMultipleWindows(true)
                            mediaPlaybackRequiresUserGesture = false
                            cacheMode = WebSettings.LOAD_DEFAULT

                            // Profile Fingerprint & User-Agent Configuration
                            userAgentString = when {
                                isDesktopMode -> DESKTOP_USER_AGENT
                                !effectiveCustomUserAgent.isNullOrBlank() -> effectiveCustomUserAgent
                                activePreset.userAgent.isNotBlank() -> activePreset.userAgent
                                else -> defaultUserAgent ?: settings.userAgentString
                            }

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                safeBrowsingEnabled = true
                            }

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                        }

                        // Cookie Policy (applied to this WebView's profile, not to the
                        // process-wide default profile)
                        WebViewProfileManager.configureCookies(this, effectiveProfileId, blockThirdPartyCookies)

                        // Dark mode for web content.
                        // `prefers-color-scheme` is driven by the ContextThemeWrapper used to create
                        // this WebView (android:isLightTheme), so the force-dark APIs are not needed
                        // (they are no-ops anyway for apps targeting API 33+). Algorithmic darkening
                        // additionally darkens pages that ship no dark styles of their own while the
                        // browser theme is dark, and must stay OFF in light mode so pages are never
                        // auto-darkened against the browser theme.
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            settings.isAlgorithmicDarkeningAllowed = effectiveDark
                        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, effectiveDark)
                        }

                        // Find in page listener: update match index and count on every search & navigation step
                        setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                            viewModel.onFindMatchResult(activeMatchOrdinal, numberOfMatches)
                        }

                        // Download Listener
                        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                            viewModel.handleDownloadRequest(url, userAgent, contentDisposition, mimetype, contentLength)
                        }

                        // Custom WebViewClient with Render Process Crash Protection and Custom Error Page
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val uri = request?.url ?: return null
                                val host = uri.host ?: ""
                                val isWhitelisted = currentWhitelistedDomains.any {
                                    com.example.browser.UrlUtils.isSameOrSubdomain(host, it)
                                }

                                if (ContentBlocker.shouldBlock(uri, currentAdBlockEnabled, isWhitelisted)) {
                                    ContentBlocker.recordBlockForTab(tabId)
                                    return ContentBlocker.createEmptyResponse(uri)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                url?.let {
                                    viewModel.onPageStarted(tabId, it)
                                }
                                viewModel.onNavigationStateChanged(
                                    tabId = tabId,
                                    canGoBack = view?.canGoBack() ?: false,
                                    canGoForward = view?.canGoForward() ?: false,
                                    backEntries = view?.readBackHistory().orEmpty()
                                )
                            }

                            override fun onPageCommitVisible(view: WebView?, url: String?) {
                                super.onPageCommitVisible(view, url)
                                val committedUrl = url ?: view?.url
                                if (isMediaSite(committedUrl)) {
                                    try {
                                        val themeScript = FingerprintScriptGenerator.generateThemeScript(effectiveDark)
                                        view?.evaluateJavascript(themeScript, null)
                                        view?.evaluateJavascript(
                                            FingerprintScriptGenerator.generateBackgroundPlayActiveScript(
                                                currentEnableBackgroundPlayState &&
                                                    MediaSessionManager.playbackOwnerTabId.value == tabId
                                            ),
                                            null
                                        )
                                    } catch (e: Exception) { }
                                }

                                // Document-start handlers already run before page scripts on
                                // modern WebView. Only fall back to post-load injection when
                                // that API is unavailable.
                                if (!supportsDocumentStart) {
                                    try {
                                        if (isMediaSite(committedUrl)) {
                                            view?.evaluateJavascript(
                                                FingerprintScriptGenerator.generateMediaSessionScript(),
                                                null
                                            )
                                            if (currentInstallPlaybackShim) {
                                                view?.evaluateJavascript(
                                                    FingerprintScriptGenerator.generateBackgroundPlayShimScript(),
                                                    null
                                                )
                                            }
                                        }
                                        if (currentAdBlockEnabled && YouTubeAdBlocker.isYouTube(committedUrl)) {
                                            view?.evaluateJavascript(
                                                YouTubeAdBlocker.getYouTubeAdBlockScript(),
                                                null
                                            )
                                        }
                                        if (currentSendPrivacySignals) {
                                            view?.evaluateJavascript(
                                                FingerprintScriptGenerator.generatePrivacySignalsScript(),
                                                null
                                            )
                                        }
                                        if (currentHideCookieBanners) {
                                            view?.evaluateJavascript(
                                                FingerprintScriptGenerator.generateCookieBannerHiderScript(),
                                                null
                                            )
                                        }
                                        val shouldSpoofNavigator = !isPrivate &&
                                            (currentPresetState != FingerprintPreset.DEFAULT ||
                                                !currentCustomUserAgentState.isNullOrBlank())
                                        view?.evaluateJavascript(
                                            FingerprintScriptGenerator.generateInjectionScript(
                                                preset = currentPresetState,
                                                customUserAgent = currentCustomUserAgentState,
                                                enableCanvasNoise = true,
                                                fingerprintSeed = currentFingerprintSeed,
                                                enableWebRtcProtection = currentWebRtcProtection,
                                                spoofNavigatorIdentity = shouldSpoofNavigator
                                            ),
                                            null
                                        )
                                    } catch (e: Exception) { }
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                url?.let {
                                    viewModel.onUrlChanged(tabId, it)
                                }
                                // Fires for every committed entry, including same-document
                                // (pushState/popstate) navigations that never start a page
                                // load. Without this, Back looked like it had no history and
                                // fell through to the Home page on modern sites.
                                viewModel.onNavigationStateChanged(
                                    tabId = tabId,
                                    canGoBack = view?.canGoBack() ?: false,
                                    canGoForward = view?.canGoForward() ?: false,
                                    backEntries = view?.readBackHistory().orEmpty()
                                )
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                restoreDefaultCacheMode(view)
                                url?.let {
                                    viewModel.onPageFinished(tabId, it)
                                }
                                view?.title?.let {
                                    viewModel.onTitleChanged(tabId, it)
                                }
                                viewModel.onNavigationStateChanged(
                                    tabId = tabId,
                                    canGoBack = view?.canGoBack() ?: false,
                                    canGoForward = view?.canGoForward() ?: false,
                                    backEntries = view?.readBackHistory().orEmpty()
                                )

                                // A tab woken from hibernation reloads from its persisted URL.
                                // Restore the reading position once so it feels like the same page.
                                viewModel.consumeTabScrollPosition(tabId)?.let { savedScroll ->
                                    view?.post { view.scrollTo(0, savedScroll) }
                                }

                                // Legacy WebView fallback: this is the old post-load path and is
                                // only used when DOCUMENT_START_SCRIPT is unavailable.
                                if (!supportsDocumentStart) {
                                    val finishedUrl = url ?: view?.url
                                    try {
                                        if (isMediaSite(finishedUrl)) {
                                            view?.evaluateJavascript(
                                                FingerprintScriptGenerator.generateMediaSessionScript(),
                                                null
                                            )
                                            if (currentInstallPlaybackShim) {
                                                view?.evaluateJavascript(
                                                    FingerprintScriptGenerator.generateBackgroundPlayShimScript(),
                                                    null
                                                )
                                            }
                                        }
                                        if (currentAdBlockEnabled && YouTubeAdBlocker.isYouTube(finishedUrl)) {
                                            view?.evaluateJavascript(
                                                YouTubeAdBlocker.getYouTubeAdBlockScript(),
                                                null
                                            )
                                        }
                                        if (currentSendPrivacySignals) {
                                            view?.evaluateJavascript(
                                                FingerprintScriptGenerator.generatePrivacySignalsScript(),
                                                null
                                            )
                                        }
                                        if (currentHideCookieBanners) {
                                            view?.evaluateJavascript(
                                                FingerprintScriptGenerator.generateCookieBannerHiderScript(),
                                                null
                                            )
                                        }
                                        val shouldSpoofNavigator = !isPrivate &&
                                            (currentPresetState != FingerprintPreset.DEFAULT ||
                                                !currentCustomUserAgentState.isNullOrBlank())
                                        view?.evaluateJavascript(
                                            FingerprintScriptGenerator.generateInjectionScript(
                                                preset = currentPresetState,
                                                customUserAgent = currentCustomUserAgentState,
                                                enableCanvasNoise = true,
                                                fingerprintSeed = currentFingerprintSeed,
                                                enableWebRtcProtection = currentWebRtcProtection,
                                                spoofNavigatorIdentity = shouldSpoofNavigator
                                            ),
                                            null
                                        )
                                    } catch (e: Exception) { }
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    restoreDefaultCacheMode(view)
                                    val failingUrl = request.url.toString()
                                    val errCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        error?.errorCode ?: -1
                                    } else {
                                        -1
                                    }
                                    val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        error?.description?.toString() ?: "ERR_CONNECTION_FAILED"
                                    } else {
                                        "ERR_CONNECTION_FAILED"
                                    }

                                    val fallbackUrl = viewModel.getHttpsFallbackUrl(
                                        tabId = tabId,
                                        failingUrl = failingUrl,
                                        errorCode = errCode,
                                        description = description
                                    )
                                    if (!fallbackUrl.isNullOrBlank()) {
                                        view?.loadUrl(fallbackUrl)
                                        return
                                    }

                                    val customHtml = ErrorPageHtml.buildErrorPage(
                                        failingUrl = failingUrl,
                                        errorCode = errCode,
                                        description = description,
                                        isDarkTheme = effectiveDark,
                                        searchQueryUrl = activeSearchEngine.searchUrl
                                    )

                                    view?.loadDataWithBaseURL(
                                        failingUrl,
                                        customHtml,
                                        "text/html",
                                        "UTF-8",
                                        null
                                    )
                                    viewModel.onPageLoadError(tabId, failingUrl)
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                // Diagnostics for real-device triage of heavy-site crashes
                                // (e.g. github.com). Log renderer/process state, then recreate.
                                try {
                                    val crashedRenderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        detail?.didCrash() ?: false
                                    } else {
                                        false
                                    }
                                    val rendererPriority = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        detail?.rendererPriorityAtExit()
                                    } else {
                                        null
                                    }
                                    val pkgVersion = androidx.webkit.WebViewCompat
                                        .getCurrentWebViewPackage(context.applicationContext)?.versionName ?: "unknown"
                                    val memClassMb = (context.applicationContext
                                        .getSystemService(android.app.ActivityManager::class.java))
                                        ?.memoryClass ?: -1
                                    val activityManager = context.applicationContext
                                        .getSystemService(android.app.ActivityManager::class.java)
                                    val memInfo = android.app.ActivityManager.MemoryInfo().also {
                                        activityManager?.getMemoryInfo(it)
                                    }
                                    android.util.Log.e(
                                        "FeatherWebView",
                                        "onRenderProcessGone tab=$tabId didCrash=$crashedRenderer " +
                                            "rendererOutdated=$rendererPriority " +
                                            "webViewPkg=$pkgVersion " +
                                            "deviceMemoryClassMb=$memClassMb " +
                                            "availMemMb=${memInfo.availMem / (1024 * 1024)} " +
                                            "lowMemory=${memInfo.lowMemory} " +
                                            "alive=${view != null && view.javaClass.name.isNotEmpty()}",
                                    )
                                } catch (e: Throwable) {
                                    android.util.Log.e("FeatherWebView", "onRenderProcessGone diagnostics failed", e)
                                }
                                try {
                                    (view?.parent as? ViewGroup)?.removeView(view)
                                    view?.destroy()
                                } catch (e: Exception) { }
                                webViewRef = null
                                renderCrashCount++
                                return true
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return false
                                return handleUrlOverride(view, uri.toString())
                            }

                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                if (url.isNullOrBlank()) return false
                                return handleUrlOverride(view, url)
                            }

                            private fun handleUrlOverride(view: WebView?, url: String): Boolean {
                                val sanitizedUrl = UrlSanitizer.sanitize(url, currentStripTrackingParams)
                                // Route HTTP links through the ViewModel so Prefer HTTPS can
                                // retry the original address when the upgrade is unavailable.
                                if (sanitizedUrl.startsWith("http://", ignoreCase = true) && currentHttpsMode != HttpsMode.NORMAL) {
                                    if (viewModel.activeTabId.value == tabId) {
                                        viewModel.navigateTo(sanitizedUrl)
                                    } else {
                                        val upgradedUrl = com.example.browser.UrlUtils.applyHttpsMode(sanitizedUrl, currentHttpsMode)
                                        if (upgradedUrl == null) {
                                            android.widget.Toast.makeText(context, "HTTPS-only mode blocked this insecure link", android.widget.Toast.LENGTH_SHORT).show()
                                        } else {
                                            view?.loadUrl(upgradedUrl)
                                        }
                                    }
                                    return true
                                }
                                val secureUrl = com.example.browser.UrlUtils.applyHttpsMode(sanitizedUrl, currentHttpsMode)
                                if (secureUrl == null) {
                                    android.widget.Toast.makeText(context, "HTTPS-only mode blocked this insecure link", android.widget.Toast.LENGTH_SHORT).show()
                                    return true
                                }
                                if (secureUrl != url) {
                                    view?.loadUrl(secureUrl)
                                    return true
                                }
                                if (sanitizedUrl.startsWith("file://", ignoreCase = true)) {
                                    val safeOfflineRoot = "file://${context.filesDir.absolutePath}/offline_pages/"
                                    val safeProfileOffline = "${safeOfflineRoot}${effectiveProfileId}/"
                                    val allowed = sanitizedUrl.startsWith(safeProfileOffline) ||
                                        (sanitizedUrl.startsWith(safeOfflineRoot) && !sanitizedUrl.removePrefix(safeOfflineRoot).contains('/'))
                                    return !allowed
                                }
                                if (sanitizedUrl.startsWith("http://", ignoreCase = true) || 
                                    sanitizedUrl.startsWith("https://", ignoreCase = true) ||
                                    sanitizedUrl.startsWith("about:", ignoreCase = true) ||
                                    sanitizedUrl.startsWith("javascript:", ignoreCase = true) ||
                                    sanitizedUrl.startsWith("data:", ignoreCase = true) ||
                                    sanitizedUrl.startsWith("blob:", ignoreCase = true)) {
                                    return false
                                }

                                // Handle intent:// URI schemes (YouTube, Play Store, Google Maps, etc.)
                                if (url.startsWith("intent://", ignoreCase = true)) {
                                    try {
                                        val intent = android.content.Intent.parseUri(url, android.content.Intent.URI_INTENT_SCHEME).apply {
                                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                        return true
                                    } catch (e: Exception) {
                                        try {
                                            val parsedIntent = android.content.Intent.parseUri(url, android.content.Intent.URI_INTENT_SCHEME)
                                            val fallbackUrl = parsedIntent.getStringExtra("browser_fallback_url")
                                            if (!fallbackUrl.isNullOrBlank()) {
                                                view?.loadUrl(fallbackUrl)
                                                return true
                                            }
                                        } catch (ex: Exception) { }
                                        return true
                                    }
                                }

                                // Handle tel:, mailto:, sms:, market:, etc.
                                try {
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                    return true
                                } catch (e: Exception) {
                                    return true
                                }
                            }
                        }

                        // Custom WebChromeClient
                        webChromeClient = object : WebChromeClient() {
                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                // User-initiated target=_blank links should become real
                                // Feather tabs. Reject script-only popups so ad scripts
                                // cannot fill the tab switcher.
                                if (!isUserGesture || resultMsg == null) return false
                                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                                val popup = WebView(ctx)
                                // CRITICAL ISOLATION FIX: Bind temporary popup WebView to the active
                                // profile BEFORE Chromium touches any cookies/storage during target=_blank
                                // redirects, and disable third-party cookies on it.
                                WebViewProfileManager.applyToWebView(popup, effectiveProfileId)
                                WebViewProfileManager.configureCookies(popup, effectiveProfileId, currentBlockThirdPartyCookies)
                                popup.settings.javaScriptEnabled = false
                                popup.settings.domStorageEnabled = false
                                popup.settings.allowFileAccess = false
                                popup.settings.allowContentAccess = false
                                view?.settings?.userAgentString?.let { popup.settings.userAgentString = it }
                                var opened = false

                                fun routePopupUrl(url: String) {
                                    if (opened || url.isBlank() || url == "about:blank") return
                                    if (!url.startsWith("http://", ignoreCase = true) &&
                                        !url.startsWith("https://", ignoreCase = true)
                                    ) return
                                    opened = true
                                    viewModel.openLinkInNewTab(
                                        url,
                                        openInBackground = false,
                                        isPrivate = isPrivate,
                                        openerTabId = tabId
                                    )
                                    try {
                                        popup.stopLoading()
                                        popup.destroy()
                                    } catch (_: Throwable) { }
                                }

                                popup.webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(v, url, favicon)
                                        url?.let(::routePopupUrl)
                                    }

                                    override fun shouldOverrideUrlLoading(v: WebView?, url: String?): Boolean {
                                        url?.let(::routePopupUrl)
                                        return true
                                    }

                                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                                        request?.url?.toString()?.let(::routePopupUrl)
                                        return true
                                    }
                                }
                                transport.webView = popup
                                resultMsg.sendToTarget()
                                return true
                            }

                            override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                                super.onReceivedIcon(view, icon)
                                com.example.browser.FaviconLoader.cacheFromWebViewIcon(
                                    profileId = effectiveProfileId,
                                    url = view?.url,
                                    icon = icon,
                                    isPrivate = isPrivate
                                )
                            }

                            override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                                if (request == null) return
                                // Deny hardware Camera/Mic/MIDI permissions by default in Private Mode
                                // and prompt explicitly per-origin in normal profiles so permissions
                                // never silently carry across profiles.
                                if (isPrivate) {
                                    request.deny()
                                    return
                                }
                                val activity = ctx.findActivity()
                                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                                    request.deny()
                                    return
                                }
                                val originLabel = request.origin?.host ?: request.origin?.toString() ?: "This site"
                                val resources = request.resources ?: emptyArray()
                                val readable = resources.mapNotNull { res ->
                                    when (res) {
                                        android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "Camera"
                                        android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE -> "Microphone"
                                        android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> "Protected Media (DRM)"
                                        else -> null
                                    }
                                }
                                if (readable.isEmpty()) {
                                    request.deny()
                                    return
                                }
                                val profileLabel = currentProfile?.displayName ?: "Current Profile"
                                try {
                                    android.app.AlertDialog.Builder(activity)
                                        .setTitle("Site Permission ($profileLabel)")
                                        .setMessage("$originLabel wants to access: ${readable.joinToString(", ")}")
                                        .setPositiveButton("Allow") { _, _ ->
                                            try { request.grant(resources) } catch (_: Throwable) { request.deny() }
                                        }
                                        .setNegativeButton("Block") { _, _ -> request.deny() }
                                        .setOnCancelListener { request.deny() }
                                        .show()
                                } catch (_: Throwable) {
                                    request.deny()
                                }
                            }

                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String?,
                                callback: android.webkit.GeolocationPermissions.Callback?
                            ) {
                                if (callback == null) return
                                // Never retain geolocation across sessions (`retain = false`) and block in Private Mode
                                if (isPrivate) {
                                    callback.invoke(origin, false, false)
                                    return
                                }
                                val activity = ctx.findActivity()
                                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                                    callback.invoke(origin, false, false)
                                    return
                                }
                                val profileLabel = currentProfile?.displayName ?: "Current Profile"
                                try {
                                    android.app.AlertDialog.Builder(activity)
                                        .setTitle("Location Access ($profileLabel)")
                                        .setMessage("${origin ?: "This website"} wants to know your device location for this session.")
                                        .setPositiveButton("Allow Once") { _, _ ->
                                            callback.invoke(origin, true, false)
                                        }
                                        .setNegativeButton("Block") { _, _ ->
                                            callback.invoke(origin, false, false)
                                        }
                                        .setOnCancelListener {
                                            callback.invoke(origin, false, false)
                                        }
                                        .show()
                                } catch (_: Throwable) {
                                    callback.invoke(origin, false, false)
                                }
                            }

                            override fun onJsBeforeUnload(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: JsResult?
                            ): Boolean {
                                val activity = ctx.findActivity()
                                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                                    result?.confirm()
                                    return true
                                }
                                try {
                                    android.app.AlertDialog.Builder(activity)
                                        .setTitle("Leave site?")
                                        .setMessage(
                                            if (!message.isNullOrBlank()) message
                                            else "Changes you made may not be saved."
                                        )
                                        .setPositiveButton("Leave") { _, _ ->
                                            result?.confirm()
                                        }
                                        .setNegativeButton("Cancel") { _, _ ->
                                            result?.cancel()
                                            view?.url?.let { currentActualUrl ->
                                                viewModel.onUrlChanged(tabId, currentActualUrl)
                                            }
                                        }
                                        .setOnCancelListener {
                                            result?.cancel()
                                            view?.url?.let { currentActualUrl ->
                                                viewModel.onUrlChanged(tabId, currentActualUrl)
                                            }
                                        }
                                        .show()
                                } catch (e: Exception) {
                                    result?.confirm()
                                }
                                return true
                            }

                            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                try {
                                    android.app.AlertDialog.Builder(ctx)
                                        .setMessage(message ?: "")
                                        .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                                        .setOnCancelListener { result?.cancel() }
                                        .show()
                                } catch (e: Exception) {
                                    result?.confirm()
                                }
                                return true
                            }

                            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                try {
                                    android.app.AlertDialog.Builder(ctx)
                                        .setMessage(message ?: "")
                                        .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                                        .setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
                                        .setOnCancelListener { result?.cancel() }
                                        .show()
                                } catch (e: Exception) {
                                    result?.cancel()
                                }
                                return true
                            }

                            override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult?): Boolean {
                                try {
                                    val input = android.widget.EditText(ctx).apply {
                                        setText(defaultValue ?: "")
                                    }
                                    android.app.AlertDialog.Builder(ctx)
                                        .setTitle(message ?: "")
                                        .setView(input)
                                        .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm(input.text.toString()) }
                                        .setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
                                        .setOnCancelListener { result?.cancel() }
                                        .show()
                                } catch (e: Exception) {
                                    result?.cancel()
                                }
                                return true
                            }

                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                super.onProgressChanged(view, newProgress)
                                viewModel.onProgressChanged(tabId, newProgress)
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                super.onReceivedTitle(view, title)
                                title?.let { viewModel.onTitleChanged(tabId, it) }
                            }

                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                customVideoView = view
                                customVideoCallback = callback
                            }

                            override fun onHideCustomView() {
                                customVideoView = null
                                customVideoCallback?.onCustomViewHidden()
                                customVideoCallback = null
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                return onShowFileChooserImpl(filePathCallback, fileChooserParams)
                            }
                        }

                        // Install before the first navigation so ad-blocking, the media
                        // bridge, and the fingerprint are active from document start.
                        installDocumentStartScripts(
                            webView = this,
                            profileId = effectiveProfileId,
                            adBlockEnabled = isAdBlockEnabled,
                            backgroundPlayEnabled = installPlaybackShim,
                            sendPrivacySignals = sendPrivacySignals,
                            hideCookieBanners = hideCookieBanners,
                            preset = activePreset,
                            customUserAgent = effectiveCustomUserAgent,
                            fingerprintSeed = effectiveFingerprintSeed,
                            webRtcProtectionEnabled = effectiveWebRtcProtection,
                            isPrivate = isPrivate
                        )

                        webViewRef = this
                        MediaSessionManager.registerWebView(tabId, this)
                        if (initialUrl.isNotBlank() && initialUrl != "about:blank") {
                            if (sendPrivacySignals &&
                                (initialUrl.startsWith("http://", ignoreCase = true) ||
                                    initialUrl.startsWith("https://", ignoreCase = true))
                            ) {
                                loadUrl(initialUrl, mapOf("Sec-GPC" to "1", "DNT" to "1"))
                            } else {
                                loadUrl(initialUrl)
                            }
                        }
                    }
                },
                update = { webView ->
                    // A tab hibernated in the background is released natively (see
                    // MediaSessionManager.releaseWebViewForHibernation); this composition
                    // instance is about to be replaced by the hibernation placeholder and
                    // must not touch the dead WebView.
                    if ((webView as? PersistentWebView)?.isReleased == true) return@AndroidView
                    webViewRef = webView
                    if (webView is PersistentWebView) {
                        // Toggle the visibility spoof before applying the real visibility so
                        // an audio tab becoming audible while hidden is treated as visible,
                        // and a tab that stopped playing is genuinely hidden again.
                        webView.allowBackgroundPlayback = allowBackgroundPlaybackHere
                    }
                    webView.visibility = if (isActive) View.VISIBLE else View.GONE
                    MediaSessionManager.registerWebView(tabId, webView)
                    if (webView is PersistentWebView) {
                        webView.isAddressBarEditing = isAddressBarEditing
                        webView.onDismissAddressBar = onDismissAddressBar
                    }

                    val desiredZoom = pageTextZoom.coerceIn(50, 200)
                    if (webView.settings.textZoom != desiredZoom) {
                        webView.settings.textZoom = desiredZoom
                    }

                    val desiredUserAgent = when {
                        isDesktopMode -> DESKTOP_USER_AGENT
                        !effectiveCustomUserAgent.isNullOrBlank() -> effectiveCustomUserAgent
                        activePreset.userAgent.isNotBlank() -> activePreset.userAgent
                        else -> defaultUserAgent
                    }
                    if (!desiredUserAgent.isNullOrBlank() &&
                        webView.settings.userAgentString != desiredUserAgent
                    ) {
                        webView.settings.userAgentString = desiredUserAgent
                    }

                    // Keep web rendering synchronized with the active browser theme.
                    // The WebView itself is recreated when the theme flips (see key() above) so
                    // `prefers-color-scheme` re-resolves; here we only keep the background color
                    // and algorithmic darkening in sync between recompositions.
                    val targetBg = if (effectiveDark) android.graphics.Color.parseColor("#121212") else android.graphics.Color.WHITE
                    webView.setBackgroundColor(targetBg)

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        webView.settings.isAlgorithmicDarkeningAllowed = effectiveDark
                    } else if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                        WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, effectiveDark)
                    }
                },
                onRelease = { oldWebView ->
                    // The WebView is recreated whenever the browser theme flips (key above).
                    // Destroy the replaced instance so the old renderer is not leaked; the
                    // current instance is torn down by the tab-close cleanup instead.
                    removeDocumentStartScripts(oldWebView)
                    (oldWebView as? PersistentWebView)?.destroySafely()
                },
                modifier = Modifier.fillMaxSize()
            )

            // Fullscreen Video overlay
            if (customVideoView != null) {
                AndroidView(
                    factory = {
                        customVideoView!!
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .background(androidx.compose.ui.graphics.Color.Black)
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

