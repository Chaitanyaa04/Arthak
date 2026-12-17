package com.arthak.app

import java.time.LocalDate

/** Pause rules for repeating entries. Skipped dates never become ledger rows. */
object RecurringMath {
    fun restOfMonth(now: LocalDate): Long = dayMillis(now.withDayOfMonth(now.lengthOfMonth()))

    fun monthsFrom(now: LocalDate, months: Int): Long = dayMillis(now.plusMonths(months.toLong()))

    /** First due date at or after the pause ends. A pause inclusive of `pausedUntil` skips that day too. */
    fun nextDueAfterPause(r: Recurring, todayMs: Long): Long {
        if (r.pausedUntil <= todayMs) return r.nextDue
        var due = r.nextDue
        var guard = 0
        while (due <= r.pausedUntil && guard++ < 400) due = nextDate(due, r.freq)
        return due
    }
}
