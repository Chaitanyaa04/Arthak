package com.arthak.app

import android.app.DatePickerDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

private const val FLOW_DAY = 0
private const val FLOW_MONTH = 1
private const val FLOW_WEEK = 2
private const val RANGE_CUSTOM = 5

private data class CashBucket(val label: String, val from: Long, val to: Long, val net: Double, val inflow: Double, val outflow: Double)
private enum class DrillKind { TRANSACTIONS, DAILY_AVERAGE, BIGGEST_DAY, WEEKLY_RHYTHM }
private data class DrillRequest(
    val kind: DrillKind, val title: String, val subtitle: String, val from: Long, val to: Long,
    val head: String? = null, val merchant: String? = null, val tag: String? = null, val day: Long? = null,
    /** Cash-flow rows exclude adjustments, so their drill-down must use the same rule. */
    val includeAdjustments: Boolean = true
)

fun trendSeries(txns: List<Txn>, days: Int, now: LocalDate = LocalDate.now()): List<Pair<String, Double>> {
    if (days <= 0) return emptyList()
    val start = now.minusDays((days - 1).toLong())
    val byDate = txns.filter { it.date >= dayMillis(start) }.groupBy { it.date }
    val anchor = (days - 1) / 7 * 7
    val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    var balance = 0.0
    var cursor = start
    // Points are oldest to newest. Walk every day once so the line is the running balance at
    // each tick; the previous version pre-added the whole window and then added it again.
    return (anchor downTo 0 step 7).map { ago ->
        val d = now.minusDays(ago.toLong())
        while (!cursor.isAfter(d)) {
            balance += byDate[dayMillis(cursor)]?.sumOf { it.accountDelta() } ?: 0.0
            cursor = cursor.plusDays(1)
        }
        fmt.format(d) to balance
    }
}

private fun prettyDate(ms: Long): String = DateTimeFormatter.ofPattern("d MMM yy", Locale.ENGLISH)
    .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate())
private fun rangeText(from: Long, to: Long): String =
    "${prettyDate(from)} – ${prettyDate((to - 86_400_000L).coerceAtLeast(from))}"

/** Whole days in a half-open range, for the "92 days" hint under the period. */
private fun dayCount(from: Long, to: Long): Long =
    if (from <= 0L) 0L else ((to - from) / 86_400_000L).coerceAtLeast(0L)

/**
 * Day heads read date first, then the weekday after a middle dot, then Today / Yesterday
 * only when true: "20 Nov · Wed · Today". Every row gets the same three parts so the column
 * never drifts.
 */
private val CASH_MONTH_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
private val WEEKDAY_FMT = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val CASH_WEEK_DAY_MONTH_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private fun cashDayLabel(d: LocalDate): String {
    val base = "${CASH_WEEK_DAY_MONTH_FMT.format(d)} · ${WEEKDAY_FMT.format(d)}"
    val today = LocalDate.now()
    return when (d) {
        today -> "$base · Today"
        today.minusDays(1) -> "$base · Yesterday"
        else -> base
    }
}

/** Day head for any stored millisecond timestamp: the same three-part shape as the flow rows. */
private fun cashDayFromMillis(ms: Long): String =
    cashDayLabel(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate())

/** Always "20 Nov – 26 Nov", then the relative word when it is true. One column, no drift. */
private fun cashWeekLabel(start: LocalDate, endExclusive: LocalDate, today: LocalDate): String {
    val last = endExclusive.minusDays(1)
    val range = "${CASH_WEEK_DAY_MONTH_FMT.format(start)} – ${CASH_WEEK_DAY_MONTH_FMT.format(last)}"
    val thisMonday = today.with(DayOfWeek.MONDAY)
    return when (start) {
        thisMonday -> "$range · This week"
        thisMonday.minusWeeks(1) -> "$range · Last week"
        else -> range
    }
}

private fun cashMonthLabel(start: LocalDate, ago: Int): String {
    val month = CASH_MONTH_FMT.format(start)
    return when (ago) {
        0 -> "$month · This month"
        1 -> "$month · Last month"
        else -> month
    }
}

