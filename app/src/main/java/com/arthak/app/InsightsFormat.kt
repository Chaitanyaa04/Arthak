package com.arthak.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Presentation-only formatters for the Insights transaction sheet. They never touch stored
 * titles, amounts or dates; every value here is derived for display.
 */

private val MONTH_SHORT = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val WEEKDAY_SHORT = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private fun monthShort(d: LocalDate): String = MONTH_SHORT.format(d)
private fun weekdayShort(d: LocalDate): String = WEEKDAY_SHORT.format(d)

/**
 * Running total balance across the selected period. The line begins at the accounts' opening
 * balances plus everything recorded before the period, so it matches the Accounts tab instead of
 * starting at zero. Income, spend and people rows all move it; transfers net to zero overall.
 * Points are oldest to newest and sampled weekly (more widely only for very long ranges).
 */
internal fun balanceTrendSeries(
    txns: List<Txn>,
    openingBalance: Double,
    from: Long,
    to: Long,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): List<Pair<String, Double>> {
    if (txns.isEmpty()) return emptyList()
    fun startOfDay(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()
    val last = if (to <= 0L) now else inclusiveEnd(from, to, zone).coerceAtMost(now)
    val first = when {
        from > 0L -> Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        else -> txns.minOf { it.date }.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    }.coerceAtMost(last)
    val opening = openingBalance + txns.filter { it.date < startOfDay(first) }.sumOf { it.accountDelta() }
    val byDate = txns.filter { it.date >= startOfDay(first) }.groupBy { it.date }
    val span = ChronoUnit.DAYS.between(first, last).toInt()
    if (span < 0) return emptyList()
    val step = if (span / 7 <= 260) 7 else span / 260 + 1
    val anchor = span / step * step
    val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    var balance = opening
    var cursor = first
    return (anchor downTo 0 step step).map { back ->
        val d = last.minusDays(back.toLong())
        while (!cursor.isAfter(d)) {
            balance += byDate[startOfDay(cursor)]?.sumOf { it.accountDelta() } ?: 0.0
            cursor = cursor.plusDays(1)
        }
        fmt.format(d) to balance
    }
}

/** The last day actually covered by a half-open [from, to) millisecond range. */
internal fun inclusiveEnd(from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
    val end = Instant.ofEpochMilli(to).atZone(zone).toLocalDate()
    val start = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
    return if (end <= start) start else end.minusDays(1)
}

/**
 * "7 - 13 Dec 2026 · 42 transactions", with the range shown exactly once and a four-digit year.
 * Same month collapses the month name; cross month repeats it; cross year repeats the year.
 */
internal fun rangeSubtitle(
    from: Long,
    to: Long,
    count: Int,
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val noun = if (count == 1) "transaction" else "transactions"
    if (from <= 0L) return "Everything you have recorded · $count $noun"
    val start = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
    val end = inclusiveEnd(from, to, zone)
    val range = when {
        start == end ->
            "${start.dayOfMonth} ${monthShort(start)} ${start.year}"
        start.year == end.year && start.month == end.month ->
            "${start.dayOfMonth} - ${end.dayOfMonth} ${monthShort(end)} ${end.year}"
        start.year == end.year ->
            "${start.dayOfMonth} ${monthShort(start)} - ${end.dayOfMonth} ${monthShort(end)} ${end.year}"
        else ->
            "${start.dayOfMonth} ${monthShort(start)} ${start.year} - " +
                "${end.dayOfMonth} ${monthShort(end)} ${end.year}"
    }
    return "$range · $count $noun"
}

/** Human period name for the sheet title: "Today", "Last week", "This month", "All time" … */
internal fun periodName(
    from: Long,
    to: Long,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): String {
    if (from <= 0L) return "All time"
    val start = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
    val end = inclusiveEnd(from, to, zone)
    val thisMonday = now.with(DayOfWeek.MONDAY)
    return when {
        start == end && start == now -> "Today"
        start == end && start == now.minusDays(1) -> "Yesterday"
        start == thisMonday && end == thisMonday.plusDays(6) -> "This week"
        start == thisMonday.minusWeeks(1) && end == thisMonday.minusDays(1) -> "Last week"
        start == now.withDayOfMonth(1) && end == now.withDayOfMonth(now.lengthOfMonth()) -> "This month"
        start == now.minusMonths(1).withDayOfMonth(1) &&
            end == now.withDayOfMonth(1).minusDays(1) -> "Last month"
        start == now.minusDays(29) && end == now -> "Last 30 days"
        start == now.minusDays(89) && end == now -> "Last 3 months"
        start == now.minusDays(181) && end == now -> "Last 6 months"
        start == now.minusDays(364) && end == now -> "Last year"
        else -> "Custom range"
    }
}

/** A day head for an ungrouped list: "13 Dec · Sun", plus Today / Yesterday when true. */
internal fun shortDayWithWeekday(
    dateMs: Long,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val d = Instant.ofEpochMilli(dateMs).atZone(zone).toLocalDate()
    val base = "${DAY_MONTH.format(d)} · ${weekdayShort(d)}"
    return when (d) {
        now -> "$base · Today"
        now.minusDays(1) -> "$base · Yesterday"
        else -> base
    }
}

/**
 * Row subtitle. Grouped by day, the day card header already carries the date, so it is left
 * out; ungrouped lists keep it. The head is only repeated when it is not already the title.
 */
internal fun rowSubtitleText(
    dateMs: Long,
    type: String,
    category: String,
    accountName: String?,
    excludeFromBudget: Boolean,
    grouped: Boolean,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): String = buildList {
    if (!grouped) add(shortDayWithWeekday(dateMs, now, zone))
    // The adjustment tag below already names the head, so do not repeat it here.
    val head = if (excludeFromBudget && category == "Adjustment") "" else category
    if (type != "TRANSFER" && head.isNotBlank()) add(head)
    accountName?.takeIf { it.isNotBlank() }?.let { add(it) }
    if (excludeFromBudget) add("Adjustment")
}.joinToString(" · ")

internal enum class NetTone { POSITIVE, NEGATIVE, ZERO }

internal fun netTone(net: Double): NetTone = when {
    net > 0.004 -> NetTone.POSITIVE
    net < -0.004 -> NetTone.NEGATIVE
    else -> NetTone.ZERO
}

/** Position of a row inside one rounded card. */
internal enum class RowSlot { SINGLE, FIRST, MIDDLE, LAST }

internal fun rowSlot(index: Int, count: Int): RowSlot = when {
    count <= 1 -> RowSlot.SINGLE
    index <= 0 -> RowSlot.FIRST
    index >= count - 1 -> RowSlot.LAST
    else -> RowSlot.MIDDLE
}

/**
 * A day card always has a header above its rows, so the first row is flat-topped and the
 * last row carries the bottom corners. A one-row day therefore ends in LAST and still reads
 * as a fully rounded card with its header.
 */
internal fun dayRowSlot(index: Int, count: Int): RowSlot =
    if (index >= count - 1) RowSlot.LAST else RowSlot.MIDDLE

/** Fraction of the row width a swipe must cross before releasing hides it. */
internal const val HIDE_THRESHOLD = 0.5f

private val RELATIVE_LABEL_SUFFIXES = listOf(
    "Today", "Yesterday", "This week", "Last week", "This month", "Last month"
)

/**
 * Where the muted relative suffix starts in a cash-flow row label, or -1 when there is none.
 * Weekday text in "20 Nov · Wed" stays bright; only " · Today" / " · This week" fades.
 */
internal fun relativeLabelDot(label: String): Int =
    RELATIVE_LABEL_SUFFIXES.firstNotNullOfOrNull { suffix ->
        val tail = " · $suffix"
        if (label.endsWith(tail)) label.length - tail.length else null
    } ?: -1

internal fun hideThresholdCrossed(progress: Float): Boolean = progress >= HIDE_THRESHOLD

/** The one label the swipe panel and its accessibility action share. */
internal fun swipeActionLabel(hidden: Boolean): String = if (hidden) "Unhide" else "Hide"

/** Day total: money in minus money out. Transfers and people rows never move it. */
internal fun dayNet(txns: List<Txn>): Double =
    txns.filter { it.type == "INCOME" }.sumOf { it.amount } -
        txns.filter { it.type == "EXPENSE" }.sumOf { it.myAmount }
