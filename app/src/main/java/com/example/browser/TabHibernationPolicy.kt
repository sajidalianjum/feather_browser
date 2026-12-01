package com.example.browser

import com.example.data.model.BrowserTab

/**
 * Pure selection policy for tab hibernation. Keeping it out of the ViewModel makes the
 * LRU / timeout / cap rules unit-testable without Android or a database.
 */
object TabHibernationPolicy {

    /**
     * Returns the ids of tabs whose live WebView should be released.
     *
     * Rules:
     * - the active tab and the tab that owns media playback are always excluded;
     * - tabs with no persisted URL (a blank/new tab) are excluded because there is nothing
     *   to reload and their WebView is empty anyway;
     * - tabs already hibernated are excluded;
     * - [aggressive] releases every eligible tab (critical memory pressure);
     * - otherwise tabs idle for at least [timeoutMinutes] are released, and the
     *   least-recently-used ones above the [maxLiveTabs] budget are released as well.
     *
     * `maxLiveTabs` / `timeoutMinutes` use 0 for "unlimited" / "no timeout".
     */
    fun selectForHibernation(
        tabs: List<BrowserTab>,
        protectedIds: Set<String>,
        hibernatedIds: Set<String>,
        timeoutMinutes: Int,
        maxLiveTabs: Int,
        lastActiveAt: Map<String, Long>,
        now: Long,
        aggressive: Boolean
    ): Set<String> {
        if (tabs.size <= 1) return emptySet()

        val candidates = tabs.asSequence()
            .filter { it.id !in protectedIds }
            .filter { it.url.isNotBlank() && it.url != "about:blank" }
            .filter { it.id !in hibernatedIds }
            .sortedBy { lastActiveAt[it.id] ?: it.lastAccessedAt }
            .toList()
        if (candidates.isEmpty()) return emptySet()

        val toHibernate = linkedSetOf<String>()
        if (aggressive) {
            candidates.forEach { toHibernate += it.id }
            return toHibernate
        }

        if (timeoutMinutes > 0) {
            val timeoutMs = timeoutMinutes * 60_000L
            candidates.forEach { tab ->
                val lastActive = lastActiveAt[tab.id] ?: tab.lastAccessedAt
                if (now - lastActive >= timeoutMs) {
                    toHibernate += tab.id
                }
            }
        }

        if (maxLiveTabs > 0) {
            val liveProtected = tabs.count {
                it.id in protectedIds && it.url.isNotBlank() && it.url != "about:blank"
            }
            val allowedCandidates = (maxLiveTabs - liveProtected).coerceAtLeast(0)
            val remaining = candidates.filterNot { it.id in toHibernate }
            val excess = remaining.size - allowedCandidates
            if (excess > 0) {
                remaining.take(excess).forEach { toHibernate += it.id }
            }
        }

        return toHibernate
    }
}
