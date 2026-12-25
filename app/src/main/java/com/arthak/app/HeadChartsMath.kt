package com.arthak.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/** Card kinds offered by the per-head Charts section. Stored by their stable key. */
enum class HeadChartType(val key: String) {
    COLUMNS("COLUMNS"),
    PACE("PACE"),
    MERCHANTS("MERCHANTS"),
    CALENDAR("CALENDAR"),
    SPREAD("SPREAD"),
    BUDGET("BUDGET"),
    PIE("PIE"),
    RING("RING"),
    RADAR("RADAR");

    companion object {
        fun fromKey(key: String): HeadChartType? = entries.firstOrNull { it.key == key }
    }
}

/** Rolling look-back windows. [months] also scales the monthly cap for the budget bar. */
enum class ChartPeriod(val key: String, val months: Int) {
    ONE_M("1M", 1),
    THREE_M("3M", 3),
    SIX_M("6M", 6),
    ONE_Y("1Y", 12);

    companion object {
        fun fromKey(key: String): ChartPeriod? = entries.firstOrNull { it.key == key }
    }
}

/** One saved card for a head. [id] lets duplicate chart types and periods coexist. */
data class HeadChart(val id: String, val type: HeadChartType, val period: ChartPeriod)

data class ChartWindow(
    val from: LocalDate,
    val to: LocalDate,
    val fromMs: Long,
    val toMs: Long,
    val months: Int
)

data class ChartPoint(
    val label: String,
    val value: Double,
    val count: Int = 0,
    val date: LocalDate? = null,
    /** A second value for the same bucket, such as bucket spend on a pace point. */
    val secondary: Double = 0.0
)

sealed class HeadChartData {
    abstract val total: Double
    abstract val hasData: Boolean
}

data class ColumnChartData(
    val points: List<ChartPoint>,
    override val total: Double,
    val maxValue: Double,
    val minValue: Double,
    val txnCount: Int
) : HeadChartData() {
    override val hasData: Boolean get() = txnCount > 0
}

data class PaceChartData(
    val points: List<ChartPoint>,
    override val total: Double,
    val dailyAverage: Double,
    val maxValue: Double,
    val minValue: Double,
    val elapsedDays: Int,
    val txnCount: Int
) : HeadChartData() {
    override val hasData: Boolean get() = txnCount > 0
}

data class MerchantChartData(
    val points: List<ChartPoint>,
    override val total: Double,
    val topMerchant: ChartPoint?,
    val txnCount: Int
) : HeadChartData() {
    override val hasData: Boolean get() = points.isNotEmpty()
}

data class CalendarChartData(
    val days: List<ChartPoint>,
    override val total: Double,
    val busiest: ChartPoint?,
    val maxValue: Double,
    val activeDays: Int,
    val txnCount: Int,
    val fromDate: LocalDate,
    val toDateExclusive: LocalDate
) : HeadChartData() {
    override val hasData: Boolean get() = txnCount > 0
}

data class SpreadChartData(
    val bands: List<ChartPoint>,
    override val total: Double,
    val average: Double,
    val median: Double,
    val entryCount: Int
) : HeadChartData() {
    override val hasData: Boolean get() = entryCount > 0
}

data class BudgetChartData(
    val spent: Double,
    val budget: Double,
    val fraction: Double,
    val over: Double,
    val overBudget: Boolean,
    val months: Int,
    val txnCount: Int
) : HeadChartData() {
    override val total: Double get() = spent
    override val hasData: Boolean get() = budget > 0.0
}

/** One positive share of net spend for a pie or ring card. */
data class ShareSlice(val label: String, val value: Double, val count: Int)

data class ShareChartData(
    val slices: List<ShareSlice>,
    override val total: Double,
    val txnCount: Int,
    /** True for a ring/donut, false for a filled pie. */
    val ring: Boolean = false
) : HeadChartData() {
    override val hasData: Boolean get() = slices.isNotEmpty() && total > 0.004
}

/** Net spend on the seven weekdays, drawn on a radar card. */
data class RadarChartData(
    val axes: List<ChartPoint>,
    override val total: Double,
    val maxValue: Double,
    val txnCount: Int
) : HeadChartData() {
    override val hasData: Boolean get() = txnCount > 0 && axes.any { it.value > 0.004 }
}

