package com.example.media

/**
 * Implemented by the browser's WebView so the media session can scope the
 * background-playback visibility lie to the one tab that owns audio — including while the
 * activity is stopped and Compose is no longer collecting media state.
 */
interface BackgroundPlaybackHost {
    var allowBackgroundPlayback: Boolean

    /** True once the WebView was torn down; the instance must not be touched afterwards. */
    val isReleased: Boolean

    /**
     * Releases this WebView's renderer for tab hibernation. Idempotent, must be called on
     * the main thread. Used both by the composition and by
     * [MediaSessionManager.releaseWebViewForHibernation].
     */
    fun releaseForHibernation()
}
