package com.example.browser

import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Forwards Android's process memory-pressure callbacks (fired on [android.app.Application])
 * to the UI layer, where the browser can hibernate the least-recently-used tabs.
 *
 * A relay is needed because the ViewModel is not a [android.content.ComponentCallbacks2];
 * the Application reports here and a Compose effect drains the flow.
 */
object MemoryPressureRelay {
    const val LEVEL_LOW = 1
    const val LEVEL_CRITICAL = 2

    val events = MutableSharedFlow<Int>(extraBufferCapacity = 8)

    fun report(level: Int) {
        events.tryEmit(level)
    }
}
