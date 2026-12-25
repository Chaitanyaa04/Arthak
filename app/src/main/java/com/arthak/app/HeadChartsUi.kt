package com.arthak.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
private const val CHART_ANIM_MS = 220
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
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                tint = L.muted, modifier = Modifier.size(18.dp)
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
                        ChartCard(
                            chart = chart,
                            data = data,
                            index = index,
                            count = host.charts.size,
                            period = chart.period,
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
                    ChartRemovedBanner(removed.chart.type.title()) {
                        host.prefs.restoreHeadChart(host.head, removed.index, removed.chart)
                        onRemoved(null)
                    }
                }
                ChartAddRow(
                    enabled = host.charts.size < MAX_HEAD_CHARTS,
                    onClick = onAdd
                )
                if (host.charts.size >= MAX_HEAD_CHARTS) {
                    Text(
                        "Up to $MAX_HEAD_CHARTS charts on one head.",
                        color = L.muted, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartCard(
    chart: HeadChart,
    data: HeadChartData?,
    index: Int,
    count: Int,
    period: ChartPeriod? = null,
    onPeriod: ((ChartPeriod) -> Unit)? = null,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit
) {
    var selected by remember(chart.id) { mutableStateOf<Int?>(null) }
    var budgetOpen by remember(chart.id) { mutableStateOf(false) }
    LaunchedEffect(data) {
        selected = null
        budgetOpen = false
    }
    val headline = chartHeadline(chart.type, data)
    val detail = chartDetail(chart.type, data, selected, budgetOpen)
    SheetSection(
        label = chart.type.title(),
        trailing = {
            ChartOverflowMenu(
                type = chart.type, index = index, count = count,
                onMove = onMove, onRemove = onRemove
            )
        }
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Num(
                headline.value, color = if (headline.alert) L.warn else L.text,
                size = 25.sp, weight = FontWeight.Normal
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    headline.caption, Modifier.weight(1f),
                    color = L.muted, fontSize = 12.sp, lineHeight = 16.sp
                )
                if (period != null && onPeriod != null) {
                    ChartPeriodSelector(period, onPeriod)
                }
            }
        }
        ChartPlot {
            ChartBody(
                data = data,
                selected = selected,
                onSelectIndex = { picked -> selected = if (selected == picked) null else picked },
                onTapBudget = { budgetOpen = !budgetOpen }
            )
        }
        AnimatedContent(
            targetState = detail,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
            label = "chart-detail"
        ) { text ->
            Text(
                text, color = if (selected != null || budgetOpen) L.text else L.muted,
                fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp)
            )
        }
    }
}

