package com.example

import com.example.browser.TabHibernationPolicy
import com.example.data.model.BrowserTab
import com.example.privacy.FingerprintScriptGenerator
import com.example.privacy.YouTubeAdBlocker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatterySaverUnitTest {

    private fun tab(
        id: String,
        url: String = "https://example.com/$id",
        lastAccessedAt: Long = 0L
    ) = BrowserTab(
        id = id,
        profileId = "personal",
        url = url,
        title = id,
        lastAccessedAt = lastAccessedAt
    )

    @Test
    fun `idle timeout hibernates only old unprotected tabs`() {
        val now = 10_000_000L
        val tabs = listOf(
            tab("active", lastAccessedAt = now - 5 * 60 * 60_000L),
            tab("old", lastAccessedAt = now - 2 * 60 * 60_000L),
            tab("recent", lastAccessedAt = now - 60_000L),
            tab("blank", url = "", lastAccessedAt = now - 2 * 60 * 60_000L)
        )

        val selected = TabHibernationPolicy.selectForHibernation(
            tabs = tabs,
            protectedIds = setOf("active"),
            hibernatedIds = emptySet(),
            timeoutMinutes = 60,
            maxLiveTabs = 0,
            lastActiveAt = emptyMap(),
            now = now,
            aggressive = false
        )

        assertEquals(setOf("old"), selected)
    }

    @Test
    fun `live tab cap keeps the most recently used tabs`() {
        val now = 10_000_000L
        val tabs = listOf(
            tab("active", lastAccessedAt = now - 10 * 60_000L),
            tab("oldest", lastAccessedAt = now - 3 * 60 * 60_000L),
            tab("middle", lastAccessedAt = now - 2 * 60 * 60_000L),
            tab("newest", lastAccessedAt = now - 60_000L)
        )

        val selected = TabHibernationPolicy.selectForHibernation(
            tabs = tabs,
            protectedIds = setOf("active"),
            hibernatedIds = emptySet(),
            timeoutMinutes = 0, // no time-based eviction, cap only
            maxLiveTabs = 3,
            lastActiveAt = emptyMap(),
            now = now,
            aggressive = false
        )

        // active + middle + newest stay live; only the oldest is released.
        assertEquals(setOf("oldest"), selected)
    }

    @Test
    fun `critical memory pressure releases every eligible tab`() {
        val now = 10_000_000L
        val tabs = listOf(
            tab("active"),
            tab("idle"),
            tab("recent"),
            tab("playing"),
            tab("hibernated"),
            tab("blank", url = "")
        )

        val selected = TabHibernationPolicy.selectForHibernation(
            tabs = tabs,
            protectedIds = setOf("active", "playing"),
            hibernatedIds = setOf("hibernated"),
            timeoutMinutes = 0,
            maxLiveTabs = 0,
            lastActiveAt = emptyMap(),
            now = now,
            aggressive = true
        )

        assertEquals(setOf("idle", "recent"), selected)
    }

    @Test
    fun `audio owner and already hibernated tabs are never released`() {
        val now = 10_000_000L
        val tabs = listOf(
            tab("active"),
            tab("media"),
            tab("idle"),
            tab("hibernated")
        )

        val selected = TabHibernationPolicy.selectForHibernation(
            tabs = tabs,
            protectedIds = setOf("active", "media"),
            hibernatedIds = setOf("hibernated"),
            timeoutMinutes = 0,
            maxLiveTabs = 0,
            lastActiveAt = mapOf(
                "idle" to now - 6 * 60 * 60_000L,
                "media" to now - 6 * 60 * 60_000L
            ),
            now = now,
            aggressive = true
        )

        assertEquals(setOf("idle"), selected)
    }

    @Test
    fun `background playback scripts expose the runtime toggle and hidden-poll guards`() {
        assertTrue(
            FingerprintScriptGenerator.generateBackgroundPlayActiveScript(true)
                .contains("window.__feather_bg_active = true")
        )
        assertTrue(
            FingerprintScriptGenerator.generateBackgroundPlayActiveScript(false)
                .contains("window.__feather_bg_active = false")
        )

        val shim = FingerprintScriptGenerator.generateBackgroundPlayShimScript()
        assertTrue(shim.contains("__feather_bg_active"))
        assertTrue(shim.contains("_fDocHiddenDesc"))

        val mediaBridge = FingerprintScriptGenerator.generateMediaSessionScript()
        assertTrue(mediaBridge.contains("if (document.hidden) return;"))

        assertTrue(
            YouTubeAdBlocker.getYouTubeAdBlockScript()
                .contains("if (document.hidden) return;")
        )
    }
}