/** Same spend rule as the Insights chart filter. */
internal fun isChartSpend(t: Txn): Boolean = t.type == "EXPENSE" && !t.excludeFromBudget

/** Net spend: refunds subtract from the head's period total. */
internal fun signedChartSpend(t: Txn): Double = if (t.isRefund) -t.myAmount else t.myAmount

internal const val CHART_NO_MERCHANT = "No merchant"
internal const val CHART_UNCATEGORISED = "Uncategorized"
internal const val CHART_MERCHANT_LIMIT = 6
internal const val CHART_SHARE_SLICES = 6

private val SPREAD_BANDS: List<Pair<String, Double>> = listOf(
    "Under 100" to 100.0,
    "100-500" to 500.0,
    "500-1k" to 1_000.0,
    "1k-2k" to 2_000.0,
    "2k-5k" to 5_000.0,
    "5k-10k" to 10_000.0,
    "10k+" to Double.POSITIVE_INFINITY
)

private val DAY_LABEL_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val MONTH_LABEL_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

/** Local midnight to local midnight for the rolling window ending today. */
fun chartWindow(period: ChartPeriod, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): ChartWindow {
    val from = when (period) {
        ChartPeriod.ONE_M -> today.minusDays(29)
        else -> today.minusMonths(period.months.toLong()).plusDays(1)
    }
    val to = today.plusDays(1)
    return ChartWindow(
        from = from,
        to = to,
        fromMs = from.atStartOfDay(zone).toInstant().toEpochMilli(),
        toMs = to.atStartOfDay(zone).toInstant().toEpochMilli(),
        months = period.months
    )
}