@Composable
private fun ChartPeriodSelector(period: ChartPeriod, onPeriod: (ChartPeriod) -> Unit) {
    val options = ChartPeriod.entries
    val activeIndex = options.indexOf(period).coerceAtLeast(0)
    val shape = RoundedCornerShape(10.dp)
    val inner = RoundedCornerShape(8.dp)
    val density = LocalDensity.current
    val widths = remember {
        mutableStateListOf<Int>().apply { repeat(options.size) { add(0) } }
    }
    val offsetPx by animateIntAsState(
        widths.take(activeIndex).sum(), tween(CHART_ANIM_MS, easing = FastOutSlowInEasing),
        label = "chartPeriodOffset"
    )
    val widthPx by animateIntAsState(
        widths.getOrNull(activeIndex) ?: 0, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing),
        label = "chartPeriodWidth"
    )
    Box(
        Modifier.clip(shape).height(28.dp).background(L.bg.copy(alpha = 0.60f))
            .border(1.dp, L.border.copy(alpha = 0.65f), shape).padding(2.dp)
    ) {
        Box(Modifier.matchParentSize()) {
            if (widthPx > 0) {
                Box(
                    Modifier.offset(x = with(density) { offsetPx.toDp() })
                        .width(with(density) { widthPx.toDp() })
                        .fillMaxHeight().clip(inner).background(L.accent.copy(alpha = 0.14f))
                )
            }
        }
        Row(Modifier.fillMaxHeight().selectableGroup()) {
            options.forEachIndexed { i, option ->
                val active = i == activeIndex
                val text by animateColorAsState(
                    if (active) L.accent else L.muted, tween(180), label = "chartPeriodText"
                )
                Box(
                    Modifier.fillMaxHeight().clip(inner).onSizeChanged { widths[i] = it.width }
                        .semantics { this.selected = active }
                        .tactile { if (!active) onPeriod(option) }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        option.key, color = text, fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartOverflowMenu(
    type: HeadChartType,
    index: Int,
    count: Int,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(36.dp).clip(CircleShape).tactile { open = true },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.MoreHoriz, contentDescription = "Chart options",
                tint = L.muted, modifier = Modifier.size(20.dp)
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = L.surface,
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 0.dp,
            shadowElevation = 4.dp
        ) {
            ChartMenuItem("How it works", Icons.Outlined.Info, L.text) {
                open = false
                about = true
            }
            if (index > 0) {
                ChartMenuItem("Move up", Icons.Rounded.KeyboardArrowUp, L.text) {
                    open = false
                    onMove(-1)
                }
            }
            if (index < count - 1) {
                ChartMenuItem("Move down", Icons.Rounded.KeyboardArrowDown, L.text) {
                    open = false
                    onMove(1)
                }
            }
            Box(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth()
                    .height(1.dp).background(L.border.copy(alpha = 0.55f))
            )
            ChartMenuItem("Remove chart", Icons.Rounded.Delete, L.red) {
                open = false
                onRemove()
            }
        }
    }
    if (about) AlertDialog(
        onDismissRequest = { about = false },
        containerColor = L.surface,
        shape = RoundedCornerShape(18.dp),
        title = { Cap(type.title(), color = L.text) },
        text = {
            Text(
                "${type.help()} ${chartHint(type)}",
                color = L.muted, fontSize = 13.sp, lineHeight = 19.sp
            )
        },
        confirmButton = {
            TextButton({ about = false }) { Text("Close", color = L.text) }
        }
    )
}

@Composable
private fun ChartMenuItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, color = tint, fontSize = 13.sp) },
        leadingIcon = {
            Icon(
                icon, contentDescription = null, tint = tint.copy(alpha = 0.8f),
                modifier = Modifier.size(17.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun ChartPlot(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val plotBg = lerp(L.raised, L.bg, 0.55f)
    Column(
        modifier.fillMaxWidth().clip(shape).background(plotBg)
            .border(1.dp, L.border.copy(alpha = 0.55f), shape)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

@Composable
private fun ChartRemovedBanner(title: String, onUndo: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(L.raised)
            .border(1.dp, L.border, shape)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("$title removed", Modifier.weight(1f), color = L.text, fontSize = 13.sp)
        Row(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).tactile(onUndo)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Undo", color = L.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ChartAddRow(enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape)
            .background(L.surface.copy(alpha = 0.35f))
            .border(1.dp, L.border.copy(alpha = if (enabled) 0.9f else 0.45f), shape)
            .then(if (enabled) Modifier.tactile(onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.Add, contentDescription = null,
            tint = if (enabled) L.accent else L.muted.copy(alpha = 0.45f),
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            "Add chart",
            color = if (enabled) L.text else L.muted.copy(alpha = 0.5f),
            fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp
        )
    }
}

@Composable
internal fun ChartAddAction(onClick: () -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
            .then(if (enabled) Modifier.tactile(onClick) else Modifier)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.Add, contentDescription = null,
            tint = if (enabled) L.accent else L.muted.copy(alpha = 0.45f),
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "Add", color = if (enabled) L.text else L.muted.copy(alpha = 0.5f),
            fontSize = 12.sp, fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ChartTypeGrid(
    choices: List<HeadChartType>,
    selectedType: HeadChartType,
    onSelect: (HeadChartType) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { type ->
                    ChartTypeTile(
                        title = type.title(),
                        selected = type == selectedType,
                        modifier = Modifier.weight(1f)
                    ) { onSelect(type) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ChartTypeTile(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.heightIn(min = 42.dp).clip(shape)
            .background(if (selected) L.raised else L.surface.copy(alpha = 0.35f))
            .border(
                1.dp,
                if (selected) L.accent.copy(alpha = 0.5f) else L.border.copy(alpha = 0.8f),
                shape
            )
            .semantics { this.selected = selected }
            .tactile(onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title, Modifier.weight(1f),
            color = if (selected) L.text else L.text.copy(alpha = 0.82f),
            fontSize = 12.5.sp, lineHeight = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 2
        )
        if (selected) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Rounded.Check, contentDescription = "Selected",
                tint = L.accent, modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun ChartPreviewPanel(
    title: String,
    help: String,
    data: HeadChartData?,
    period: ChartPeriod? = null,
    onPeriod: ((ChartPeriod) -> Unit)? = null
) {
    SheetSection(
        label = title,
        trailing = {
            if (period != null && onPeriod != null) ChartPeriodSelector(period, onPeriod)
        }
    ) {
        Text(help, color = L.muted, fontSize = 11.5.sp, lineHeight = 16.sp)
        ChartPlot { ChartBody(data = data, compact = true) }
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
    val preview = remember(
        selectedType, period, host.txns, host.head, host.heads,
        host.monthlyCap, host.today, host.zone
    ) {
        buildHeadChart(
            selectedType, period, host.head, host.txns,
            host.today, host.heads, host.monthlyCap, host.zone
        )
    }

    AppSheet(onDismiss = onDismiss, heightFraction = 0.88f) {
        SheetHeader(title = "Add chart", subtitle = host.head, onDismiss = onDismiss)
        Text(
            "Pick a type. The preview uses this head's entries.",
            color = L.muted, fontSize = 12.sp
        )
        Cap("Chart type", color = L.text)
        ChartTypeGrid(
            choices = choices,
            selectedType = selectedType,
            onSelect = { type -> selectedType = type; message = null }
        )
        ChartPreviewPanel(
            title = selectedType.title(),
            help = selectedType.help(),
            data = preview,
            period = period,
            onPeriod = { period = it }
        )
        if (atLimit) {
            Text(
                "Up to $MAX_HEAD_CHARTS charts on one head. Remove one first.",
                color = L.muted, fontSize = 12.sp
            )
        }
        if (message != null) Text(message!!, color = L.red, fontSize = 12.sp)
        MonoButton(
            "Add ${selectedType.title().lowercase()}",
            onClick = {
                if (atLimit) {
                    message = "Up to $MAX_HEAD_CHARTS charts on one head. Remove one first."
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
    HeadChartType.PIE -> "Spending pie"
    HeadChartType.RING -> "Share ring"
    HeadChartType.RADAR -> "Weekday radar"
}

private fun HeadChartType.help(): String = when (this) {
    HeadChartType.COLUMNS -> "Net spend in each day, week or month of the period."
    HeadChartType.PACE -> "How net spend builds up across the period."
    HeadChartType.MERCHANTS -> "Top merchants by net spend, up to six."
    HeadChartType.CALENDAR -> "A heatmap of net spend for every day in the period."
    HeadChartType.SPREAD -> "How often entries land in each amount band."
    HeadChartType.BUDGET -> "Net spend against this head's month amount, scaled to the period."
    HeadChartType.PIE -> "Net-spend shares as a pie: by merchant on a head, by head in Insights."
    HeadChartType.RING -> "Net-spend shares as a ring: by weekday on a head, by merchant in Insights."
    HeadChartType.RADAR -> "Net spend on each weekday across the period."
}

private fun chartHint(type: HeadChartType): String = when (type) {
    HeadChartType.COLUMNS -> "Tap a bar to see its net spend."
    HeadChartType.PACE -> "Tap the line to see its net spend."
    HeadChartType.MERCHANTS -> "Tap a merchant to see its total."
    HeadChartType.CALENDAR -> "Tap a day to see its net spend."
    HeadChartType.SPREAD -> "Tap a band to see its entries."
    HeadChartType.BUDGET -> "Tap the bar to see what is left."
    HeadChartType.PIE -> "Tap a slice to see its share."
    HeadChartType.RING -> "Tap a ring slice to see its share."
    HeadChartType.RADAR -> "Tap a day to see its net spend."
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
        HeadChartType.PIE, HeadChartType.RING -> {
            val d = data as ShareChartData
            val top = d.slices.firstOrNull()
            if (top == null) ChartHeadline("—", "No spending shares in this period")
            else {
                val pct = (top.value / d.total.coerceAtLeast(0.0001) * 100).roundToInt()
                ChartHeadline(rupees(top.value), "Top share · ${top.label} · $pct%")
            }
        }
        HeadChartType.RADAR -> {
            val d = data as RadarChartData
            val top = d.axes.filter { it.value > 0.004 }.maxByOrNull { it.value }
            if (top == null) ChartHeadline("—", "No weekday spend in this period")
            else {
                val pct = (top.value / d.total.coerceAtLeast(0.0001) * 100).roundToInt()
                ChartHeadline(rupees(top.value), "Busiest day · ${top.label} · $pct%")
            }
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
        is ShareChartData -> data.slices.getOrNull(idx)?.let { s ->
            val pct = (s.value / data.total.coerceAtLeast(0.0001) * 100).roundToInt()
            "${s.label} · ${rupees(s.value)} · $pct% · ${s.count} ${entryWord(s.count)}"
        }
        is RadarChartData -> data.axes.getOrNull(idx)?.let { p ->
            if (p.value <= 0.004) "${p.label} · no net spend"
            else "${p.label} · ${rupees(p.value)} · ${p.count} ${entryWord(p.count)}"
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
    val plotBg = lerp(L.raised, L.bg, 0.55f)
    val warn = L.warn
    val track = border.copy(alpha = 0.42f)
    val pickIndex = onSelectIndex

    when (data) {
        is ColumnChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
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
                    val barW = (slot * 0.56f).coerceAtLeast(1.5.dp.toPx()).coerceAtMost(36.dp.toPx())
                    val barR = minOf(barW / 2f, 4.dp.toPx())
                    val radius = CornerRadius(barR, barR)
                    if (selected != null && selected in 0 until n) {
                        drawRoundRect(
                            accent.copy(alpha = 0.07f),
                            Offset(selected * slot, 0f), Size(slot, h),
                            CornerRadius(7.dp.toPx(), 7.dp.toPx())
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
                                positive -> accent.copy(alpha = 0.64f)
                                selected == i -> red
                                else -> red.copy(alpha = 0.64f)
                            }
                            drawRoundRect(
                                color,
                                Offset(i * slot + (slot - barW) / 2f, top),
                                Size(barW, height),
                                radius
                            )
                        }
                    }
                    drawLine(border.copy(alpha = 0.8f), Offset(0f, zeroY), Offset(w, zeroY), strokeWidth = 1.dp.toPx())
                }
                if (!data.hasData) EmptyChartLabel()
            }
            TimeAxis(data.points.map { it.label })
        }

        is PaceChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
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
                        drawPath(
                            path = area,
                            brush = Brush.verticalGradient(
                                listOf(accent.copy(alpha = 0.16f), accent.copy(alpha = 0.0f))
                            )
                        )
                        val line = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                        }
                        drawPath(
                            line, accent,
                            style = Stroke(
                                width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round
                            )
                        )
                    }
                    drawLine(
                        border.copy(alpha = 0.8f), Offset(0f, zeroY), Offset(w, zeroY),
                        strokeWidth = 1.dp.toPx()
                    )
                    if (selected != null && selected in data.points.indices) {
                        val p = pts.getOrNull(selected)
                        if (p != null) {
                            drawLine(
                                accent.copy(alpha = 0.24f), Offset(p.x, 0f), Offset(p.x, h),
                                strokeWidth = 1.dp.toPx()
                            )
                            drawCircle(accent.copy(alpha = 0.16f), 7.dp.toPx(), p)
                            drawCircle(accent, 3.8.dp.toPx(), p)
                            drawCircle(plotBg, 1.6.dp.toPx(), p)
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
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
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
                    val gap = if (cols > 30) 0.8.dp.toPx() else 2.2.dp.toPx()
                    val cw = ((w - gap * (cols - 1)) / cols).coerceAtLeast(1f)
                    val ch = ((h - gap * 6) / 7f).coerceAtLeast(1f)
                    val maxV = data.maxValue
                    val negMin = days.minOfOrNull { minOf(0.0, it.value) } ?: 0.0
                    val scale = 0.68f + 0.32f * progress.value
                    days.forEachIndexed { i, p ->
                        val pos = leading + i
                        val col = pos / 7
                        val row = pos % 7
                        val x = col * (cw + gap)
                        val y = row * (ch + gap)
                        val base = when {
                            p.value > 0.004 && maxV > 0.004 ->
                                accent.copy(alpha = (0.28f + 0.72f * (p.value / maxV).toFloat()).coerceIn(0.28f, 1f))
                            p.value < -0.004 && negMin < -0.004 ->
                                red.copy(alpha = (0.34f + 0.66f * (p.value / negMin).toFloat()).coerceIn(0.34f, 1f))
                            p.count > 0 -> muted.copy(alpha = 0.42f)
                            else -> border.copy(alpha = 0.48f)
                        }
                        val rw = cw * scale
                        val rh = ch * scale
                        val radius = CornerRadius(minOf(cw, ch) * 0.24f, minOf(cw, ch) * 0.24f)
                        drawRoundRect(
                            base,
                            Offset(x + (cw - rw) / 2f, y + (ch - rh) / 2f),
                            Size(rw, rh), radius
                        )
                        if (selected == i) {
                            drawRoundRect(
                                accent, Offset(x, y), Size(cw, ch), radius,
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
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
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
                    val barW = (slot * 0.56f).coerceAtLeast(1.5.dp.toPx()).coerceAtMost(36.dp.toPx())
                    val baseY = h - 1.dp.toPx()
                    val usable = h - 4.dp.toPx()
                    val anim = progress.value
                    if (selected != null && selected in 0 until n) {
                        drawRoundRect(
                            accent.copy(alpha = 0.07f),
                            Offset(selected * slot, 0f), Size(slot, h),
                            CornerRadius(7.dp.toPx(), 7.dp.toPx())
                        )
                    }
                    data.bands.forEachIndexed { i, p ->
                        if (p.count > 0) {
                            val bh = (usable * (p.count.toFloat() / maxCount) * anim)
                                .coerceAtLeast(1.5.dp.toPx())
                            drawRoundRect(
                                if (selected == i) accent else accent.copy(alpha = 0.64f),
                                Offset(i * slot + (slot - barW) / 2f, baseY - bh),
                                Size(barW, bh),
                                CornerRadius(minOf(barW / 2f, 4.dp.toPx()), minOf(barW / 2f, 4.dp.toPx()))
                            )
                        }
                    }
                    drawLine(border.copy(alpha = 0.8f), Offset(0f, baseY), Offset(w, baseY), strokeWidth = 1.dp.toPx())
                }
                if (!data.hasData) EmptyChartLabel()
            }
            Row(Modifier.fillMaxWidth()) {
                data.bands.forEachIndexed { i, p ->
                    Text(
                        spreadAxisLabel(p.label), Modifier.weight(1f),
                        color = if (selected == i) accent else muted,
                        fontSize = 10.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center
                    )
                }
            }
        }

        is BudgetChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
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

        is ShareChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
            }
            val n = data.slices.size
            val palette = sharePalette(L)
            val total = data.total.toFloat().takeIf { it > 0.0001f } ?: 1f
            val chartHeight = if (compact) 114.dp else 150.dp
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth()) {
                    Canvas(
                        Modifier.fillMaxWidth().height(chartHeight)
                            .then(
                                if (pickIndex != null && n > 0 && data.hasData) Modifier.pointerInput(data, n) {
                                    detectTapGestures { off ->
                                        val w = size.width.toFloat()
                                        val h = size.height.toFloat()
                                        val dx = off.x - w / 2f
                                        val dy = off.y - h / 2f
                                        val reach = minOf(w, h) / 2f * 0.86f
                                        val inner = if (data.ring) reach * 0.70f else 0f
                                        val distSq = dx * dx + dy * dy
                                        if (distSq <= reach * reach * 1.12f && distSq >= inner * inner) {
                                            val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                            val angle = ((deg + 90f) % 360f + 360f) % 360f
                                            var acc = 0f
                                            var picked = n - 1
                                            for (i in data.slices.indices) {
                                                val sweep = data.slices[i].value.toFloat() / total * 360f
                                                if (angle >= acc && angle < acc + sweep) {
                                                    picked = i
                                                    break
                                                }
                                                acc += sweep
                                            }
                                            pickIndex(picked)
                                        }
                                    }
                                } else Modifier
                            )
                    ) {
                        val w = size.width
                        val h = size.height
                        val cx = w / 2f
                        val cy = h / 2f
                        val reach = minOf(w, h) / 2f * 0.86f
                        val anim = progress.value
                        val sel = selected?.takeIf { it in 0 until n }
                        val sweeps = FloatArray(n) { i ->
                            (data.slices[i].value.toFloat() / total) * 360f * anim
                        }
                        val starts = FloatArray(n)
                        var cursor = -90f
                        for (i in 0 until n) {
                            starts[i] = cursor
                            cursor += sweeps[i]
                        }
                        val order = if (sel != null) {
                            (0 until n).filter { it != sel } + sel
                        } else {
                            (0 until n).toList()
                        }
                        if (data.ring && n > 0) {
                            val stroke = reach * 0.30f
                            val r = reach - stroke / 2f
                            val topLeft = Offset(cx - r, cy - r)
                            val arcSize = Size(r * 2f, r * 2f)
                            val gap = if (n > 1) 1.5f else 0f
                            order.forEach { i ->
                                val sweep = sweeps[i]
                                val col = palette[i % palette.size]
                                val active = sel == null || sel == i
                                val inset = if (sweep > gap * 2f) gap else 0f
                                if (sweep - inset > 0f) {
                                    drawArc(
                                        color = col.copy(alpha = if (active) 1f else 0.30f),
                                        startAngle = starts[i] + inset / 2f,
                                        sweepAngle = sweep - inset,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(
                                            width = if (sel == i) stroke * 1.14f else stroke,
                                            cap = StrokeCap.Butt
                                        )
                                    )
                                }
                            }
                        } else if (n > 0) {
                            val baseR = reach * 0.94f
                            order.forEach { i ->
                                val sweep = sweeps[i]
                                val isSel = sel == i
                                val active = sel == null || isSel
                                val col = palette[i % palette.size]
                                val r = if (isSel) reach else baseR
                                if (sweep > 0f) {
                                    drawArc(
                                        color = col.copy(alpha = if (active) 1f else 0.34f),
                                        startAngle = starts[i],
                                        sweepAngle = sweep,
                                        useCenter = true,
                                        topLeft = Offset(cx - r, cy - r),
                                        size = Size(r * 2f, r * 2f)
                                    )
                                }
                            }
                            if (n > 1 && anim > 0.08f) {
                                starts.forEach { angle ->
                                    val rad = Math.toRadians(angle.toDouble())
                                    drawLine(
                                        plotBg,
                                        Offset(cx, cy),
                                        Offset(cx + cos(rad).toFloat() * baseR, cy + sin(rad).toFloat() * baseR),
                                        strokeWidth = 1.4.dp.toPx()
                                    )
                                }
                            }
                        }
                    }
                    if (data.ring && data.hasData) {
                        val picked = selected?.let { data.slices.getOrNull(it) }
                        val centerValue = if (picked != null) {
                            "${(picked.value / data.total.coerceAtLeast(0.0001) * 100).roundToInt()}%"
                        } else {
                            rupees(data.total)
                        }
                        Column(
                            Modifier.align(Alignment.Center).width(if (compact) 60.dp else 86.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                centerValue,
                                color = text,
                                fontSize = if (compact) 11.5.sp else 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            Text(
                                picked?.label ?: "Total",
                                color = muted,
                                fontSize = if (compact) 8.5.sp else 9.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    if (!data.hasData) EmptyChartLabel()
                }
                if (!compact && data.slices.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        data.slices.chunked(2).forEachIndexed { rowIdx, row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEachIndexed { colIdx, slice ->
                                    val i = rowIdx * 2 + colIdx
                                    val col = palette[i % palette.size]
                                    val isSel = selected == i
                                    val tap = pickIndex?.let { pick -> Modifier.clickable { pick(i) } } ?: Modifier
                                    Row(
                                        Modifier.weight(1f).heightIn(min = 28.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSel) col.copy(alpha = 0.09f) else Color.Transparent)
                                            .then(tap).padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(col))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            slice.label, Modifier.weight(1f),
                                            color = if (isSel) text else muted, fontSize = 11.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                        val pct = (slice.value / data.total.coerceAtLeast(0.0001) * 100).roundToInt()
                                        Text(
                                            "$pct%", color = if (isSel) text else muted,
                                            style = TextStyle(fontSize = 10.sp, fontFeatureSettings = "tnum")
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        is RadarChartData -> {
            val progress = remember { Animatable(1f) }
            LaunchedEffect(data) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
            }
            val n = data.axes.size
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth()) {
                    Canvas(
                        Modifier.fillMaxWidth().height(if (compact) 112.dp else 148.dp)
                            .then(
                                if (pickIndex != null && n > 0) Modifier.pointerInput(data, n) {
                                    detectTapGestures { off ->
                                        val w = size.width.toFloat()
                                        val h = size.height.toFloat()
                                        val dx = off.x - w / 2f
                                        val dy = off.y - h / 2f
                                        val reach = minOf(w, h) / 2f * 0.84f
                                        if (dx * dx + dy * dy <= reach * reach) {
                                            val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                            val fromTop = ((deg + 90f) % 360f + 360f) % 360f
                                            val step = 360f / n
                                            val idx = ((fromTop / step).roundToInt() % n + n) % n
                                            pickIndex(idx)
                                        }
                                    }
                                } else Modifier
                            )
                    ) {
                        val w = size.width
                        val h = size.height
                        val cx = w / 2f
                        val cy = h / 2f
                        val maxR = minOf(w, h) / 2f * 0.80f
                        if (n > 0) {
                            val step = 360f / n
                            fun axisPoint(i: Int, r: Float): Offset {
                                val a = Math.toRadians(-90.0 + i * step)
                                return Offset(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r)
                            }
                            for (ring in 1..3) {
                                val rr = maxR * ring / 3f
                                val path = Path()
                                for (i in 0 until n) {
                                    val p = axisPoint(i, rr)
                                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                                }
                                path.close()
                                drawPath(
                                    path,
                                    border.copy(alpha = if (ring == 3) 0.58f else 0.30f),
                                    style = Stroke(width = if (ring == 3) 1.1.dp.toPx() else 0.8.dp.toPx())
                                )
                            }
                            for (i in 0 until n) {
                                drawLine(
                                    border.copy(alpha = 0.26f), Offset(cx, cy),
                                    axisPoint(i, maxR), strokeWidth = 0.9.dp.toPx()
                                )
                            }
                            if (data.hasData) {
                                val maxV = data.maxValue.takeIf { it > 0.004 } ?: 1.0
                                val anim = progress.value
                                val pts = data.axes.mapIndexed { i, p ->
                                    val frac = (p.value.coerceAtLeast(0.0) / maxV).toFloat()
                                        .coerceIn(0f, 1f) * anim
                                    axisPoint(i, maxR * frac)
                                }
                                val poly = Path()
                                pts.forEachIndexed { i, p ->
                                    if (i == 0) poly.moveTo(p.x, p.y) else poly.lineTo(p.x, p.y)
                                }
                                poly.close()
                                drawPath(
                                    poly,
                                    Brush.radialGradient(
                                        colors = listOf(
                                            accent.copy(alpha = 0.24f),
                                            accent.copy(alpha = 0.04f)
                                        ),
                                        center = Offset(cx, cy),
                                        radius = maxR
                                    )
                                )
                                drawPath(
                                    poly, accent,
                                    style = Stroke(
                                        width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round
                                    )
                                )
                                val sel = selected?.takeIf { it in pts.indices }
                                if (sel != null) {
                                    drawLine(
                                        accent.copy(alpha = 0.22f), Offset(cx, cy), pts[sel],
                                        strokeWidth = 1.dp.toPx()
                                    )
                                }
                                pts.forEachIndexed { i, p ->
                                    val isSel = sel == i
                                    if (isSel) {
                                        drawCircle(accent.copy(alpha = 0.16f), 7.dp.toPx(), p)
                                        drawCircle(accent, 3.4.dp.toPx(), p)
                                    } else {
                                        drawCircle(
                                            if (sel == null) accent.copy(alpha = 0.72f)
                                            else accent.copy(alpha = 0.30f),
                                            2.2.dp.toPx(), p
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!data.hasData) EmptyChartLabel()
                }
                if (data.axes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        data.axes.forEachIndexed { i, p ->
                            val isSel = selected == i
                            Text(
                                p.label, Modifier.weight(1f),
                                color = if (isSel) text else muted,
                                fontSize = 10.sp,
                                fontWeight = if (isSel) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1, softWrap = false,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Curated share colours derived from the active theme: four accents, then quiet neutrals. */
private fun sharePalette(c: LedgerColors): List<Color> = listOf(
    c.accent,
    c.green,
    c.warn,
    c.red,
    lerp(c.accent, c.muted, 0.62f),
    lerp(c.accent, c.border, 0.62f),
    c.border
)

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
        progress.animateTo(1f, tween(CHART_ANIM_MS, easing = FastOutSlowInEasing))
    }
    val accent = L.accent
    val border = L.border
    val text = L.text
    val muted = L.muted
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        points.forEachIndexed { index, p ->
            val isSelected = selected == index
            val tap = onSelect?.let { pick -> Modifier.clickable { pick(index) } } ?: Modifier
            Row(
                Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(9.dp))
                    .background(if (isSelected) accent.copy(alpha = 0.08f) else Color.Transparent)
                    .then(tap).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    p.label, Modifier.width(86.dp),
                    color = if (isSelected) accent else text, fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Canvas(Modifier.weight(1f).height(9.dp)) {
                    val r = size.height / 2f
                    drawRoundRect(border.copy(alpha = 0.45f), Offset.Zero, size, CornerRadius(r, r))
                    val frac = (p.value / maxV).toFloat().coerceIn(0f, 1f) * progress.value
                    if (frac > 0f) {
                        val fw = (size.width * frac).coerceIn(size.height, size.width)
                        drawRoundRect(
                            if (isSelected) accent else accent.copy(alpha = 0.68f),
                            Offset.Zero, Size(fw, size.height), CornerRadius(r, r)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    rupees(p.value), Modifier.width(74.dp),
                    color = if (isSelected) accent else muted,
                    fontSize = 11.sp, fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1, softWrap = false, textAlign = TextAlign.End,
                    style = TextStyle(fontFeatureSettings = "tnum")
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
    if (labels.size == 1) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text(labels.first(), color = L.muted, fontSize = 10.sp, maxLines = 1, softWrap = false)
        }
        return
    }
    val picks = if (labels.size <= 3) labels
    else listOf(labels.first(), labels[labels.size / 2], labels.last())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        picks.forEach {
            Text(it, color = L.muted, fontSize = 10.sp, maxLines = 1, softWrap = false)
        }
    }
}

// ---------- Insights charts ----------

/**
 * Everything the Insights charts section needs. [txns] is already filtered to entries visible in
 * Insights; [fromMs]/[toMs] are the half-open range chosen by the period chips at the top.
 */
internal data class InsightChartHost(
    val prefs: AppPrefs,
    val charts: List<HeadChart>,
    val txns: List<Txn>,
    val fromMs: Long,
    val toMs: Long,
    val zone: ZoneId
)

internal data class RemovedInsightChart(val index: Int, val chart: HeadChart)

@Composable
internal fun InsightChartsSection(
    host: InsightChartHost,
    removed: RemovedInsightChart?,
    onRemoved: (RemovedInsightChart?) -> Unit,
    modifier: Modifier = Modifier
) {
    val range = remember(host.txns, host.fromMs, host.toMs, host.zone) {
        insightChartRange(host.txns, host.fromMs, host.toMs, host.zone)
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (host.charts.isEmpty()) {
            Text(
                "No charts yet. Add one to chart the entries visible in Insights.",
                color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        host.charts.forEachIndexed { index, chart ->
            key(chart.id) {
                val data = remember(chart.type, host.txns, range.first, range.second, host.zone) {
                    buildInsightChart(chart.type, host.txns, range.first, range.second, host.zone)
                }
                ChartCard(
                    chart = chart,
                    data = data,
                    index = index,
                    count = host.charts.size,
                    onMove = { delta -> host.prefs.moveInsightChart(chart.id, delta) },
                    onRemove = {
                        val at = host.charts.indexOfFirst { it.id == chart.id }.coerceAtLeast(0)
                        val gone = host.prefs.removeInsightChart(chart.id)
                        if (gone != null) onRemoved(RemovedInsightChart(at, gone))
                    }
                )
            }
        }
        if (removed != null) {
            ChartRemovedBanner(removed.chart.type.title()) {
                host.prefs.restoreInsightChart(removed.index, removed.chart)
                onRemoved(null)
            }
        }
        if (host.charts.size >= MAX_HEAD_CHARTS) {
            Text(
                "Up to $MAX_HEAD_CHARTS charts in Insights. Remove one to add another.",
                color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
internal fun AddInsightChartSheet(
    host: InsightChartHost,
    onAdd: (HeadChartType) -> Boolean,
    onDismiss: () -> Unit
) {
    val choices = INSIGHT_CHART_TYPES
    var selectedType by remember { mutableStateOf(choices.first()) }
    var message by remember { mutableStateOf<String?>(null) }
    val atLimit = host.charts.size >= MAX_HEAD_CHARTS
    val range = remember(host.txns, host.fromMs, host.toMs, host.zone) {
        insightChartRange(host.txns, host.fromMs, host.toMs, host.zone)
    }
    val preview = remember(selectedType, host.txns, range.first, range.second, host.zone) {
        buildInsightChart(selectedType, host.txns, range.first, range.second, host.zone)
    }
    AppSheet(onDismiss = onDismiss, heightFraction = 0.88f) {
        SheetHeader(title = "Add chart", subtitle = "Insights", onDismiss = onDismiss)
        Text(
            "Follows the period at the top of Insights. The preview uses entries visible now.",
            color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
        )
        Cap("Chart type", color = L.text)
        ChartTypeGrid(
            choices = choices,
            selectedType = selectedType,
            onSelect = { type -> selectedType = type; message = null }
        )
        ChartPreviewPanel(
            title = selectedType.title(),
            help = selectedType.help(),
            data = preview
        )
        if (atLimit) {
            Text(
                "Up to $MAX_HEAD_CHARTS charts in Insights. Remove one first.",
                color = L.muted, fontSize = 12.sp
            )
        }
        if (message != null) Text(message!!, color = L.red, fontSize = 12.sp)
        MonoButton(
            "Add ${selectedType.title().lowercase()}",
            onClick = {
                if (atLimit) {
                    message = "Up to $MAX_HEAD_CHARTS charts in Insights. Remove one first."
                } else if (!onAdd(selectedType)) {
                    message = "Could not add this chart. Try removing one first."
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !atLimit
        )
    }
}
