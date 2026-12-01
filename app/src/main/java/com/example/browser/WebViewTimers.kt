package com.example.browser

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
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
 * is used to find one when it is time to pause. That also means the state must survive the
 * case where no WebView is alive at all: the requested state is kept here and re-applied to
 * every WebView that is created later (see [applyToNewWebView]), otherwise a paused process
 * could never be resumed once its last tab was hibernated.
 */
object WebViewTimers {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var paused = false

    fun pause() {
        paused = true
        withAnyLiveWebView { view -> runCatching { view.pauseTimers() } }
    }

    fun resume() {
        paused = false
        withAnyLiveWebView { view ->
            // resumeTimers() is process-wide and idempotent; always re-assert it so a pause
            // that happened while no WebView was alive cannot leak into a new renderer.
            runCatching { view.resumeTimers() }
        }
    }

    /**
     * A WebView created while timers are paused would never run its page scripts, and the
     * process-wide flag outlives the WebView that set it. Called from
     * [MediaSessionManager.registerWebView] whenever a new instance appears.
     */
    fun applyToNewWebView(view: WebView) {
        runOnMain {
            runCatching {
                if (paused) view.pauseTimers() else view.resumeTimers()
            }
        }
    }

    /**
     * The timer methods are WebView instance methods and must run on the UI thread; the
     * media service and the JavaScript bridge can call in from other threads.
     */
    private fun withAnyLiveWebView(block: (WebView) -> Unit) {
        runOnMain {
            MediaSessionManager.anyLiveWebView()?.let(block)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    val isPaused: Boolean get() = paused
}
