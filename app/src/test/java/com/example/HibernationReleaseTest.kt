package com.example

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaSessionManager
import com.example.ui.components.PersistentWebView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Hibernation must release the renderer without waiting for the composition, because the
 * browser is usually in the background when idle timeout / memory pressure evicts a tab and
 * Compose does not recompose below STARTED.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HibernationReleaseTest {

    @Test
    fun `hibernation tears down the registered WebView and forgets it`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val webView = PersistentWebView(app)

        MediaSessionManager.registerWebView("tab-1", webView)
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("registration must not release the view", webView.isReleased)
        assertSame(webView, MediaSessionManager.webViewFor("tab-1"))

        MediaSessionManager.releaseWebViewForHibernation("tab-1")
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("hibernation must destroy the renderer", webView.isReleased)
        assertNull("a released view must not receive media commands", MediaSessionManager.webViewFor("tab-1"))

        // The composition repeats the teardown when it finally resumes; it must stay a no-op.
        MediaSessionManager.releaseWebViewForHibernation("tab-1")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(webView.isReleased)
    }

    @Test
    fun `a WebView released twice survives both teardowns`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val webView = PersistentWebView(app)

        webView.destroySafely()
        assertTrue(webView.isReleased)

        // Composition teardown after the native release (tab close / placeholder swap).
        webView.releaseForHibernation()
        webView.destroySafely()
        assertTrue(webView.isReleased)
    }
}
