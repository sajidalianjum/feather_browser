package com.example.media

/**
 * Implemented by the browser's WebView so the media session can scope the
 * background-playback visibility lie to the one tab that owns audio — including while the
 * activity is stopped and Compose is no longer collecting media state.
 */
interface BackgroundPlaybackHost {
    var allowBackgroundPlayback: Boolean
}