private fun localDate(ms: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/**
 * Visible head rows in the window, restricted to spend entries. Hidden-from-Insights rows are
 * filtered by the caller before this list is passed in.
 */
internal fun chartHeadEntries(
    txns: List<Txn>,
    head: String,
    heads: List<MonthHead>,
    window: ChartWindow
): List<Txn> {
    // Only a real, non-excluded expense head can have a chart series.
    val headRow = heads.firstOrNull { it.name == head && it.name.isNotEmpty() } ?: return emptyList()
    if (headRow.excluded) return emptyList()
    return budgetHeadEntries(txns, head, window.fromMs, window.toMs, heads).filter(::isChartSpend)
}

/**
 * Builds the data for one card. Returns null only for a budget bar on a head without a positive
 * cap. [txns] is expected to already exclude transactions hidden from Insights.
 */
fun buildHeadChart(
    type: HeadChartType,
    period: ChartPeriod,
    head: String,
    txns: List<Txn>,
    today: LocalDate,
    heads: List<MonthHead>,
    monthlyCap: Double = 0.0,
    zone: ZoneId = ZoneId.systemDefault()
): HeadChartData? {
    if (type == HeadChartType.BUDGET && (!monthlyCap.isFinite() || monthlyCap <= 0.0)) return null
    val window = chartWindow(period, today, zone)
    val entries = chartHeadEntries(txns, head, heads, window)
    return when (type) {
        HeadChartType.COLUMNS -> buildColumns(entries, period, window, zone)
        HeadChartType.PACE -> buildPace(entries, period, window, zone)
        HeadChartType.MERCHANTS -> buildMerchants(entries)
        HeadChartType.CALENDAR -> buildCalendar(entries, window, zone)
        HeadChartType.SPREAD -> buildSpread(entries)
        HeadChartType.BUDGET -> buildBudget(entries, period, monthlyCap)
        HeadChartType.PIE -> buildShare(entries, ring = false, fallback = CHART_NO_MERCHANT, zone = zone) {
            it.merchant
        }
        HeadChartType.RING -> buildShare(entries, ring = true, fallback = "No day", zone = zone) {
            weekdayShort(chartLocalDate(it.date, zone).dayOfWeek)
        }
        HeadChartType.RADAR -> buildWeekdayRadar(entries, zone)
    }
}

private fun buildColumns(entries: List<Txn>, period: ChartPeriod, window: ChartWindow, zone: ZoneId): ColumnChartData {
    val total = entries.sumOf { signedChartSpend(it) }
    val points: List<ChartPoint> = when (period) {
        ChartPeriod.ONE_M -> {
            val byDay = entries.groupBy { localDate(it.date, zone) }
            generateSequence(window.from) { it.plusDays(1) }
                .takeWhile { it.isBefore(window.to) }
                .map { day ->
                    val list = byDay[day].orEmpty()
                    ChartPoint(
                        DAY_LABEL_FMT.format(day), list.sumOf { signedChartSpend(it) },
                        list.size, day
                    )
                }
                .toList()
        }
        ChartPeriod.ONE_Y -> {
            (0 until period.months).map { index ->
                val start = window.from.plusMonths(index.toLong())
                val end = minOf(start.plusMonths(1), window.to)
                val list = entries.filter { t ->
                    val day = localDate(t.date, zone)
                    !day.isBefore(start) && day.isBefore(end)
                }
                ChartPoint(
                    MONTH_LABEL_FMT.format(start), list.sumOf { signedChartSpend(it) },
                    list.size, start
                )
            }
        }
        else -> {
            val days = ChronoUnit.DAYS.between(window.from, window.to).toInt().coerceAtLeast(1)
            val count = ceil(days / 7.0).toInt().coerceAtLeast(1)
            // Balanced week buckets: a 6M window (183 days) spreads 27 buckets evenly instead of
            // leaving a single stray day at the end.
            (0 until count).map { index ->
                val start = window.from.plusDays(index.toLong() * days / count)
                val end = window.from.plusDays((index + 1).toLong() * days / count)
                val list = entries.filter { t ->
                    val day = localDate(t.date, zone)
                    !day.isBefore(start) && day.isBefore(end)
                }
                ChartPoint(
                    DAY_LABEL_FMT.format(start), list.sumOf { signedChartSpend(it) },
                    list.size, start
                )
            }
        }
    }
    return ColumnChartData(
        points = points,
        total = total,
        maxValue = maxOf(0.0, points.maxOfOrNull { it.value } ?: 0.0),
        minValue = minOf(0.0, points.minOfOrNull { it.value } ?: 0.0),
        txnCount = entries.size
    )
}

private fun buildPace(entries: List<Txn>, period: ChartPeriod, window: ChartWindow, zone: ZoneId): PaceChartData {
    val columns = buildColumns(entries, period, window, zone)
    var running = 0.0
    val points = columns.points.map { point ->
        running += point.value
        ChartPoint(point.label, running, point.count, point.date, point.value)
    }
    val elapsed = ChronoUnit.DAYS.between(window.from, window.to).toInt().coerceAtLeast(1)
    return PaceChartData(
        points = points,
        total = columns.total,
        dailyAverage = columns.total / elapsed,
        maxValue = maxOf(0.0, points.maxOfOrNull { it.value } ?: 0.0),
        minValue = minOf(0.0, points.minOfOrNull { it.value } ?: 0.0),
        elapsedDays = elapsed,
        txnCount = columns.txnCount
    )
}

internal fun buildMerchants(entries: List<Txn>): MerchantChartData {
    val grouped = entries.groupBy { it.merchant.trim().ifEmpty { CHART_NO_MERCHANT } }
    val bars = grouped.map { (name, list) ->
        ChartPoint(name, list.sumOf { signedChartSpend(it) }, list.size)
    }
        .filter { it.value > 0.004 }
        .sortedWith(compareByDescending<ChartPoint> { it.value }.thenBy { it.label })
        .take(CHART_MERCHANT_LIMIT)
    return MerchantChartData(
        points = bars,
        total = entries.sumOf { signedChartSpend(it) },
        topMerchant = bars.firstOrNull(),
        txnCount = entries.size
    )
}

internal fun buildCalendar(entries: List<Txn>, window: ChartWindow, zone: ZoneId): CalendarChartData {
    val byDay = entries.groupBy { localDate(it.date, zone) }
    val days = generateSequence(window.from) { it.plusDays(1) }
        .takeWhile { it.isBefore(window.to) }
        .map { day ->
            val list = byDay[day].orEmpty()
            ChartPoint(
                DAY_LABEL_FMT.format(day), list.sumOf { signedChartSpend(it) },
                list.size, day
            )
        }
        .toList()
    val busiest = days.filter { it.value > 0.004 }.maxByOrNull { it.value }
    return CalendarChartData(
        days = days,
        total = days.sumOf { it.value },
        busiest = busiest,
        maxValue = busiest?.value ?: 0.0,
        activeDays = days.count { it.count > 0 },
        txnCount = entries.size,
        fromDate = window.from,
        toDateExclusive = window.to
    )
}

internal fun buildSpread(entries: List<Txn>): SpreadChartData {
    // A refund is not another amount band; the distribution describes money spent.
    val spends = entries.filter { !it.isRefund }.map { abs(it.myAmount) }.filter { it > 0.004 }
    val counts = IntArray(SPREAD_BANDS.size)
    val sums = DoubleArray(SPREAD_BANDS.size)
    spends.forEach { amount ->
        val index = SPREAD_BANDS.indexOfFirst { amount < it.second }
            .let { if (it < 0) SPREAD_BANDS.lastIndex else it }
        counts[index]++
        sums[index] += amount
    }
    val bands = SPREAD_BANDS.mapIndexed { index, (label, _) ->
        ChartPoint(label, counts[index].toDouble(), counts[index], secondary = sums[index])
    }
    val sorted = spends.sorted()
    val median = when {
        sorted.isEmpty() -> 0.0
        sorted.size % 2 == 1 -> sorted[sorted.size / 2]
        else -> (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }
    val total = spends.sum()
    return SpreadChartData(
        bands = bands,
        total = total,
        average = if (spends.isEmpty()) 0.0 else total / spends.size,
        median = median,
        entryCount = spends.size
    )
}

internal fun buildBudget(entries: List<Txn>, period: ChartPeriod, monthlyCap: Double): BudgetChartData {
    val spent = entries.sumOf { signedChartSpend(it) }
    val budget = monthlyCap * period.months
    val fraction = if (budget > 0.0) (spent / budget).coerceAtLeast(0.0) else 0.0
    return BudgetChartData(
        spent = spent,
        budget = budget,
        fraction = fraction,
        over = maxOf(0.0, spent - budget),
        overBudget = spent > budget + 0.004,
        months = period.months,
        txnCount = entries.size
    )
}

/** Local calendar date for an epoch-millisecond transaction timestamp. */
internal fun chartLocalDate(ms: Long, zone: ZoneId): LocalDate = localDate(ms, zone)

/** Short weekday label used by the ring and radar cards. */
internal fun weekdayShort(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Mon"
    DayOfWeek.TUESDAY -> "Tue"
    DayOfWeek.WEDNESDAY -> "Wed"
    DayOfWeek.THURSDAY -> "Thu"
    DayOfWeek.FRIDAY -> "Fri"
    DayOfWeek.SATURDAY -> "Sat"
    DayOfWeek.SUNDAY -> "Sun"
}

/**
 * Positive net-spend shares, sorted largest first. The top [CHART_SHARE_SLICES] groups stay
 * separate and everything after them is combined into "Other" so a pie or ring stays readable.
 */
internal fun buildShare(
    entries: List<Txn>,
    ring: Boolean,
    fallback: String,
    zone: ZoneId,
    dimension: (Txn) -> String
): ShareChartData {
    val grouped = entries.groupBy { dimension(it).trim().ifEmpty { fallback } }
    val all = grouped.map { (label, list) ->
        ShareSlice(label, list.sumOf { signedChartSpend(it) }, list.size)
    }
        .filter { it.value > 0.004 }
        .sortedWith(compareByDescending<ShareSlice> { it.value }.thenBy { it.label })
    val top = all.take(CHART_SHARE_SLICES)
    val rest = all.drop(CHART_SHARE_SLICES)
    val slices = if (rest.isEmpty()) top else top + ShareSlice(
        "Other", rest.sumOf { it.value }, rest.sumOf { it.count }
    )
    return ShareChartData(
        slices = slices,
        total = slices.sumOf { it.value },
        txnCount = entries.size,
        ring = ring
    )
}

/** Net spend on Monday..Sunday across every visible entry in the window. */
internal fun buildWeekdayRadar(entries: List<Txn>, zone: ZoneId): RadarChartData {
    val byDay = entries.groupBy { chartLocalDate(it.date, zone).dayOfWeek }
    val axes = DayOfWeek.entries.map { day ->
        val list = byDay[day].orEmpty()
        ChartPoint(weekdayShort(day), list.sumOf { signedChartSpend(it) }, list.size)
    }
    return RadarChartData(
        axes = axes,
        total = axes.sumOf { it.value },
        maxValue = maxOf(0.0, axes.maxOfOrNull { it.value } ?: 0.0),
        txnCount = entries.size
    )
}
