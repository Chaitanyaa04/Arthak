package com.arthak.app

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class RecurringMathTest {
    private fun r(category: String, nextDue: LocalDate, pausedUntil: LocalDate = LocalDate.of(2000, 1, 1)) =
        Recurring(
            type = "EXPENSE", amount = 100.0, category = category, accountId = 1L,
            freq = "MONTHLY", nextDue = dayMillis(nextDue), pausedUntil = dayMillis(pausedUntil)
        )

    @Test
    fun pauseThroughMonthEndSkipsTheEndDateItself() {
        val now = LocalDate.of(2026, 11, 29)
        val end = LocalDate.of(2026, 11, 30)
        // A monthly repeat due on the 30th resumes on the next scheduled date, 30 Dec.
        assertEquals(
            dayMillis(LocalDate.of(2026, 12, 30)),
            RecurringMath.nextDueAfterPause(r("Rent", end, end), dayMillis(now))
        )
    }

    @Test
    fun pauseLeavesAnAlreadyFutureDueDateAlone() {
        val now = LocalDate.of(2026, 11, 29)
        val future = LocalDate.of(2026, 12, 5)
        assertEquals(
            dayMillis(future),
            RecurringMath.nextDueAfterPause(r("Rent", future, LocalDate.of(2026, 11, 30)), dayMillis(now))
        )
    }

    @Test
    fun expiredPauseUsesTheStoredNextDue() {
        val now = LocalDate.of(2026, 12, 1)
        val due = LocalDate.of(2026, 12, 5)
        assertEquals(
            dayMillis(due),
            RecurringMath.nextDueAfterPause(r("Rent", due, LocalDate.of(2026, 11, 30)), dayMillis(now))
        )
    }
}
