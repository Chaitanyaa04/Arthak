package com.arthak.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PendingPromptMatchTest {
    private val now = 1_700_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun prompt(id: Long, ageMs: Long, accountId: Long, pkg: String = "pkg.pay") =
        Pending(id = id, time = now - ageMs, pkg = pkg, label = "Pay", accountId = accountId)

    private fun `new expense`(accountId: Long) =
        Txn(id = 0L, type = "EXPENSE", amount = 100.0, date = 0L, accountId = accountId, createdAt = now)

    @Test
    fun explicitPromptIsAlwaysTheOneAnswered() {
        val rows = listOf(prompt(1, 5 * minute, 2), prompt(2, 2 * minute, 2))
        // Even if the account or type changed in the sheet, the opened prompt is closed.
        assertEquals(
            listOf(1L),
            PendingPromptMatch.closedBySave(rows, explicitId = 1L, saved = `new expense`(9), now = now)
        )
        assertEquals(
            listOf(7L),
            PendingPromptMatch.closedBySave(rows, explicitId = 7L, saved = null, now = now)
        )
    }

    @Test
    fun sameAccountSaveClosesOnlyTheNewestFreshPrompt() {
        val rows = listOf(
            prompt(1, 3 * hour, 2),
            prompt(2, 10 * minute, 2),
            prompt(3, 5 * minute, 3)
        )
        assertEquals(
            listOf(2L),
            PendingPromptMatch.closedBySave(rows, explicitId = 0L, saved = `new expense`(2), now = now)
        )
    }

    @Test
    fun sameAccountPromptStillClosesOutsideTheOldThirtyMinuteWindow() {
        val rows = listOf(prompt(1, 6 * hour, 2))
        assertEquals(
            listOf(1L),
            PendingPromptMatch.closedBySave(rows, explicitId = 0L, saved = `new expense`(2), now = now)
        )
    }

    @Test
    fun expiredOrUnrelatedPromptsAreLeftAlone() {
        val rows = listOf(prompt(1, PROMPT_TTL_MS + minute, 2), prompt(2, 5 * minute, 3))
        assertTrue(PendingPromptMatch.closedBySave(rows, explicitId = 0L, saved = `new expense`(2), now = now).isEmpty())
    }

    @Test
    fun unlinkedPromptActsAsAFreshFallbackOnly() {
        val fresh = listOf(prompt(1, 10 * minute, 0))
        assertEquals(
            listOf(1L),
            PendingPromptMatch.closedBySave(fresh, explicitId = 0L, saved = `new expense`(2), now = now)
        )
        val stale = listOf(prompt(1, 31 * minute, 0))
        assertTrue(PendingPromptMatch.closedBySave(stale, explicitId = 0L, saved = `new expense`(2), now = now).isEmpty())
    }

    @Test
    fun editingAndNonPaymentRowsDoNotAutoClosePrompts() {
        val rows = listOf(prompt(1, 5 * minute, 2))
        val edit = `new expense`(2).copy(id = 5L)
        assertTrue(PendingPromptMatch.closedBySave(rows, explicitId = 0L, saved = edit, now = now).isEmpty())
        val transfer = Txn(id = 0L, type = "TRANSFER", amount = 100.0, date = 0L, accountId = 2, toAccountId = 3, createdAt = now)
        assertTrue(PendingPromptMatch.closedBySave(rows, explicitId = 0L, saved = transfer, now = now).isEmpty())
    }
}