private fun selectedRange(range: Int, cFrom: Long, cTo: Long, now: LocalDate = LocalDate.now()): Pair<Long, Long> {
    if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) return cFrom to cTo
    val end = dayMillis(now.plusDays(1))
    return when (range.coerceIn(0, 4)) {
        0 -> dayMillis(now.minusDays(29)) to end
        1 -> dayMillis(now.minusDays(89)) to end
        2 -> dayMillis(now.minusDays(181)) to end
        3 -> dayMillis(now.minusDays(364)) to end
        else -> 0L to end
    }
}
private fun previousRange(range: Int, cFrom: Long, cTo: Long, now: LocalDate = LocalDate.now()): Pair<Long, Long>? {
    if (range in 0..3) {
        val days = listOf(30L, 90L, 182L, 365L)[range]
        return dayMillis(now.minusDays(days * 2 - 1)) to dayMillis(now.minusDays(days - 1))
    }
    if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) {
        val fromDate = Instant.ofEpochMilli(cFrom).atZone(ZoneId.systemDefault()).toLocalDate()
        val toDate = Instant.ofEpochMilli(cTo - 1).atZone(ZoneId.systemDefault()).toLocalDate()
        val len = ChronoUnit.DAYS.between(fromDate, toDate) + 1
        return dayMillis(fromDate.minusDays(len)) to cFrom
    }
    return null
}
private fun inRange(date: Long, from: Long, to: Long) = date >= from && date < to
private fun isSpendTxn(t: Txn) = t.type == "EXPENSE" && !t.excludeFromBudget
private fun isIncomeTxn(t: Txn) = t.type == "INCOME" && !t.excludeFromBudget
private fun isAdjustmentTxn(t: Txn) = t.excludeFromBudget && (t.type == "INCOME" || t.type == "EXPENSE")

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val accs by vm.accounts.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    var range by rememberSaveable { mutableIntStateOf(1) }
    var cFrom by rememberSaveable { mutableLongStateOf(0L) }
    var cTo by rememberSaveable { mutableLongStateOf(0L) }
    var flowMode by rememberSaveable { mutableIntStateOf(FLOW_WEEK) }
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var drill by remember { mutableStateOf<DrillRequest?>(null) }
    val savedSections by vm.prefs.insightsOrder.collectAsState()
    val hiddenKeys by vm.prefs.insightsHidden.collectAsState()
    var hiddenSheet by remember { mutableStateOf(false) }
    var periodSheet by remember { mutableStateOf(false) }
    val sections = remember(savedSections) {
        savedSections.filterNot { it.startsWith("-") }.map { it.removePrefix("-") }
    }
    // "Keep out of Insights" is a view-only filter: ledger, balances and budgets are untouched.
    val visibleTxns = remember(txns, hiddenKeys) { txns.filter { insightHideKey(it) !in hiddenKeys } }
    val hiddenTxns = remember(txns, hiddenKeys) { txns.filter { insightHideKey(it) in hiddenKeys } }

    val now = LocalDate.now()
    val (lo, hi) = selectedRange(range, cFrom, cTo, now)
    val ex = remember(visibleTxns, lo, hi) { visibleTxns.filter { isSpendTxn(it) && inRange(it.date, lo, hi) } }
    val total = ex.sumOf { it.myAmount }
    val cats = ex.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.myAmount } }.toList().sortedByDescending { it.second }
    val merchants = ex.filter { it.merchant.isNotBlank() }.groupBy { it.merchant.trim() }
        .mapValues { e -> e.value.sumOf { it.myAmount } }.toList().sortedByDescending { it.second }
    val tags = ex.filter { it.tag.isNotBlank() }.groupBy { "#" + it.tag.trim() }
        .mapValues { e -> e.value.sumOf { it.myAmount } }.toList().sortedByDescending { it.second }
    val series = remember(visibleTxns, accs, lo, hi) {
        balanceTrendSeries(visibleTxns, accs.sumOf { it.openingBalance }, lo, hi)
    }
    val topCat = cats.firstOrNull(); val topMer = merchants.firstOrNull()
    val byDate = ex.groupBy { it.date }.mapValues { e -> e.value.sumOf { it.myAmount } }
    val busiest = byDate.maxByOrNull { it.value }
    val active = byDate.size.coerceAtLeast(1)
    val avg = total / active
    // A short daily-spend shape, ending on the last day of the chosen period.
    val spark = remember(ex, hi) {
        if (hi <= 0L) emptyList() else {
            val end = Instant.ofEpochMilli(hi - 86_400_000L).atZone(ZoneId.systemDefault()).toLocalDate()
            (13 downTo 0).map { back -> byDate[dayMillis(end.minusDays(back.toLong()))] ?: 0.0 }
        }
    }
    val prev = previousRange(range, cFrom, cTo, now)
    val prevSpend = prev?.let { (pLo, pHi) -> visibleTxns.filter { isSpendTxn(it) && inRange(it.date, pLo, pHi) }.sumOf { it.myAmount } } ?: 0.0
    val hasPrev = prev != null && prevSpend > 0.0
    val chg = if (hasPrev) ((total - prevSpend) / prevSpend) * 100 else 0.0
    val up = total >= prevSpend
    val periodLabel = if (range == RANGE_CUSTOM && cFrom > 0L && cTo > cFrom) rangeText(cFrom, cTo)
        else listOf("Last 30 days", "Last 3 months", "Last 6 months", "Last year", "All time")[range.coerceIn(0, 4)]
    val periodDetail = when {
        range == 4 -> "Everything you have recorded"
        lo <= 0L -> "Everything you have recorded"
        else -> "${rangeText(lo, hi)} · ${dayCount(lo, hi)} days"
    }

    LazyColumn(modifier.fillMaxSize().background(L.bg)) {
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(L.bg).padding(horizontal = 24.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Cap("Period", color = L.text)
                    Spacer(Modifier.weight(1f))
                    if (hiddenTxns.isNotEmpty()) {
                        Row(
                            Modifier.clip(RoundedCornerShape(20.dp)).clickable { hiddenSheet = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.VisibilityOff, null, tint = L.muted, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${hiddenTxns.size} hidden", color = L.muted, fontSize = 11.sp)
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(periodDetail, color = L.muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1M", "3M", "6M", "1Y", "All", "Custom").forEachIndexed { i, l ->
                        Chip(l, range == i) { if (i == RANGE_CUSTOM) periodSheet = true else range = i }
                    }
                }
            }
            Hairline()
        }
        item {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cap("Total spend · $periodLabel", Modifier.weight(1f), color = L.text)
                    // The exclusion rule matters, but not on every glance: it lives behind the info dot.
                    InfoTip("Excludes balance adjustments, budget-excluded rows and anything you keep out of Insights.")
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Num(inr(total), size = 48.sp, weight = FontWeight.Light)
                    if (hasPrev) {
                        Spacer(Modifier.width(10.dp))
                        DeltaPill(chg, up, Modifier.padding(bottom = 7.dp))
                    }
                }
                if (spark.size > 1) {
                    Spacer(Modifier.height(12.dp))
                    Sparkline(
                        spark, Modifier.fillMaxWidth().height(40.dp),
                        L.accent.copy(alpha = 0.62f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "${inr(avg)} a day · $active active day${if (active == 1) "" else "s"}",
                    color = L.muted, fontSize = 12.sp,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
        sections.forEach { section ->
            when (section) {
                "cashflow" -> item {
                    CashFlow(visibleTxns, flowMode, { flowMode = it }) { b ->
                        drill = DrillRequest(
                            DrillKind.TRANSACTIONS, b.label, rangeText(b.from, b.to), b.from, b.to,
                            includeAdjustments = false
                        )
                    }
                }
                "cards" -> item {
                    Column {
                        SectionBand("What stands out")
                        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsightCard(
                                "Daily average", inrS(avg), "$active days counted", periodLabel,
                                Modifier.weight(1f)
                            ) { drill = DrillRequest(DrillKind.DAILY_AVERAGE, "Daily average", periodLabel, lo, hi) }
                            InsightCard(
                                "Biggest day", busiest?.let { inrS(it.value) } ?: "—",
                                busiest?.let { dayLabel(it.key) } ?: "No spending yet",
                                busiest?.let { prettyDate(it.key) } ?: "—",
                                Modifier.weight(1f), tint = L.red
                            ) {
                                busiest?.let { b -> drill = DrillRequest(DrillKind.BIGGEST_DAY, "Biggest day", dayHeading(b.key), b.key, b.key + 86_400_000L, day = b.key) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InsightCard(
                                "Top head", topCat?.first ?: "—",
                                topCat?.let { val pct = if (total > 0) (it.second / total * 100).toInt() else 0; "${inrS(it.second)} · $pct%" } ?: "No data",
                                periodLabel, Modifier.weight(1f)
                            ) {
                                topCat?.let { drill = DrillRequest(DrillKind.TRANSACTIONS, it.first, "Top head · $periodLabel", lo, hi, head = it.first) }
                            }
                            InsightCard(
                                "Top merchant", topMer?.first ?: "—",
                                topMer?.let { inrS(it.second) } ?: "No data",
                                periodLabel, Modifier.weight(1f)
                            ) {
                                topMer?.let { drill = DrillRequest(DrillKind.TRANSACTIONS, it.first, "Top merchant · $periodLabel", lo, hi, merchant = it.first) }
                            }
                        }
                        }
                    }
                    Hairline()
                }
                "compare" -> if (hasPrev) {
                    item { ComparisonCard(total, prevSpend, chg, up) }
                    item { Hairline() }
                }
                "balance" -> item {
                    Column {
                        SectionBand("Balance trend")
                        Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)).background(L.surface).padding(horizontal = 12.dp, vertical = 14.dp)) {
                            if (series.size > 1) TrendChart(series) else Text("Not enough data for a trend yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
                        }
                        Spacer(Modifier.height(24.dp))
                        Hairline()
                    }
                }
                "rhythm" -> item {
                    WeeklyRhythm(ex, weekOffset, onOffset = { weekOffset = it }, onDay = { day, label ->
                        drill = DrillRequest(DrillKind.TRANSACTIONS, label, "Weekly rhythm · $periodLabel", day, day + 86_400_000L, day = day)
                    }, onHead = { from, to ->
                        drill = DrillRequest(DrillKind.WEEKLY_RHYTHM, "Weekly rhythm", rangeText(from, to), from, to)
                    })
                    Spacer(Modifier.height(24.dp))
                    Hairline()
                }
                "heads" -> item { Ranked("Spend by head", cats, heads = true) { name -> drill = DrillRequest(DrillKind.TRANSACTIONS, name, "Head · $periodLabel", lo, hi, head = name) } }
                "merchants" -> item { Ranked("Top merchants", merchants) { name -> drill = DrillRequest(DrillKind.TRANSACTIONS, name, "Merchant · $periodLabel", lo, hi, merchant = name) } }
                "tags" -> item { Ranked("Spend by tag", tags) { name -> drill = DrillRequest(DrillKind.TRANSACTIONS, name, "Tag · $periodLabel", lo, hi, tag = name.removePrefix("#")) } }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }

    drill?.let { d -> DrillSheet(d, visibleTxns, names, peopleNames, vm) { drill = null } }
    if (periodSheet) CustomPeriodSheet(
        cFrom = cFrom, cTo = cTo,
        onApply = { f, t -> cFrom = f; cTo = t; range = RANGE_CUSTOM; periodSheet = false },
        onDismiss = { periodSheet = false }
    )
    if (hiddenSheet) HiddenInsightsSheet(
        hidden = hiddenTxns, names = names, people = peopleNames,
        onRestore = { vm.prefs.setInsightHidden(it, false) },
        onOpen = { hiddenSheet = false; if (!it.type.startsWith("PERSON")) vm.edit(it) },
        onDismiss = { hiddenSheet = false }
    )
}

/**
 * Notion-style range calendar: tap a start date, then an end date, and the days in between
 * fill with one accent band while both ends stay emphasised. Apply only lights up once there
 * is a real span, so an accidental single tap can never replace the period.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomPeriodSheet(cFrom: Long, cTo: Long, onApply: (Long, Long) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    fun monthStart(d: LocalDate) = d.withDayOfMonth(1)
    fun utc(d: LocalDate): Long = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun local(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

    val initialFrom = if (cFrom > 0L) Instant.ofEpochMilli(cFrom).atZone(zone).toLocalDate() else null
    val initialTo = if (initialFrom != null && cTo > cFrom)
        Instant.ofEpochMilli(cTo - 1).atZone(zone).toLocalDate() else null
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialFrom?.let { utc(it) },
        initialSelectedEndDateMillis = initialTo?.let { utc(it) }
    )

    val startMs = picker.selectedStartDateMillis
    val endMs = picker.selectedEndDateMillis
    val startDay = startMs?.let { local(it) }
    val endDay = endMs?.let { local(it) }
    val valid = startDay != null && endDay != null
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    val days = if (startDay != null && endDay != null) {
        val endEx = if (endDay.isAfter(startDay)) endDay.plusDays(1) else startDay.plusDays(1)
        ChronoUnit.DAYS.between(startDay, endEx)
    } else 0L
    val detail = when {
        startDay != null && endDay != null ->
            "${fmt.format(startDay)} – ${fmt.format(endDay)} · $days day${if (days == 1L) "" else "s"}"
        else -> "Tap a start date, then an end date"
    }

    fun applyRange(f: LocalDate, endExclusive: LocalDate) {
        val safeEnd = if (endExclusive.isAfter(f)) endExclusive else f.plusDays(1)
        picker.setSelection(utc(f), utc(safeEnd.minusDays(1)))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border)) }
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            SheetHeader("Custom period", detail, onDismiss)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("This month", "Last month", "Last 90 days", "This year").forEach { label ->
                    Chip(label, false) {
                        when (label) {
                            "This month" -> applyRange(monthStart(today), today.plusDays(1))
                            "Last month" -> applyRange(monthStart(today.minusMonths(1)), monthStart(today))
                            "Last 90 days" -> applyRange(today.minusDays(89), today.plusDays(1))
                            else -> applyRange(LocalDate.of(today.year, 1, 1), today.plusDays(1))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            DateRangePicker(
                state = picker,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                title = null,
                headline = null,
                showModeToggle = false
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", onDismiss, Modifier.weight(1f), filled = false)
                MonoButton("Apply", {
                    val a = startDay
                    val b = endDay
                    if (a != null && b != null) {
                        val endEx = if (b.isAfter(a)) b.plusDays(1) else a.plusDays(1)
                        onApply(dayMillis(a), dayMillis(endEx))
                    }
                }, Modifier.weight(1f), enabled = valid)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * The restore list for "keep out of Insights". Hiding is view-only, so this sheet is the
 * one place that proves nothing was deleted from the ledger.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HiddenInsightsSheet(
    hidden: List<Txn>, names: Map<Long, String>, people: Map<Long, String>,
    onRestore: (Txn) -> Unit, onOpen: (Txn) -> Unit, onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.bg,
        dragHandle = {
            Box(
                Modifier.statusBarsPadding()
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(L.border)
            )
        }
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.72f)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                SheetHeader("Hidden from Insights", "Still counted in your ledger, budgets and balances.", onDismiss)
            }
            Hairline()
            if (hidden.isEmpty()) {
                Text(
                    "Nothing is hidden. Swipe an entry in a drill-down to keep it out of Insights.",
                    color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp)
                )
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)
                ) {
                    val days = hidden.sortedByDescending { it.date }.groupBy { it.date }.entries.toList()
                    days.forEachIndexed { dayIndex, (date, list) ->
                        val net = dayNet(list)
                        item(key = "hid-$date") { DayCardHeader(date, net, false) }
                        itemsIndexed(list, key = { _, t -> "hx-${t.id}" }) { i, t ->
                            InsightDayRow(
                                t, names, people, dayRowSlot(i, list.size), hidden = true,
                                onOpen = { onOpen(t) }, onHide = {}, onUnhide = { onRestore(t) }
                            )
                        }
                        if (dayIndex != days.lastIndex) item(key = "hgap-$date") { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
    }
}

/**
 * The original "What stands out" tile: a fixed-height card with an outline, the value in the
 * middle and two lines of context. Keeping all four the same height is what makes the 2×2 grid
 * look symmetrical again.
 */
@Composable
private fun InsightCard(
    label: String, value: String, note: String, date: String,
    modifier: Modifier = Modifier, tint: Color = L.text, onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.height(122.dp).clip(shape).background(L.surface).border(1.dp, L.border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cap(label, Modifier.weight(1f), color = L.muted)
            if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.size(14.dp))
        }
        Text(value, color = tint, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Column {
            Text(note, color = L.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(date, color = L.muted.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DeltaPill(change: Double, up: Boolean, modifier: Modifier = Modifier) {
    val pct = abs(change).toInt()
    val tone = if (up) L.red else L.green
    val arrow = if (up) "↑" else "↓"
    Row(
        modifier.clip(RoundedCornerShape(50)).background(tone.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "$arrow $pct% vs last period", color = tone, fontSize = 11.sp,
            fontWeight = FontWeight.Medium, maxLines = 1
        )
    }
}

@Composable
fun ComparisonCard(total: Double, previous: Double, change: Double, up: Boolean) {
    val d = abs(change).toInt(); val same = abs(total - previous) < 0.01
    val main = when { previous <= 0.0 -> "No previous period"; same -> "Same as last period"; else -> "$d% ${if (up) "more" else "less"} than last period" }
    val sub = when { previous <= 0.0 -> "—"; same -> inrS(previous); else -> "${if (up) "+" else "-"}${inrS(abs(total - previous))} vs ${inrS(previous)}" }
    Column(Modifier.padding(24.dp)) {
        Cap("Compared to last period", color = L.text); Spacer(Modifier.height(8.dp))
        Text(main, color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Light); Spacer(Modifier.height(4.dp))
        Text(sub, color = L.muted, fontSize = 14.sp); Spacer(Modifier.height(10.dp))
        val mx = max(total, previous).takeIf { it > 0 } ?: 1.0
        Text("This period", color = L.muted, fontSize = 11.sp); ThinProgress(total, mx, height = 6.dp, fill = L.text)
        Spacer(Modifier.height(8.dp))
        Text("Last period", color = L.muted, fontSize = 11.sp); ThinProgress(previous, mx, height = 6.dp, fill = L.muted)
    }
}

@Composable
private fun WeeklyRhythm(ex: List<Txn>, offset: Int, onOffset: (Int) -> Unit, onDay: (Long, String) -> Unit, onHead: (Long, Long) -> Unit) {
    val today = LocalDate.now()
    // Always Monday–Sunday, regardless of which day it is today. Offset 0 is this week.
    val thisMonday = today.with(DayOfWeek.MONDAY)
    val start = thisMonday.plusWeeks(offset.toLong())
    val end = start.plusDays(6)
    val days = (0..6).map { start.plusDays(it.toLong()) }
    val by = days.associateWith { d -> ex.filter { it.date == dayMillis(d) }.sumOf { it.myAmount } }
    val maxV = by.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0; val total = by.values.sum()
    Column {
        Row(
            Modifier.fillMaxWidth().background(L.surface.copy(alpha = 0.55f))
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).clickable { onHead(dayMillis(start), dayMillis(end.plusDays(1))) }) {
                Text(
                    "Weekly rhythm", color = L.text, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp
                )
                Text(cashWeekLabel(start, end.plusDays(1), today), color = L.muted, fontSize = 11.sp)
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).tactile { onOffset(offset - 1) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Previous week", tint = L.muted, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape).then(
                    if (offset < 0) Modifier.tactile { onOffset(offset + 1) } else Modifier
                ),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Next week", tint = if (offset < 0) L.muted else L.border, modifier = Modifier.size(20.dp)) }
        }
        Hairline()
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                days.forEach { d ->
                    val v = by[d] ?: 0.0
                    Column(Modifier.weight(1f).fillMaxHeight().clickable { onDay(dayMillis(d), dayHeading(dayMillis(d))) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        Box(Modifier.fillMaxWidth().height((72 * (v / maxV)).dp.coerceAtLeast(if (v > 0) 4.dp else 0.dp)).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(if (v > 0) L.accent else L.border.copy(alpha = 0.45f)))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { days.forEach { Text(WEEKDAY_FMT.format(it), Modifier.weight(1f), color = L.muted, fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 1) } }
            Spacer(Modifier.height(8.dp))
            Text("${inrS(total)} this week · Monday to Sunday, tap a bar for that day", color = L.muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun TrendChart(series: List<Pair<String, Double>>) {
    val vals = series.map { it.second }
    val min = vals.minOrNull() ?: 0.0; val mx = vals.maxOrNull() ?: 1.0; val range = (mx - min).takeIf { it > 0 } ?: 1.0
    val accent = L.accent
    Column {
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val step = size.width / (vals.size - 1).coerceAtLeast(1)
            val pts = vals.mapIndexed { i, v -> androidx.compose.ui.geometry.Offset(i * step, (size.height - ((v - min) / range * size.height).toFloat())) }
            for (i in 0 until pts.lastIndex) {
                drawLine(accent, pts[i], pts[i + 1], strokeWidth = 3f)
            }
            pts.forEach { p -> drawCircle(accent, 4f, p) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(series.first().first, series[series.size / 2].first, series.last().first).forEach { label -> Text(label, color = L.muted, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun CashFlow(txns: List<Txn>, mode: Int, onMode: (Int) -> Unit, onOpen: (CashBucket) -> Unit) {
    val now = LocalDate.now()
    val rows = remember(txns, mode, now) {
        val build: (String, Long, Long) -> CashBucket = { label, a, b ->
            val r = txns.filter { inRange(it.date, a, b) }
            val inflow = r.filter(::isIncomeTxn).sumOf { it.amount }
            val outflow = r.filter(::isSpendTxn).sumOf { it.myAmount }
            CashBucket(label, a, b, inflow - outflow, inflow, outflow)
        }
        when (mode) {
            FLOW_WEEK -> {
                // Monday-first weeks, ascending: this week first, then older weeks.
                val thisMonday = now.with(DayOfWeek.MONDAY)
                (0..5).map { ago ->
                    val start = thisMonday.minusWeeks(ago.toLong())
                    val end = start.plusDays(6)
                    build(cashWeekLabel(start, end.plusDays(1), now), dayMillis(start), dayMillis(end.plusDays(1)))
                }
            }
            FLOW_MONTH -> (0..5).map { ago ->
                val m = now.minusMonths(ago.toLong())
                val start = m.withDayOfMonth(1)
                val end = m.withDayOfMonth(m.lengthOfMonth())
                build(cashMonthLabel(start, ago), dayMillis(start), dayMillis(end.plusDays(1)))
            }
            else -> (0..6).map { ago ->
                val d = now.minusDays(ago.toLong())
                build(cashDayLabel(d), dayMillis(d), dayMillis(d.plusDays(1)))
            }
        }
    }
    Column {
        SectionBand("Cash flow", "Tap a row for details")
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp)) {
            UnderlineTabs(
                labels = listOf("Day", "Week", "Month"),
                selected = when (mode) { FLOW_WEEK -> 1; FLOW_MONTH -> 2; else -> 0 },
                onSelect = { onMode(when (it) { 1 -> FLOW_WEEK; 2 -> FLOW_MONTH; else -> FLOW_DAY }) }
            )
        }
        rows.forEach { row ->
            // No progress bar here: the amount and the drill-down tell the story, and a bar
            // scaled against the period's own maximum was more noise than signal.
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(row) }.padding(horizontal = 24.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The dates and weekday stay bright; only "· Today / · This week" is faded.
                val cut = relativeLabelDot(row.label)
                Text(
                    buildAnnotatedString {
                        if (cut < 0) append(row.label)
                        else {
                            append(row.label.substring(0, cut))
                            withStyle(SpanStyle(color = L.muted)) { append(row.label.substring(cut)) }
                        }
                    },
                    color = L.text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1
                )
                Num(inrS(row.net), size = 14.sp, color = if (row.net >= 0) L.green else L.red)
                Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
            Hairline()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrillSheet(request: DrillRequest, txns: List<Txn>, names: Map<Long, String>, people: Map<Long, String>, vm: MainViewModel, onDismiss: () -> Unit) {
    var sort by rememberSaveable(request.title, request.from, request.to, request.kind.name, request.includeAdjustments) { mutableStateOf("NEWEST") }
    var selectedFlows by rememberSaveable(request.title, request.from, request.to, request.kind.name, request.includeAdjustments) { mutableStateOf(listOf<String>()) }
    var selectedAccounts by rememberSaveable(request.title, request.from, request.to, request.kind.name, request.includeAdjustments) { mutableStateOf(listOf<Long>()) }
    var selectedHeads by rememberSaveable(request.title, request.from, request.to, request.kind.name, request.includeAdjustments) { mutableStateOf(listOf<String>()) }
    var selectedMerchants by rememberSaveable(request.title, request.from, request.to, request.kind.name, request.includeAdjustments) { mutableStateOf(listOf<String>()) }

    val base = remember(txns, request) {
        txns.filter { inRange(it.date, request.from, request.to) }.filter { t ->
            if (request.kind == DrillKind.WEEKLY_RHYTHM) return@filter isSpendTxn(t)
            isSpendTxn(t) || isIncomeTxn(t) || (request.includeAdjustments && isAdjustmentTxn(t))
        }
    }
    val accounts = remember(base, names) { base.map { it.accountId }.distinct().mapNotNull { id -> names[id]?.let { id to it } }.sortedBy { it.second } }
    val heads = remember(base) { base.map { it.category }.filter { it.isNotBlank() }.distinct().sorted() }
    val merchants = remember(base) { base.map { it.merchant.trim() }.filter { it.isNotBlank() }.distinct().sorted() }

    val filtered = remember(base, sort, selectedFlows, selectedAccounts, selectedHeads, selectedMerchants, request) {
        base.asSequence()
            .filter { t -> request.day == null || t.date == request.day }
            .filter { t -> request.head == null || t.category == request.head }
            .filter { t -> request.merchant == null || t.merchant.trim() == request.merchant }
            .filter { t -> request.tag == null || t.tag.trim() == request.tag }
            .filter { t -> selectedAccounts.isEmpty() || selectedAccounts.any { it == t.accountId || it == t.toAccountId } }
            .filter { t -> selectedHeads.isEmpty() || t.category in selectedHeads }
            .filter { t -> selectedMerchants.isEmpty() || t.merchant.trim() in selectedMerchants }
            .filter { t -> selectedFlows.isEmpty() || selectedFlows.any { f -> when (f) { "IN" -> t.type == "INCOME"; "OUT" -> t.type == "EXPENSE"; "ADJ" -> isAdjustmentTxn(t); else -> true } } }
            .let { seq -> when (sort) { "OLDEST" -> seq.sortedBy { it.date }; "HIGH" -> seq.sortedByDescending { abs(if (it.type == "INCOME") it.amount else it.myAmount) }; "LOW" -> seq.sortedBy { abs(if (it.type == "INCOME") it.amount else it.myAmount) }; else -> seq.sortedByDescending { it.date } } }
            .toList()
    }
    val spent = filtered.filter(::isSpendTxn).sumOf { it.myAmount }
    val got = filtered.filter(::isIncomeTxn).sumOf { it.amount }
    val adj = filtered.filter(::isAdjustmentTxn).sumOf { if (it.type == "INCOME") it.amount else -it.amount }
    val paren by vm.prefs.parenNegatives.collectAsState()
    var hideTarget by remember { mutableStateOf<Txn?>(null) }
    val onOpen: (Txn) -> Unit = { t ->
        onDismiss()
        if (!t.type.startsWith("PERSON")) vm.edit(t)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = L.bg,
        dragHandle = {
            Box(
                Modifier.statusBarsPadding()
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(L.border)
            )
        }
    ) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            item {
                Text(
                    periodName(request.from, request.to),
                    color = L.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold
                )
                Text(
                    rangeSubtitle(request.from, request.to, filtered.size),
                    color = L.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                )
                DrillFilters(
                    sort = sort, onSort = { sort = it },
                    accounts = accounts, selectedAccounts = selectedAccounts,
                    onToggleAccount = { id -> selectedAccounts = if (id in selectedAccounts) selectedAccounts - id else selectedAccounts + id },
                    heads = heads, selectedHeads = selectedHeads,
                    onToggleHead = { h -> selectedHeads = if (h in selectedHeads) selectedHeads - h else selectedHeads + h },
                    merchants = merchants, selectedMerchants = selectedMerchants,
                    onToggleMerchant = { m -> selectedMerchants = if (m in selectedMerchants) selectedMerchants - m else selectedMerchants + m },
                    selectedFlows = selectedFlows,
                    onToggleFlow = { f -> selectedFlows = if (f in selectedFlows) selectedFlows - f else selectedFlows + f },
                    lockHead = request.head != null, lockMerchant = request.merchant != null,
                    allowAdjustments = request.includeAdjustments,
                    spendOnly = request.kind == DrillKind.WEEKLY_RHYTHM
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SummaryBox("In", inrS(got), L.green, Modifier.weight(1f))
                    SummaryBox("Out", inrS(spent), L.red, Modifier.weight(1f))
                    SummaryBox("Net", inrS(got - spent + adj), if (got - spent + adj >= 0) L.green else L.red, Modifier.weight(1f))
                }
                if (adj != 0.0) { Spacer(Modifier.height(8.dp)); Text("Adjustments net ${inrS(adj)} · excluded from spend analytics.", color = L.muted, fontSize = 12.sp) }
                Spacer(Modifier.height(10.dp))
            }
            if (request.kind == DrillKind.DAILY_AVERAGE) item { DailyAverageDetail(filtered, request.from, request.to) }
            if (request.kind == DrillKind.WEEKLY_RHYTHM) item { WeeklyRhythmDetail(filtered) }
            if (filtered.isEmpty()) item {
                Text("Nothing matches these filters.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            } else if (sort == "NEWEST" || sort == "OLDEST") {
                // One lazy item per row, shaped by position, so a long day never becomes one giant item.
                val days = filtered.groupBy { it.date }.entries.toList()
                days.forEachIndexed { dayIndex, (date, list) ->
                    val net = dayNet(list)
                    item(key = "day-$date") { DayCardHeader(date, net, paren) }
                    itemsIndexed(list, key = { _, t -> t.id }) { i, t ->
                        InsightDayRow(
                            t, names, people, dayRowSlot(i, list.size),
                            onOpen = { onOpen(t) }, onHide = { hideTarget = t }
                        )
                    }
                    if (dayIndex != days.lastIndex) item(key = "gap-$date") { Spacer(Modifier.height(12.dp)) }
                }
            } else {
                itemsIndexed(filtered, key = { _, t -> t.id }) { i, t ->
                    InsightFlatRow(
                        t, names, people,
                        divider = i != filtered.lastIndex,
                        onOpen = { onOpen(t) }, onHide = { hideTarget = t }
                    )
                }
            }
        }
    }

    hideTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { hideTarget = null },
            containerColor = L.surface,
            shape = RoundedCornerShape(16.dp),
            title = { Text("Keep out of Insights?", color = L.text, fontSize = 18.sp) },
            text = {
                Text(
                    "This only hides the entry from Insights. Your ledger, balances and budgets stay exactly the same, and you can restore it any time from the hidden list.",
                    color = L.muted, fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton({ vm.prefs.setInsightHidden(t, true); hideTarget = null }) {
                    Text("Hide", color = L.text)
                }
            },
            dismissButton = {
                TextButton({ hideTarget = null }) { Text("Cancel", color = L.muted) }
            }
        )
    }
}

private enum class FilterKind { ACCOUNT, HEAD, MERCHANT, FLOW }

private data class DrillChip(val kind: FilterKind, val value: String, val label: String)

private val DRILL_SORT_OPTIONS = listOf("NEWEST" to "Newest", "OLDEST" to "Oldest", "HIGH" to "Amount ↓", "LOW" to "Amount ↑")
private val DRILL_FLOW_OPTIONS = listOf("IN" to "In", "OUT" to "Out", "ADJ" to "Adjustments")

private fun flowLabel(v: String): String = DRILL_FLOW_OPTIONS.firstOrNull { it.first == v }?.second ?: v
private fun filterKindTitle(kind: FilterKind): String = when (kind) {
    FilterKind.ACCOUNT -> "Account"
    FilterKind.HEAD -> "Head"
    FilterKind.MERCHANT -> "Merchant"
    FilterKind.FLOW -> "Flow"
}

/**
 * Notion-style filter/sort bar: a Sort dropdown, a faded separator, then the active
 * filter chips and a "+" that opens a dimension picker. Clearing a chip reopens its
 * dimension with a frozen Delete row at the bottom of the popover.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrillFilters(
    sort: String,
    onSort: (String) -> Unit,
    accounts: List<Pair<Long, String>>,
    selectedAccounts: List<Long>,
    onToggleAccount: (Long) -> Unit,
    heads: List<String>,
    selectedHeads: List<String>,
    onToggleHead: (String) -> Unit,
    merchants: List<String>,
    selectedMerchants: List<String>,
    onToggleMerchant: (String) -> Unit,
    selectedFlows: List<String>,
    onToggleFlow: (String) -> Unit,
    lockHead: Boolean,
    lockMerchant: Boolean,
    allowAdjustments: Boolean = true,
    spendOnly: Boolean = false,
) {
    var sortOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    var pickerKind by remember { mutableStateOf<FilterKind?>(null) }

    val chips = buildList {
        selectedAccounts.forEach { id ->
            accounts.firstOrNull { it.first == id }?.let { (_, name) -> add(DrillChip(FilterKind.ACCOUNT, id.toString(), name)) }
        }
        selectedHeads.forEach { add(DrillChip(FilterKind.HEAD, it, it)) }
        selectedMerchants.forEach { add(DrillChip(FilterKind.MERCHANT, it, it)) }
        if (!spendOnly) selectedFlows.forEach { add(DrillChip(FilterKind.FLOW, it, flowLabel(it))) }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // 1) Sort — a single main head with a dropdown of sort options.
        Box {
            DrillPill(label = "Sort", active = sort != "NEWEST", trailing = true) { sortOpen = true }
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                DRILL_SORT_OPTIONS.forEach { (key, label) ->
                    DrillMenuOption(label = label, selected = sort == key) { onSort(key); sortOpen = false }
                }
            }
        }

        // Faded divider between Sort and the filter chips.
        Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(18.dp).background(L.border.copy(alpha = 0.45f)))

        // 2) Scrollable filter chips + "+" with one popover anchored to this area.
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                chips.forEach { c ->
                    DrillPill(label = c.label, active = true) {
                        pickerKind = c.kind
                        filterOpen = true
                    }
                }
                DrillAddPill { pickerKind = null; filterOpen = true }
            }

            DropdownMenu(
                expanded = filterOpen,
                onDismissRequest = { filterOpen = false; pickerKind = null },
                modifier = Modifier.widthIn(min = 230.dp, max = 320.dp)
            ) {
                val kind = pickerKind
                if (kind == null) {
                    DrillMenuHeader("Add a filter")
                    if (accounts.isNotEmpty()) DrillMenuDimension("Account", selectedAccounts.size) { pickerKind = FilterKind.ACCOUNT }
                    if (!lockHead && heads.isNotEmpty()) DrillMenuDimension("Head", selectedHeads.size) { pickerKind = FilterKind.HEAD }
                    if (!lockMerchant && merchants.isNotEmpty()) DrillMenuDimension("Merchant", selectedMerchants.size) { pickerKind = FilterKind.MERCHANT }
                    if (!spendOnly) DrillMenuDimension("Flow", selectedFlows.size) { pickerKind = FilterKind.FLOW }
                } else {
                    DrillMenuHeader(filterKindTitle(kind), showBack = true) { pickerKind = null }
                    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                        when (kind) {
                            FilterKind.ACCOUNT -> accounts.forEach { (id, name) ->
                                DrillMenuOption(label = name, selected = id in selectedAccounts) { onToggleAccount(id) }
                            }
                            FilterKind.HEAD -> heads.forEach { h ->
                                DrillMenuOption(label = h, selected = h in selectedHeads) { onToggleHead(h) }
                            }
                            FilterKind.MERCHANT -> merchants.forEach { m ->
                                DrillMenuOption(label = m, selected = m in selectedMerchants) { onToggleMerchant(m) }
                            }
                            FilterKind.FLOW -> DRILL_FLOW_OPTIONS
                                .filter { allowAdjustments || it.first != "ADJ" }
                                .forEach { (key, label) ->
                                    DrillMenuOption(label = label, selected = key in selectedFlows) { onToggleFlow(key) }
                                }
                        }
                    }
                    // Frozen footer: stays visible while the options above scroll.
                    Box(Modifier.fillMaxWidth().height(1.dp).background(L.border.copy(alpha = 0.4f)))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                when (kind) {
                                    FilterKind.ACCOUNT -> selectedAccounts.toList().forEach(onToggleAccount)
                                    FilterKind.HEAD -> selectedHeads.toList().forEach(onToggleHead)
                                    FilterKind.MERCHANT -> selectedMerchants.toList().forEach(onToggleMerchant)
                                    FilterKind.FLOW -> selectedFlows.toList().forEach(onToggleFlow)
                                }
                                filterOpen = false
                            }.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = L.red, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete filter", color = L.red, fontSize = 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .tactile { filterOpen = false }.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("Done", color = L.text, fontSize = 13.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrillPill(label: String, active: Boolean, trailing: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.clickable(onClick = onClick).minimumInteractiveComponentSize()
            .clip(shape)
            .then(if (active) Modifier.background(L.accent) else Modifier.border(1.dp, L.border, shape).background(L.surface))
            .padding(start = 14.dp, end = if (trailing) 8.dp else 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = if (active) L.onAccent else L.text, fontSize = 12.sp, maxLines = 1)
        if (trailing) {
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = if (active) L.onAccent else L.muted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun DrillAddPill(onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.clickable(onClick = onClick).minimumInteractiveComponentSize()
            .clip(shape).border(1.dp, L.border, shape).background(L.surface)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Add, contentDescription = "Add filter", tint = L.muted, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text("Filter", color = L.muted, fontSize = 12.sp)
    }
}

@Composable
private fun DrillMenuHeader(title: String, showBack: Boolean = false, onBack: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (showBack) 6.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(50)).tactile(onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = L.muted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(4.dp))
        }
        Text(title, color = L.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DrillMenuDimension(label: String, count: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = L.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (count > 0) Text("$count", color = L.accent, fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = L.muted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun DrillMenuOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = L.text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = L.accent, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun DailyAverageDetail(items: List<Txn>, from: Long, to: Long) {
    val days = items.filter(::isSpendTxn).groupBy { it.date }.map { (d, list) -> d to list.sumOf { it.myAmount } }.sortedByDescending { it.second }
    val active = days.size.coerceAtLeast(1); val total = days.sumOf { it.second }
    Column(Modifier.padding(bottom = 12.dp)) {
        Text("Average ${inrS(total / active)} across $active active day${if (active == 1) "" else "s"} in ${rangeText(from, to)}.", color = L.muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        days.take(5).forEach { (d, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(cashDayFromMillis(d), color = L.text, fontSize = 13.sp, modifier = Modifier.weight(1f)); Num(inrS(v), size = 13.sp, color = L.red) } }
        Hairline(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun WeeklyRhythmDetail(items: List<Txn>) {
    val byDay = (1..7).map { dow ->
        val label = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH).format(java.time.DayOfWeek.of(dow))
        val v = items.filter(::isSpendTxn).filter { Instant.ofEpochMilli(it.date).atZone(ZoneId.systemDefault()).dayOfWeek.value == dow }.sumOf { it.myAmount }
        label to v
    }
    val maxV = byDay.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1.0
    Column(Modifier.padding(bottom = 12.dp)) {
        byDay.forEach { (label, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label.take(3), color = L.muted, fontSize = 12.sp, modifier = Modifier.width(34.dp)); ThinProgress(v, maxV, modifier = Modifier.weight(1f), height = 5.dp); Spacer(Modifier.width(10.dp)); Num(inrS(v), size = 12.sp) } }
        Hairline(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SummaryBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(L.surface).padding(horizontal = 12.dp, vertical = 10.dp)) { Cap(label); Spacer(Modifier.height(4.dp)); Num(value, size = 15.sp, color = color) }
}

private fun txnTitle(t: Txn, names: Map<Long, String>, people: Map<Long, String>): String = when (t.type) {
    "TRANSFER" -> "${names[t.accountId] ?: "Account"} → ${t.toAccountId?.let { names[it] } ?: "Account"}"
    "PERSON_OUT" -> "Lent to ${people[t.personId] ?: "someone"}"
    "PERSON_IN" -> "Received from ${people[t.personId] ?: "someone"}"
    "PERSON_ADJ" -> "${people[t.personId] ?: "Someone"} paid for you"
    // Show the real transaction first: note, then merchant, and only fall back to the head.
    else -> t.note.trim().ifBlank { t.merchant.trim() }.ifBlank { t.category }.ifBlank { "Entry" }
}

private fun txnSub(t: Txn, names: Map<Long, String>, grouped: Boolean): String =
    rowSubtitleText(
        dateMs = t.date, type = t.type, category = t.category,
        accountName = names[t.accountId], excludeFromBudget = t.excludeFromBudget, grouped = grouped
    )

@Composable
private fun PeriodLine(
    t: Txn, names: Map<Long, String>, people: Map<Long, String>, grouped: Boolean,
    onOpen: () -> Unit
) {
    val amount = if (t.type == "INCOME") t.amount else -t.myAmount
    val title = txnTitle(t, names, people)
    val sub = txnSub(t, names, grouped)
    // Head icon on the left, description in the middle, amount on the right. No reserved
    // gutter: with the eye moved into the swipe panel, content starts at the normal margin.
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeadTile(t.category, 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = L.text, fontSize = 14.sp, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(sub, color = L.muted, fontSize = 11.sp, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Num(inrS(amount), size = 14.sp, color = when { t.type == "INCOME" -> L.green; t.type == "EXPENSE" -> L.red; else -> L.muted })
    }
}

private val INSIGHT_CARD_RADIUS = 12.dp

private fun insightShape(slot: RowSlot): Shape = when (slot) {
    RowSlot.SINGLE -> RoundedCornerShape(INSIGHT_CARD_RADIUS)
    RowSlot.FIRST -> RoundedCornerShape(topStart = INSIGHT_CARD_RADIUS, topEnd = INSIGHT_CARD_RADIUS)
    RowSlot.MIDDLE -> RectangleShape
    RowSlot.LAST -> RoundedCornerShape(bottomStart = INSIGHT_CARD_RADIUS, bottomEnd = INSIGHT_CARD_RADIUS)
}

/** OLED keeps the screen black, so the card paints the screen colour; other themes use the fill. */
@Composable
private fun insightCardFill(): Color =
    if (L.dayCardFill.alpha == 0f) L.bg else L.dayCardFill

@Composable
private fun insightDivider(): Color =
    if (L.dayCardBorder.alpha > 0f) L.dayCardBorder.copy(alpha = 0.09f)
    else L.border.copy(alpha = 0.7f)

/**
 * Draws only the outer silhouette of a segmented card: top corners on the first segment,
 * side rails on the middle, bottom corners on the last. The straight part of the rounded
 * rectangle is pushed outside the row and clipped, which turns one stroke into a clean
 * single outer edge without doubling at the joins.
 */
private fun Modifier.insightCardOutline(slot: RowSlot, color: Color, radius: Dp): Modifier =
    if (color.alpha == 0f) this else drawWithContent {
        drawContent()
        val r = radius.toPx()
        val stroke = 1.dp.toPx()
        val half = stroke / 2f
        val top = when (slot) {
            RowSlot.SINGLE, RowSlot.FIRST -> half
            RowSlot.MIDDLE, RowSlot.LAST -> -r
        }
        val bottom = when (slot) {
            RowSlot.SINGLE, RowSlot.LAST -> size.height - half
            RowSlot.FIRST, RowSlot.MIDDLE -> size.height + r
        }
        clipRect(0f, 0f, size.width, size.height) {
            drawRoundRect(
                color = color,
                topLeft = Offset(half, top),
                size = Size(size.width - stroke, bottom - top),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(stroke)
            )
        }
    }

@Composable
internal fun DayCardHeader(date: Long, net: Double, paren: Boolean) {
    val shape = insightShape(RowSlot.FIRST)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(insightCardFill())
            .insightCardOutline(RowSlot.FIRST, L.dayCardBorder, INSIGHT_CARD_RADIUS)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                dayHeading(date), color = L.text, fontSize = 12.sp,
                fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp,
                modifier = Modifier.weight(1f), maxLines = 1
            )
            NetPill(net, paren)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(insightDivider()))
    }
}

/** A quiet "Net ₹X" pill: colour says the sign, position says it belongs to the day. */
@Composable
private fun NetPill(net: Double, paren: Boolean) {
    val tone = netTone(net)
    val fg = when (tone) {
        NetTone.POSITIVE -> L.green
        NetTone.NEGATIVE -> L.red
        NetTone.ZERO -> L.muted
    }
    val bg = when (tone) {
        NetTone.POSITIVE -> L.green.copy(alpha = 0.12f)
        NetTone.NEGATIVE -> L.red.copy(alpha = 0.12f)
        NetTone.ZERO -> L.border.copy(alpha = 0.35f)
    }
    Row(
        Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Net", color = L.muted, fontSize = 11.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(6.dp))
        Text(
            fmtMoney(net, paren), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

/**
 * Swipe toward the start to reveal one full-height action panel. Releasing past the
 * threshold runs exactly the same hide/unhide path the old trailing eye used.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeHideBox(
    hidden: Boolean, shape: Shape,
    onHide: () -> Unit, onUnhide: () -> Unit,
    content: @Composable () -> Unit
) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            it == SwipeToDismissBoxValue.Settled || it == SwipeToDismissBoxValue.EndToStart
        }
    )
    val haptics = LocalHapticFeedback.current
    val hapticsOn = LocalHaptics.current
    var crossed by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { hideThresholdCrossed(state.progress) }.collect { over ->
            if (over && !crossed && hapticsOn) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            crossed = over
        }
    }
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) {
            if (hidden) onUnhide() else onHide()
            state.reset()
        }
    }
    Box(Modifier.fillMaxWidth().clip(shape)) {
        SwipeToDismissBox(
            state = state,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true,
            backgroundContent = {
                Box(Modifier.fillMaxSize().background(L.raised)) {
                    Box(
                        Modifier.fillMaxHeight().width(72.dp).align(Alignment.CenterEnd),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = swipeActionLabel(hidden),
                            tint = L.muted, modifier = Modifier.size(20.dp)
                        )
                    }
                }
            },
            modifier = Modifier.semantics {
                customActions = listOf(
                    CustomAccessibilityAction(swipeActionLabel(hidden)) {
                        if (hidden) onUnhide() else onHide()
                        true
                    }
                )
            }
        ) { content() }
    }
}

@Composable
internal fun InsightDayRow(
    t: Txn, names: Map<Long, String>, people: Map<Long, String>, slot: RowSlot,
    hidden: Boolean = false, onOpen: () -> Unit, onHide: (() -> Unit)? = null, onUnhide: () -> Unit = {}
) {
    val shape = insightShape(slot)
    val row = @Composable {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(insightCardFill())
                .insightCardOutline(slot, L.dayCardBorder, INSIGHT_CARD_RADIUS)
        ) {
            PeriodLine(t, names, people, grouped = true, onOpen = onOpen)
            if (slot != RowSlot.LAST) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(insightDivider()))
            }
        }
    }
    // Insights rows swipe to hide from analytics; Budget reuses the card without that gesture.
    if (onHide == null) row() else SwipeHideBox(hidden, shape, onHide, onUnhide) { row() }
}

@Composable
private fun InsightFlatRow(
    t: Txn, names: Map<Long, String>, people: Map<Long, String>,
    divider: Boolean, onOpen: () -> Unit, onHide: () -> Unit
) {
    SwipeHideBox(false, RectangleShape, onHide, {}) {
        Column(Modifier.fillMaxWidth().background(L.bg)) {
            PeriodLine(t, names, people, grouped = false, onOpen = onOpen)
            if (divider) Hairline()
        }
    }
}

@Composable
fun Ranked(title: String, rows: List<Pair<String, Double>>, heads: Boolean = false, onClick: ((String) -> Unit)? = null) {
    val top = rows.take(8); val maxV = top.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1.0
    Column {
        SectionBand(title)
        if (top.isEmpty()) Text("No data yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        top.forEach { (name, v) ->
            Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick(name) } else Modifier).padding(horizontal = 24.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                if (heads) { HeadTile(name, 30.dp); Spacer(Modifier.width(12.dp)) }
                Column(Modifier.weight(1f)) { Text(name, color = L.text, fontSize = 14.sp, maxLines = 1); Spacer(Modifier.height(6.dp)); ThinProgress(v, maxV, height = 3.dp) }
                Spacer(Modifier.width(12.dp)); Num(inrS(v), size = 14.sp)
                if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
        }
        Spacer(Modifier.height(12.dp)); Hairline()
    }
}
