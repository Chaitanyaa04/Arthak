package com.arthak.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil

/**
 * Charts shown in the Insights tab. They follow the Insights period chips at the top of the
 * screen, so every entry is already filtered to what the user can see, and the date range is
 * half-open [fromDate, toDateExclusive) in the device timezone.
 */
private val INSIGHT_DAY_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val INSIGHT_MONTH_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

/** Chart kinds offered in Insights. The per-head Budget bar has no global equivalent. */
internal val INSIGHT_CHART_TYPES: List<HeadChartType> = listOf(
    HeadChartType.COLUMNS,
    HeadChartType.PACE,
    HeadChartType.MERCHANTS,
    HeadChartType.CALENDAR,
    HeadChartType.SPREAD,
    HeadChartType.PIE,
    HeadChartType.RING,
    HeadChartType.RADAR
)

internal fun isInsightChartType(type: HeadChartType): Boolean = type in INSIGHT_CHART_TYPES

/** First-run Insights cards: pie, ring, radar and a column overview. */
internal fun defaultInsightCharts(): List<HeadChart> = listOf(
    HeadChart("insight-pie", HeadChartType.PIE, ChartPeriod.ONE_M),
    HeadChart("insight-ring", HeadChartType.RING, ChartPeriod.ONE_M),
    HeadChart("insight-radar", HeadChartType.RADAR, ChartPeriod.ONE_M),
    HeadChart("insight-columns", HeadChartType.COLUMNS, ChartPeriod.ONE_M)
)

/**
 * Converts the Insights millisecond range into local calendar dates. "All time" starts at the
 * earliest visible spend entry, falling back to the last 30 days when there is nothing yet.
 */
internal fun insightChartRange(
    txns: List<Txn>,
    fromMs: Long,
    toMs: Long,
    zone: ZoneId = ZoneId.systemDefault()
): Pair<LocalDate, LocalDate> {
    if (toMs <= 0L) {
        val today = LocalDate.now(zone)
        return today.minusDays(29) to today.plusDays(1)
    }
    val to = Instant.ofEpochMilli(toMs).atZone(zone).toLocalDate()
    val from = if (fromMs > 0L) {
        Instant.ofEpochMilli(fromMs).atZone(zone).toLocalDate()
    } else {
        txns.asSequence()
            .filter(::isChartSpend)
            .map { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }
            .filter { it.isBefore(to) }
            .minOrNull()
            ?: to.minusDays(30)
    }
    return (if (!from.isBefore(to)) to.minusDays(1) else from) to to
}

/**
 * Builds one chart from visible Insights entries. The range is already chosen by the Insights
 * period, so buckets adapt to its span: up to 45 days daily, up to 270 days weekly, otherwise
 * monthly. Returns null only for BUDGET, which is not available in Insights.
 */
fun buildInsightChart(
    type: HeadChartType,
    txns: List<Txn>,
    fromDate: LocalDate,
    toDateExclusive: LocalDate,
    zone: ZoneId = ZoneId.systemDefault()
): HeadChartData? {
    if (!isInsightChartType(type)) return null
    val from = if (!fromDate.isBefore(toDateExclusive)) toDateExclusive.minusDays(1) else fromDate
    val to = toDateExclusive
    val entries = txns.filter(::isChartSpend).filter { t ->
        val day = chartLocalDate(t.date, zone)
        !day.isBefore(from) && day.isBefore(to)
    }
    val window = ChartWindow(
        from = from,
        to = to,
        fromMs = from.atStartOfDay(zone).toInstant().toEpochMilli(),
        toMs = to.atStartOfDay(zone).toInstant().toEpochMilli(),
        months = 1
    )
    return when (type) {
        HeadChartType.COLUMNS -> buildInsightColumns(entries, window, zone)
        HeadChartType.PACE -> buildInsightPace(entries, window, zone)
        HeadChartType.MERCHANTS -> buildMerchants(entries)
        HeadChartType.CALENDAR -> buildCalendar(entries, window, zone)
        HeadChartType.SPREAD -> buildSpread(entries)
        HeadChartType.PIE -> buildShare(
            entries, ring = false, fallback = CHART_UNCATEGORISED, zone = zone
        ) { it.category }
        HeadChartType.RING -> buildShare(
            entries, ring = true, fallback = CHART_NO_MERCHANT, zone = zone
        ) { it.merchant }
        HeadChartType.RADAR -> buildWeekdayRadar(entries, zone)
        HeadChartType.BUDGET -> null
    }
}

private fun buildInsightColumns(
    entries: List<Txn>,
    window: ChartWindow,
    zone: ZoneId
): ColumnChartData {
    val points = insightBucketPoints(entries, window, zone)
    return ColumnChartData(
        points = points,
        total = points.sumOf { it.value },
        maxValue = maxOf(0.0, points.maxOfOrNull { it.value } ?: 0.0),
        minValue = minOf(0.0, points.minOfOrNull { it.value } ?: 0.0),
        txnCount = entries.size
    )
}

private fun buildInsightPace(
    entries: List<Txn>,
    window: ChartWindow,
    zone: ZoneId
): PaceChartData {
    val columns = buildInsightColumns(entries, window, zone)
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

private enum class InsightBucket { DAY, WEEK, MONTH }

private fun insightBucketKind(days: Long): InsightBucket = when {
    days <= 45L -> InsightBucket.DAY
    days <= 270L -> InsightBucket.WEEK
    else -> InsightBucket.MONTH
}

/** Bucket spans chosen only from the selected range, never from the entries themselves. */
private fun insightBucketRanges(window: ChartWindow): List<Pair<LocalDate, LocalDate>> {
    val days = ChronoUnit.DAYS.between(window.from, window.to).toInt().coerceAtLeast(1)
    return when (insightBucketKind(days.toLong())) {
        InsightBucket.DAY -> (0 until days).map { index ->
            val start = window.from.plusDays(index.toLong())
            start to start.plusDays(1)
        }
        InsightBucket.WEEK -> {
            // Balanced week buckets: no stray one-day tail on 6M windows.
            val count = ceil(days / 7.0).toInt().coerceAtLeast(1)
            (0 until count).map { index ->
                val start = window.from.plusDays(index.toLong() * days / count)
                val end = window.from.plusDays((index + 1L) * days / count)
                start to end
            }
        }
        InsightBucket.MONTH -> {
            val ranges = ArrayList<Pair<LocalDate, LocalDate>>()
            var index = 0
            while (true) {
                val start = if (index == 0) window.from else window.from.plusMonths(index.toLong())
                if (!start.isBefore(window.to)) break
                val end = minOf(window.from.plusMonths((index + 1).toLong()), window.to)
                if (!end.isAfter(start)) break
                ranges += start to end
                index++
            }
            ranges.ifEmpty { listOf(window.from to window.to) }
        }
    }
}

private fun insightBucketPoints(
    entries: List<Txn>,
    window: ChartWindow,
    zone: ZoneId
): List<ChartPoint> {
    val byDay = entries.groupBy { chartLocalDate(it.date, zone) }
    val kind = insightBucketKind(ChronoUnit.DAYS.between(window.from, window.to))
    return insightBucketRanges(window).map { (start, end) ->
        val list = byDay.filterKeys { day -> !day.isBefore(start) && day.isBefore(end) }.values.flatten()
        val label = when (kind) {
            InsightBucket.MONTH -> INSIGHT_MONTH_FMT.format(start)
            else -> INSIGHT_DAY_FMT.format(start)
        }
        ChartPoint(label, list.sumOf { signedChartSpend(it) }, list.size, start)
    }
}
