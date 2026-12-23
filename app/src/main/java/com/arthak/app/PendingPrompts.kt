package com.arthak.app

/** A payment prompt older than a day is stale noise, not an unlogged payment. */
internal const val PROMPT_TTL_MS = 24 * 60 * 60_000L

/** A prompt with no linked account only answers a save while it is still fresh. */
private const val UNLINKED_MATCH_WINDOW_MS = 30 * 60_000L

/** Small allowance for a prompt timestamp that lands a moment after the save timestamp. */
private const val PROMPT_CLOCK_SKEW_MS = 5 * 60_000L

/**
 * Decides which stored payment prompt a newly saved entry answers. Pure so the lifecycle
 * stays testable without Room: one saved entry closes at most one prompt, the explicit one
 * when the user started from a prompt, otherwise the newest matching prompt still fresh.
 */
internal object PendingPromptMatch {
    fun closedBySave(
        pending: List<Pending>,
        explicitId: Long,
        saved: Txn?,
        now: Long
    ): List<Long> {
        // A prompt the user opened and saved from is always the one answered, even if the
        // account or type was changed in the sheet.
        if (explicitId != 0L) return listOf(explicitId)
        if (saved == null || saved.id != 0L || saved.type !in setOf("EXPENSE", "INCOME")) {
            return emptyList()
        }
        val fresh = pending.filter { it.time >= now - PROMPT_TTL_MS && it.time <= now + PROMPT_CLOCK_SKEW_MS }
        val sameAccount = fresh
            .filter { saved.accountId != 0L && it.accountId == saved.accountId }
            .maxByOrNull { it.time }
        val unlinked = fresh
            .filter { it.accountId == 0L && it.time >= now - UNLINKED_MATCH_WINDOW_MS }
            .maxByOrNull { it.time }
        return listOfNotNull(sameAccount ?: unlinked).map { it.id }
    }
}
