package com.example.browser

import com.example.media.MediaSessionManager

/**
 * Process-wide pause/resume for WebView layout, parsing, and JavaScript timers.
 *
 * Android pauses a WebView's timers once its window is hidden, but Feather keeps the tab
 * that owns background audio artificially "visible", and a browser left in Recents can
 * otherwise keep running page timers. Pausing here (only when nothing is playing, see
 * [com.example.BrowserApplication]) stops all page JavaScript until the user comes back.
 *
 * `pauseTimers()` is an instance method that switches the process-wide timer state, so any
 * live WebView can drive it. Every tab registers itself with [MediaSessionManager], which
 * is used to find one when it is time to pause.
 */
object WebViewTimers {
    private var paused = false

    fun pause() {
        if (paused) return
        val view = MediaSessionManager.anyLiveWebView()
        if (view == null) return
        paused = true
        runCatching { view.pauseTimers() }
    }

    fun resume() {
        if (!paused) return
        val view = MediaSessionManager.anyLiveWebView()
        paused = false
        if (view == null) return
        runCatching { view.resumeTimers() }
    }

    val isPaused: Boolean get() = paused
}
