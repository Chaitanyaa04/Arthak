package com.arthak.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Everything the Charts section needs for one real expense head. [charts] is the saved order for
 * [head]; [txns] is already filtered to entries visible in Insights. [monthlyCap] is the head's
 * current standing amount when it has one, otherwise 0.
 */
data class HeadChartHost(
    val prefs: AppPrefs,
    val head: String,
    val charts: List<HeadChart>,
    val txns: List<Txn>,
    val heads: List<MonthHead>,
    val monthlyCap: Double,
    val today: LocalDate,
    val zone: ZoneId
)

internal data class RemovedHeadChart(val index: Int, val chart: HeadChart)

private val CHART_CANVAS_HEIGHT = 118.dp
private val CHART_CALENDAR_HEIGHT = 104.dp
private val CHART_SPREAD_HEIGHT = 96.dp
private val CHART_DAY_LABEL = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val CHART_LONG_DAY_LABEL = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/**
 * Collapsed by default and shown above the transaction list in the Budget head drill sheet.
 * Every chart is drawn with Compose Canvas only; cards use the existing sheet primitives.
 */
@Composable
internal fun HeadChartsSection(
    host: HeadChartHost,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    removed: RemovedHeadChart?,
    onRemoved: (RemovedHeadChart?) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Cap("Charts", Modifier.weight(1f), color = if (expanded) L.text else L.muted)
            Text(
                if (host.charts.isEmpty()) "Add"
                else "${host.charts.size} ${if (host.charts.size == 1) "chart" else "charts"}",
                color = L.muted, fontSize = 12.sp
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse charts" else "Expand charts",
                tint = L.muted, modifier = Modifier.size(20.dp)
            )
        }
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (host.charts.isEmpty()) {
                    Text(
                        "No charts yet. Add one to see how this head moves over time.",
                        color = L.muted, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                host.charts.forEachIndexed { index, chart ->
                    key(chart.id) {
                        val data = remember(
                            chart.type, chart.period, host.txns, host.head, host.heads,
                            host.monthlyCap, host.today, host.zone
                        ) {
                            buildHeadChart(
                                chart.type, chart.period, host.head, host.txns,
                                host.today, host.heads, host.monthlyCap, host.zone
                            )
                        }
                        HeadChartCard(
                            chart = chart,
                            data = data,
                            index = index,
                            count = host.charts.size,
                            onPeriod = { period -> host.prefs.setHeadChartPeriod(host.head, chart.id, period) },
                            onMove = { delta -> host.prefs.moveHeadChart(host.head, chart.id, delta) },
                            onRemove = {
                                val at = host.charts.indexOfFirst { it.id == chart.id }.coerceAtLeast(0)
                                val gone = host.prefs.removeHeadChart(host.head, chart.id)
                                if (gone != null) onRemoved(RemovedHeadChart(at, gone))
                            }
                        )
                    }
                }
                if (removed != null) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(L.raised)
                            .border(1.dp, L.border, RoundedCornerShape(14.dp))
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${removed.chart.type.title()} removed", Modifier.weight(1f),
                            color = L.text, fontSize = 13.sp
                        )
                        MonoButton(
                            "Undo",
                            {
                                host.prefs.restoreHeadChart(host.head, removed.index, removed.chart)
                                onRemoved(null)
                            },
                            filled = false, modifier = Modifier.heightIn(min = 44.dp)
                        )
                    }
                }
                MonoButton(
                    "+ Add chart", onAdd, Modifier.fillMaxWidth(),
                    filled = false, enabled = host.charts.size < MAX_HEAD_CHARTS
                )
                if (host.charts.size >= MAX_HEAD_CHARTS) {
                    Text(
                        "Up to $MAX_HEAD_CHARTS charts per head. Remove one to add another.",
                        color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeadChartCard(
    chart: HeadChart,
    data: HeadChartData?,
    index: Int,
    count: Int,
    onPeriod: (ChartPeriod) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit
) {
    var selected by remember(chart.id) { mutableStateOf<Int?>(null) }
    var budgetOpen by remember(chart.id) { mutableStateOf(false) }
    LaunchedEffect(chart.type, chart.period, chart.id) {
        selected = null
        budgetOpen = false
    }
    val headline = chartHeadline(chart.type, data)
    val detail = chartDetail(chart.type, data, selected, budgetOpen)
    SheetSection(label = chart.type.title(), info = chart.type.help()) {
        Column(Modifier.fillMaxWidth()) {
            Num(
                headline.value, color = if (headline.alert) L.warn else L.text,
                size = 22.sp, weight = FontWeight.Medium
            )
            Text(headline.caption, color = L.muted, fontSize = 12.sp)
        }
        ChartBody(
            data = data,
            selected = selected,
            onSelectIndex = { picked -> selected = if (selected == picked) null else picked },
            onTapBudget = { budgetOpen = !budgetOpen }
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartPeriod.entries.forEach { period ->
                Chip(
                    period.key, selected = chart.period == period,
                    onClick = { onPeriod(period) }
                )
            }
        }
        AnimatedContent(
            targetState = detail,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
            label = "chart-detail"
        ) { text ->
            Text(
                text, color = if (selected != null || budgetOpen) L.text else L.muted,
                fontSize = 12.sp, modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp)
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (index > 0) {
                IconAction(
                    Icons.Rounded.KeyboardArrowUp, "Move chart up",
                    { onMove(-1) }, tint = L.text
                )
            } else {
                Spacer(Modifier.size(44.dp))
            }
            if (index < count - 1) {
                IconAction(
                    Icons.Rounded.KeyboardArrowDown, "Move chart down",
                    { onMove(1) }, tint = L.text
                )
            } else {
                Spacer(Modifier.size(44.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                    .tactile(onRemove).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Delete, contentDescription = null,
                    tint = L.red, modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Remove", color = L.red, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun AddHeadChartSheet(
    host: HeadChartHost,
    onAdd: (HeadChartType, ChartPeriod) -> Boolean,
    onDismiss: () -> Unit
) {
    val choices = remember(host.monthlyCap) {
        HeadChartType.entries.filter {
            it != HeadChartType.BUDGET || (host.monthlyCap.isFinite() && host.monthlyCap > 0.0)
        }
    }
    var selectedType by remember { mutableStateOf(choices.firstOrNull() ?: HeadChartType.COLUMNS) }
    var period by remember { mutableStateOf(ChartPeriod.ONE_M) }
    var message by remember { mutableStateOf<String?>(null) }
    val atLimit = host.charts.size >= MAX_HEAD_CHARTS

    AppSheet(onDismiss = onDismiss, heightFraction = 0.88f) {
        SheetHeader(title = "Add chart", subtitle = host.head, onDismiss = onDismiss)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartPeriod.entries.forEach { option ->
                Chip(option.key, selected = period == option, tall = true, onClick = { period = option })
            }
        }
        Text(
            "Pick a chart type. Previews use this head's real entries for the chosen period.",
            color = L.muted, fontSize = 12.sp
        )
        choices.forEach { type ->
            val selected = type == selectedType
            val preview = remember(
                type, period, host.txns, host.head, host.heads,
                host.monthlyCap, host.today, host.zone
            ) {
                buildHeadChart(
                    type, period, host.head, host.txns,
                    host.today, host.heads, host.monthlyCap, host.zone
                )
            }
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape)
                    .background(if (selected) L.raised else L.surface)
                    .border(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) L.accent.copy(alpha = 0.6f) else L.border,
                        shape
                    )
                    .clickable(role = Role.RadioButton) { selectedType = type; message = null }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            type.title(), color = L.text, fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(type.help(), color = L.muted, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                    if (selected) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Rounded.CheckCircle, contentDescription = "Selected",
                            tint = L.accent, modifier = Modifier.size(20.dp)
                        )
                    }
                }
                ChartBody(data = preview, compact = true)
            }
        }
        if (message != null) Text(message!!, color = L.red, fontSize = 12.sp)
        MonoButton(
            if (selectedType == HeadChartType.BUDGET && host.monthlyCap <= 0.0) {
                "Set a cap to add this chart"
            } else {
                "Add ${selectedType.title().lowercase()}"
            },
            onClick = {
                if (atLimit) {
                    message = "Up to $MAX_HEAD_CHARTS charts fit on one head."
                } else if (!onAdd(selectedType, period)) {
                    message = "Could not add this chart. Try removing one first."
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !atLimit && selectedType in choices
        )
    }
}

// ---------- headlines, details and copy ----------

private data class ChartHeadline(val value: String, val caption: String, val alert: Boolean = false)

private fun HeadChartType.title(): String = when (this) {
    HeadChartType.COLUMNS -> "Spending columns"
    HeadChartType.PACE -> "Cumulative pace"
    HeadChartType.MERCHANTS -> "Top merchants"
    HeadChartType.CALENDAR -> "Spending calendar"
    HeadChartType.SPREAD -> "Amount spread"
    HeadChartType.BUDGET -> "Budget bar"
}

private fun HeadChartType.help(): String = when (this) {
    HeadChartType.COLUMNS -> "Net spend in each day, week or month of the period."
    HeadChartType.PACE -> "How net spend builds up across the period."
    HeadChartType.MERCHANTS -> "Top merchants by net spend, up to six."
    HeadChartType.CALENDAR -> "A heatmap of net spend for every day in the period."
    HeadChartType.SPREAD -> "How often entries land in each amount band."
    HeadChartType.BUDGET -> "Net spend against this head's month amount, scaled to the period."
}

private fun chartHint(type: HeadChartType): String = when (type) {
    HeadChartType.COLUMNS -> "Tap a bar to see its net spend."
    HeadChartType.PACE -> "Tap the line to see its net spend."
    HeadChartType.MERCHANTS -> "Tap a merchant to see its total."
    HeadChartType.CALENDAR -> "Tap a day to see its net spend."
    HeadChartType.SPREAD -> "Tap a band to see its entries."
    HeadChartType.BUDGET -> "Tap the bar to see what is left."
}

/** Signed money for a net figure; plain rupees when it is not negative. */
private fun chartMoney(v: Double): String =
    if (v < -0.004) signedRupees(v) else rupees(v.coerceAtLeast(0.0))

private fun entryWord(n: Int): String = if (n == 1) "entry" else "entries"

private fun chartHeadline(type: HeadChartType, data: HeadChartData?): ChartHeadline {
    if (data == null) return ChartHeadline("—", "Set an amount for this head")
    return when (type) {
        HeadChartType.COLUMNS -> {
            val d = data as ColumnChartData
            ChartHeadline(chartMoney(d.total), "Net spent · ${d.txnCount} ${entryWord(d.txnCount)}")
        }
        HeadChartType.PACE -> {
            val d = data as PaceChartData
            ChartHeadline(chartMoney(d.total), "Net spent · ${chartMoney(d.dailyAverage)}/day avg")
        }
        HeadChartType.MERCHANTS -> {
            val d = data as MerchantChartData
            val top = d.topMerchant
            if (top == null) ChartHeadline("—", "No merchant spend yet")
            else ChartHeadline(rupees(top.value), "Top merchant · ${top.label}")
        }
        HeadChartType.CALENDAR -> {
            val d = data as CalendarChartData
            val busiest = d.busiest
            if (busiest == null) ChartHeadline("—", "No spend days in this period")
            else ChartHeadline(rupees(busiest.value), "Busiest day · ${busiest.label}")
        }
        HeadChartType.SPREAD -> {
            val d = data as SpreadChartData
            if (d.entryCount == 0) ChartHeadline("—", "No spend entries in this period")
            else ChartHeadline(
                rupees(d.median),
                "Median entry · ${rupees(d.average)} avg across ${d.entryCount}"
            )
        }
        HeadChartType.BUDGET -> {
            val d = data as BudgetChartData
            val caption = if (d.overBudget) {
                "${chartMoney(d.over)} over ${chartMoney(d.budget)}"
            } else {
                "${(d.fraction * 100).roundToInt()}% of ${chartMoney(d.budget)}"
            }
            ChartHeadline(chartMoney(d.spent), caption, alert = d.overBudget)
        }
    }
}

private fun chartDetail(
    type: HeadChartType,
    data: HeadChartData?,
    selected: Int?,
    budgetOpen: Boolean
): String {
    if (data == null) return "This chart needs a set amount on the head. Add one, or remove the chart."
    if (data is BudgetChartData) {
        if (!budgetOpen) return chartHint(type)
        val left = data.budget - data.spent
        return if (data.overBudget) {
            "Spent ${chartMoney(data.spent)} of ${chartMoney(data.budget)} · ${chartMoney(data.over)} over"
        } else {
            "Spent ${chartMoney(data.spent)} of ${chartMoney(data.budget)} · ${chartMoney(left)} left"
        }
    }
    val idx = selected ?: return chartHint(type)
    return when (data) {
        is ColumnChartData -> data.points.getOrNull(idx)?.let { p ->
            "${longDayLabel(p)} · ${chartMoney(p.value)} · ${p.count} ${entryWord(p.count)}"
        }
        is PaceChartData -> data.points.getOrNull(idx)?.let { p ->
            "${longDayLabel(p)} · ${chartMoney(p.secondary)} in bucket · ${chartMoney(p.value)} total"
        }
        is MerchantChartData -> data.points.getOrNull(idx)?.let { p ->
            "${p.label} · ${rupees(p.value)} · ${p.count} ${entryWord(p.count)}"
        }
        is CalendarChartData -> data.days.getOrNull(idx)?.let { p ->
            if (p.count == 0) "${longDayLabel(p)} · no entries"
            else "${longDayLabel(p)} · ${chartMoney(p.value)} · ${p.count} ${entryWord(p.count)}"
        }
        is SpreadChartData -> data.bands.getOrNull(idx)?.let { p ->
            if (p.count == 0) "${p.label} · no entries"
            else "${p.label} · ${p.count} ${entryWord(p.count)} · ${rupees(p.secondary)}"
        }
        is BudgetChartData -> chartHint(type)
    } ?: chartHint(type)
}

private fun longDayLabel(p: ChartPoint): String =
    p.date?.let { CHART_LONG_DAY_LABEL.format(it) } ?: p.label

private fun spreadAxisLabel(label: String): String = when (label) {
    "Under 100" -> "<100"
    else -> label
}

// ---------- Canvas bodies ----------

@Composable
private fun ChartBody(
    data: HeadChartData?,
    compact: Boolean = false,
    selected: Int? = null,
    onSelectIndex: ((Int) -> Unit)? = null,
    onTapBudget: (() -> Unit)? = null
) {
    if (data == null) {
        Text(
            "Add a set amount to this head to use this chart.",
            color = L.muted, fontSize = 12.sp
        )
        return
    }
    val accent = L.accent
    val red = L.red
    val border = L.border
    val muted = L.muted
    val text = L.text
    val bg = L.bg
    val warn = L.warn
    val track = border.copy(alpha = 0.5f)
    val pickIndex = onSelectIndex

    when (data) {
        is ColumnChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(200))
            }
            val n = data.points.size
            Box(Modifier.fillMaxWidth()) {
                Canvas(
                    Modifier.fillMaxWidth().height(CHART_CANVAS_HEIGHT)
                        .then(
                            if (pickIndex != null && n > 0) Modifier.pointerInput(data, n) {
                                detectTapGestures { off ->
                                    val fx = if (size.width > 0) off.x / size.width else 0f
                                    pickIndex((fx * n).toInt().coerceIn(0, n - 1))
                                }
                            } else Modifier
                        )
                ) {
                    val w = size.width
                    val h = size.height
                    val span = (data.maxValue - data.minValue).takeIf { it > 0.004 } ?: 1.0
                    fun yOf(v: Double): Float =
                        ((data.maxValue - v) / span * h).toFloat().coerceIn(0f, h)
                    val zeroY = yOf(0.0)
                    val slot = w / n.coerceAtLeast(1)
                    val barW = (slot * 0.62f).coerceAtLeast(1f)
                    val radius = CornerRadius(minOf(barW / 2f, 3.dp.toPx()), minOf(barW / 2f, 3.dp.toPx()))
                    if (selected != null && selected in 0 until n) {
                        drawRoundRect(
                            accent.copy(alpha = 0.09f),
                            Offset(selected * slot, 0f), Size(slot, h),
                            CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                    val anim = progress.value
                    data.points.forEachIndexed { i, p ->
                        val v = p.value * anim
                        val top = minOf(zeroY, yOf(v))
                        val bottom = maxOf(zeroY, yOf(v))
                        val height = bottom - top
                        if (height > 0.5f) {
                            val positive = p.value >= 0.0
                            val color = when {
                                selected == i && positive -> accent
                                positive -> accent.copy(alpha = 0.72f)
                                selected == i -> red
                                else -> red.copy(alpha = 0.72f)
                            }
                            drawRoundRect(
                                color,
                                Offset(i * slot + (slot - barW) / 2f, top),
                                Size(barW, height),
                                radius
                            )
                        }
                    }
                    drawLine(border, Offset(0f, zeroY), Offset(w, zeroY), strokeWidth = 1.dp.toPx())
                }
                if (!data.hasData) EmptyChartLabel()
            }
            TimeAxis(data.points.map { it.label })
        }

        is PaceChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(200))
            }
            val n = data.points.size
            Box(Modifier.fillMaxWidth()) {
                Canvas(
                    Modifier.fillMaxWidth().height(CHART_CANVAS_HEIGHT)
                        .then(
                            if (pickIndex != null && n > 0) Modifier.pointerInput(data, n) {
                                detectTapGestures { off ->
                                    val fx = if (size.width > 0) off.x / size.width else 0f
                                    val idx = if (n == 1) 0 else (fx * (n - 1)).roundToInt().coerceIn(0, n - 1)
                                    pickIndex(idx)
                                }
                            } else Modifier
                        )
                ) {
                    val w = size.width
                    val h = size.height
                    val span = (data.maxValue - data.minValue).takeIf { it > 0.004 } ?: 1.0
                    fun yOf(v: Double): Float =
                        ((data.maxValue - v) / span * h).toFloat().coerceIn(0f, h)
                    val zeroY = yOf(0.0)
                    val pad = 3.dp.toPx()
                    val step = if (n > 1) (w - 2 * pad) / (n - 1) else 0f
                    val anim = progress.value
                    val pts = data.points.mapIndexed { i, p ->
                        val x = if (n > 1) pad + i * step else w / 2f
                        val y = zeroY + (yOf(p.value) - zeroY) * anim
                        Offset(x, y)
                    }
                    if (pts.isNotEmpty()) {
                        val area = Path().apply {
                            moveTo(pts.first().x, zeroY)
                            pts.forEach { lineTo(it.x, it.y) }
                            lineTo(pts.last().x, zeroY)
                            close()
                        }
                        drawPath(area, accent.copy(alpha = 0.10f))
                        val line = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                        }
                        drawPath(
                            line, accent,
                            style = Stroke(
                                width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round
                            )
                        )
                    }
                    drawLine(border, Offset(0f, zeroY), Offset(w, zeroY), strokeWidth = 1.dp.toPx())
                    if (selected != null && selected in data.points.indices) {
                        val p = pts.getOrNull(selected)
                        if (p != null) {
                            drawLine(
                                accent.copy(alpha = 0.35f), Offset(p.x, 0f), Offset(p.x, h),
                                strokeWidth = 1.dp.toPx()
                            )
                            drawCircle(accent, 4.5.dp.toPx(), p)
                            drawCircle(bg, 2.dp.toPx(), p)
                        }
                    }
                }
                if (!data.hasData) EmptyChartLabel()
            }
            TimeAxis(data.points.map { it.label })
        }

        is MerchantChartData -> {
            if (data.points.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().height(56.dp),
                    contentAlignment = Alignment.Center
                ) { Text("No merchant spend in this period.", color = muted, fontSize = 12.sp) }
            } else {
                MerchantBars(data, compact, selected, pickIndex)
            }
        }

        is CalendarChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(200))
            }
            val days = data.days
            val leading = data.fromDate.dayOfWeek.value - 1
            val cols = ((leading + days.size + 6) / 7).coerceAtLeast(1)
            Box(Modifier.fillMaxWidth()) {
                Canvas(
                    Modifier.fillMaxWidth().height(CHART_CALENDAR_HEIGHT)
                        .then(
                            if (pickIndex != null && days.isNotEmpty()) Modifier.pointerInput(data, cols) {
                                detectTapGestures { off ->
                                    val fx = if (size.width > 0) off.x / size.width else 0f
                                    val fy = if (size.height > 0) off.y / size.height else 0f
                                    val col = (fx * cols).toInt().coerceIn(0, cols - 1)
                                    val row = (fy * 7).toInt().coerceIn(0, 6)
                                    val idx = col * 7 + row - leading
                                    if (idx in days.indices) pickIndex(idx)
                                }
                            } else Modifier
                        )
                ) {
                    val w = size.width
                    val h = size.height
                    val gap = if (cols > 30) 0.8.dp.toPx() else 2.dp.toPx()
                    val cw = ((w - gap * (cols - 1)) / cols).coerceAtLeast(1f)
                    val ch = ((h - gap * 6) / 7f).coerceAtLeast(1f)
                    val maxV = data.maxValue
                    val negMin = days.minOfOrNull { minOf(0.0, it.value) } ?: 0.0
                    val scale = 0.65f + 0.35f * progress.value
                    days.forEachIndexed { i, p ->
                        val pos = leading + i
                        val col = pos / 7
                        val row = pos % 7
                        val x = col * (cw + gap)
                        val y = row * (ch + gap)
                        val base = when {
                            p.value > 0.004 && maxV > 0.004 ->
                                accent.copy(alpha = (0.24f + 0.76f * (p.value / maxV).toFloat()).coerceIn(0.24f, 1f))
                            p.value < -0.004 && negMin < -0.004 ->
                                red.copy(alpha = (0.30f + 0.70f * (p.value / negMin).toFloat()).coerceIn(0.30f, 1f))
                            p.count > 0 -> muted.copy(alpha = 0.32f)
                            else -> border.copy(alpha = 0.55f)
                        }
                        val rw = cw * scale
                        val rh = ch * scale
                        val radius = CornerRadius(minOf(cw, ch) * 0.22f, minOf(cw, ch) * 0.22f)
                        drawRoundRect(
                            base,
                            Offset(x + (cw - rw) / 2f, y + (ch - rh) / 2f),
                            Size(rw, rh), radius
                        )
                        if (selected == i) {
                            drawRoundRect(
                                text, Offset(x, y), Size(cw, ch), radius,
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    }
                }
                if (!data.hasData) EmptyChartLabel()
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(CHART_DAY_LABEL.format(data.fromDate), color = muted, fontSize = 10.sp)
                Text(
                    CHART_DAY_LABEL.format(data.toDateExclusive.minusDays(1)),
                    color = muted, fontSize = 10.sp
                )
            }
        }

        is SpreadChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(200))
            }
            val n = data.bands.size
            val maxCount = (data.bands.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1).toFloat()
            Box(Modifier.fillMaxWidth()) {
                Canvas(
                    Modifier.fillMaxWidth().height(CHART_SPREAD_HEIGHT)
                        .then(
                            if (pickIndex != null && n > 0) Modifier.pointerInput(data, n) {
                                detectTapGestures { off ->
                                    val fx = if (size.width > 0) off.x / size.width else 0f
                                    pickIndex((fx * n).toInt().coerceIn(0, n - 1))
                                }
                            } else Modifier
                        )
                ) {
                    val w = size.width
                    val h = size.height
                    val slot = w / n.coerceAtLeast(1)
                    val barW = (slot * 0.62f).coerceAtLeast(1f)
                    val baseY = h - 1.dp.toPx()
                    val usable = h - 4.dp.toPx()
                    val anim = progress.value
                    if (selected != null && selected in 0 until n) {
                        drawRoundRect(
                            accent.copy(alpha = 0.09f),
                            Offset(selected * slot, 0f), Size(slot, h),
                            CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                    data.bands.forEachIndexed { i, p ->
                        if (p.count > 0) {
                            val bh = (usable * (p.count.toFloat() / maxCount) * anim)
                                .coerceAtLeast(1.5.dp.toPx())
                            drawRoundRect(
                                if (selected == i) accent else accent.copy(alpha = 0.62f),
                                Offset(i * slot + (slot - barW) / 2f, baseY - bh),
                                Size(barW, bh),
                                CornerRadius(minOf(barW / 2f, 3.dp.toPx()), minOf(barW / 2f, 3.dp.toPx()))
                            )
                        }
                    }
                    drawLine(border, Offset(0f, baseY), Offset(w, baseY), strokeWidth = 1.dp.toPx())
                }
                if (!data.hasData) EmptyChartLabel()
            }
            Row(Modifier.fillMaxWidth()) {
                data.bands.forEachIndexed { i, p ->
                    Text(
                        spreadAxisLabel(p.label), Modifier.weight(1f),
                        color = if (selected == i) text else muted,
                        fontSize = 9.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center
                    )
                }
            }
        }

        is BudgetChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(200))
            }
            val tap = onTapBudget?.let { pick -> Modifier.clickable(role = Role.Button) { pick() } } ?: Modifier
            Box(
                Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp))
                    .then(tap).padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                    val w = size.width
                    val h = size.height
                    val r = h / 2f
                    drawRoundRect(track, Offset.Zero, Size(w, h), CornerRadius(r, r))
                    val frac = data.fraction.coerceIn(0.0, 1.0).toFloat() * progress.value
                    if (frac > 0f) {
                        val fw = (w * frac).coerceAtLeast(if (data.fraction > 0.0) h else 0f).coerceAtMost(w)
                        drawRoundRect(
                            if (data.overBudget) warn else accent,
                            Offset.Zero, Size(fw, h), CornerRadius(r, r)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MerchantBars(
    data: MerchantChartData,
    compact: Boolean,
    selected: Int?,
    onSelect: ((Int) -> Unit)?
) {
    val points = if (compact) data.points.take(3) else data.points
    val maxV = points.maxOfOrNull { it.value }?.takeIf { it > 0.004 } ?: 1.0
    val progress = remember { Animatable(1f) }
    LaunchedEffect(data) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(200))
    }
    val accent = L.accent
    val border = L.border
    val text = L.text
    val muted = L.muted
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        points.forEachIndexed { index, p ->
            val isSelected = selected == index
            val tap = onSelect?.let { pick -> Modifier.clickable { pick(index) } } ?: Modifier
            Row(
                Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) accent.copy(alpha = 0.09f) else Color.Transparent)
                    .then(tap).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    p.label, Modifier.width(88.dp),
                    color = if (isSelected) accent else text, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Canvas(Modifier.weight(1f).height(10.dp)) {
                    val r = size.height / 2f
                    drawRoundRect(border.copy(alpha = 0.5f), Offset.Zero, size, CornerRadius(r, r))
                    val frac = (p.value / maxV).toFloat().coerceIn(0f, 1f) * progress.value
                    if (frac > 0f) {
                        val fw = (size.width * frac).coerceIn(size.height, size.width)
                        drawRoundRect(
                            if (isSelected) accent else accent.copy(alpha = 0.72f),
                            Offset.Zero, Size(fw, size.height), CornerRadius(r, r)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    rupees(p.value), Modifier.width(72.dp),
                    color = if (isSelected) accent else muted, fontSize = 11.sp,
                    maxLines = 1, softWrap = false, textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
private fun BoxScope.EmptyChartLabel() {
    Text(
        "No entries in this period.", Modifier.align(Alignment.Center),
        color = L.muted, fontSize = 11.sp
    )
}

@Composable
private fun TimeAxis(labels: List<String>) {
    if (labels.isEmpty()) return
    val picks = if (labels.size <= 3) labels
    else listOf(labels.first(), labels[labels.size / 2], labels.last())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        picks.forEach {
            Text(it, color = L.muted, fontSize = 10.sp, maxLines = 1, softWrap = false)
        }
    }
}
