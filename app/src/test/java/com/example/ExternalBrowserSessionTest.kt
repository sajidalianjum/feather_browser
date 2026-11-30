package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.browser.BrowserViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExternalBrowserSessionTest {

    @Test
    fun `external session loads link into one ephemeral tab`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = BrowserViewModel(app, isExternalSession = true)

        viewModel.startExternalSession("https://example.com/path?utm_source=any-app")

        assertEquals("https://example.com/path", viewModel.activeTabState.value?.url)
        assertTrue(viewModel.currentTabs.value.isEmpty())
        assertTrue(viewModel.activeTabState.value?.id?.isNotBlank() == true)
    }

    @Test
    fun `closing external session clears active tab without touching saved tabs`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = BrowserViewModel(app, isExternalSession = true)

        viewModel.startExternalSession("https://example.com")
        val tabId = viewModel.activeTabState.value?.id
        viewModel.closeExternalSession()

        assertNull(viewModel.activeTabState.value)
        assertTrue(tabId?.isNotBlank() == true)
        assertTrue(viewModel.currentTabs.value.isEmpty())
    }

    @Test
    fun `normal browser ignores external session API`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = BrowserViewModel(app)

        viewModel.startExternalSession("https://example.com")

        assertNull(viewModel.activeTabState.value)
    }
}
