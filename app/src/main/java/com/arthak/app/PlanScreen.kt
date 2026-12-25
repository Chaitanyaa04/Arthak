package com.arthak.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * Budgets: a calm Day / Month pair. Month is the default and splits one monthly budget into
 * Bills & dues, Spending caps and Flexible balance; Day shares the Safe today card with Home and
 * lets each spending cap head be turned on or off directly for Safe today.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BudgetsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val view by vm.prefs.budgetView.collectAsState()
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
            UnderlineTabs(
                labels = listOf(BudgetCopy.DAY, BudgetCopy.MONTH),
                selected = if (view == "DAY") 0 else 1,
                onSelect = { vm.prefs.setBudgetView(if (it == 0) "DAY" else "MONTH") }
            )
        }
        if (view == "DAY") DayPlan(vm, Modifier.weight(1f))
        else MonthPlan(vm, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MonthPlan(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val categories by vm.categories.collectAsState()
    val commitments by vm.commitments.collectAsState()
    val reviewed by vm.prefs.budgetReviewed.collectAsState()
    val nudges by vm.prefs.budgetNudges.collectAsState()
    val openWarningMonth by vm.prefs.openWarningMonth.collectAsState()
    val monthlyOnly by vm.prefs.monthlyOnlyHeads.collectAsState()
    val paren by vm.prefs.parenNegatives.collectAsState()
    val accs by vm.accounts.collectAsState()
    val orderedAccs by vm.orderedAccounts.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val trips by vm.trips.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val tripNames = remember(trips) { trips.associate { it.id to it.name } }
    val hiddenInsights by vm.prefs.insightsHidden.collectAsState()
    val savedHeadCharts by vm.prefs.headCharts.collectAsState()
    // Charts follow the Insights visibility rule: "Keep out of Insights" hides entries here too.
    val chartTxns = remember(txns, hiddenInsights) {
        txns.filter { insightHideKey(it) !in hiddenInsights }
    }

    val now = LocalDate.now()
    val month = monthKey(now)
    val budget = budgets.firstOrNull { it.name == OVERALL }?.amount ?: 0.0
    val heads = remember(categories, budgets) { budgetHeads(categories, budgets) }
    val summary = remember(budget, heads, commitments, txns, month, now) {
        budgetSummary(budget, heads, commitments, txns, now)
    }
    val split = remember(summary.budget, summary.committedTotal, summary.plannedTotal) {
        monthSplit(summary.budget, summary.committedTotal, summary.plannedTotal)
    }
    val previous = remember(txns, heads, month) { previousMonthSpendByHead(txns, heads, now) }
    val hasPastMonth = remember(txns, month) { txns.any { it.date < monthStart() } }
    val suggestions = remember(heads, previous) {
        heads.asSequence()
            .filter { it.role == BudgetRole.OPEN && !it.excluded }
            .map { it.name to (previous[it.name] ?: 0.0) }
            .filter { it.second >= 100.0 }
            .sortedByDescending { it.second }
            .take(3).toList()
    }

    LaunchedEffect(month) { vm.ensureMonthlyCommitments() }

    var editingHead by remember { mutableStateOf<HeadEdit?>(null) }
    var pickingHead by remember { mutableStateOf(false) }
    var editingBudget by remember { mutableStateOf(false) }
    var budgetPrefill by remember { mutableStateOf<Double?>(null) }
    var drillHead by remember { mutableStateOf<String?>(null) }
    var settlingBill by remember { mutableStateOf<String?>(null) }

    LazyColumn(modifier.fillMaxSize()) {
        item(key = "hero") {
            BudgetMonthHero(
                summary = summary,
                split = split,
                reviewed = reviewed,
                onEdit = {
                    vm.prefs.markBudgetReviewed()
                    budgetPrefill = null
                    editingBudget = true
                },
                onReview = {
                    vm.prefs.markBudgetReviewed()
                    budgetPrefill = null
                    editingBudget = true
                },
                onRaise = {
                    budgetPrefill = split.raiseToRupees
                    editingBudget = true
                },
                onLowerLimit = { pickingHead = true }
            )
        }

        if (summary.committedRows.isNotEmpty()) {
            item(key = "bills-band") {
                BudgetCard(
                    BudgetCopy.BILLS,
                    "${rupees(summary.committedTotal)} across ${summary.committedRows.size} " +
                        "bill${if (summary.committedRows.size == 1) "" else "s"}"
                ) {
                    summary.committedRows.forEach { row ->
                        CommittedRow(
                            row, now, pad = 16.dp,
                            onSettle = { settlingBill = row.head.name },
                            onReopen = { vm.reopenBill(row.head.name, month) }
                        ) { drillHead = row.head.name }
                    }
                }
            }
        }

        item(key = "limits-band") {
            BudgetCard(
                BudgetCopy.LIMITS,
                if (summary.plannedRows.isEmpty()) BudgetCopy.NO_LIMITS_YET
                else "${rupees(summary.plannedTotal)} across ${summary.plannedRows.size} " +
                    "spending cap${if (summary.plannedRows.size == 1) "" else "s"}"
            ) {
                if (summary.plannedRows.isEmpty()) {
                    Text(
                        BudgetCopy.NO_LIMITS_HELP,
                        color = L.muted, fontSize = 12.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                summary.plannedRows.forEach { row ->
                    PlannedRow(
                        row = row,
                        month = month,
                        nudges = nudges,
                        pad = 16.dp,
                        onSeen = { vm.prefs.markBudgetNudge(it) },
                        onClick = { drillHead = row.head.name }
                    )
                }
            }
        }

        item(key = "everything-else-band") {
            BudgetCard(BudgetCopy.EVERYTHING_ELSE, BudgetCopy.EVERYTHING_ELSE_DETAIL) {
                EverythingElseRow(summary, pad = 16.dp) { drillHead = "" }
            }
        }

        if (summary.hasBudget && summary.openPool > 0.0 &&
            summary.openSpent > summary.openPool * 0.15 && openWarningMonth != month
        ) {
            item(key = "open-warning") {
                EverythingElseWarningCard(onDismiss = { vm.prefs.dismissOpenWarning(month) })
            }
        }

        if (hasPastMonth && summary.hasBudget && suggestions.isNotEmpty()) {
            item(key = "suggested-band") {
                BudgetCard(BudgetCopy.SUGGESTED_LIMITS, BudgetCopy.BASED_ON_LAST_MONTH) {
                    suggestions.forEach { (name, amount) ->
                        SuggestedRow(name, amount, pad = 16.dp) {
                            editingHead = HeadEdit(
                                name = name, role = BudgetRole.PLANNED,
                                amount = roundUpTo100(amount), dueDay = 0, excluded = false
                            )
                        }
                    }
                }
            }
        }

        item(key = "head-picker") {
            Box(Modifier.padding(24.dp)) {
                MonoButton(
                    BudgetCopy.ADD_OR_CHANGE_HEAD, { pickingHead = true },
                    Modifier.heightIn(min = 48.dp), filled = false
                )
            }
        }
        item { Spacer(Modifier.height(110.dp)) }
    }

    editingHead?.let { edit ->
        HeadBudgetSheet(
            vm = vm, edit = edit,
            monthlyOnly = monthlyOnly,
            lastMonth = previous[edit.name] ?: 0.0,
            onDismiss = { editingHead = null }
        )
    }

    if (editingBudget) {
        BudgetAmountSheet(vm, budget, budgetPrefill) { editingBudget = false }
    }

    settlingBill?.let { name ->
        summary.committedRows.firstOrNull { it.head.name == name }?.let { row ->
            BillSettleSheet(vm, row, month, orderedAccs) { settlingBill = null }
        }
    }

    if (pickingHead) HeadPickerSheet(
        heads = heads,
        onPick = { h ->
            pickingHead = false
            editingHead = HeadEdit(h.name, h.role, h.amount, h.dueDay, h.excluded)
        },
        onDismiss = { pickingHead = false }
    )

    drillHead?.let { head ->
        val isEverythingElse = head.isEmpty()
        val title = if (isEverythingElse) BudgetCopy.EVERYTHING_ELSE else head
        val zone = java.time.ZoneId.systemDefault()
        val from = remember(now) {
            now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val to = remember(now) {
            now.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        // Spent, the entry count and the listed rows all come from this one list.
        val monthTxns = remember(txns, head, from, to, heads) {
            budgetHeadEntries(txns, if (isEverythingElse) null else head, from, to, heads)
        }
        val committedRow = summary.committedRows.firstOrNull { it.head.name == head }
        val billActionLabel = when {
            committedRow == null -> null
            committedRow.canReopen -> BudgetCopy.BILL_REOPEN
            committedRow.status != CommitmentStatus.SETTLED -> BudgetCopy.BILL_SETTLE_ACTION
            else -> null
        }
        val billActionHelp = when {
            committedRow == null || billActionLabel == null -> null
            committedRow.canReopen -> BudgetCopy.BILL_CAN_REOPEN_HELP
            else -> BudgetCopy.BILL_SETTLE_HINT
        }
        // Charts exist for real expense heads only, never for "Everything else".
        val headCharts = if (isEverythingElse) null else {
            val row = heads.firstOrNull { it.name == head }
            val cap = row?.takeIf {
                !it.excluded && (it.role == BudgetRole.PLANNED || it.role == BudgetRole.COMMITTED)
            }?.amount ?: 0.0
            HeadChartHost(
                prefs = vm.prefs, head = head,
                charts = savedHeadCharts[head].orEmpty(),
                txns = chartTxns, heads = heads, monthlyCap = cap,
                today = now, zone = zone
            )
        }
        HeadTransactionsSheet(
            head = title,
            periodLabel = BudgetCopy.THIS_MONTH,
            txns = monthTxns,
            names = names, people = peopleNames,
            tripNames = tripNames,
            paren = paren,
            note = when {
                isEverythingElse -> BudgetCopy.EVERYTHING_ELSE_THIS_MONTH
                else -> committedRow?.let { row ->
                    if (row.status == CommitmentStatus.SETTLED) billStatusLine(row)
                    else "${statusLabel(row.status)} · ${spentOfTotal(row.paid, row.head.amount)} ${BudgetCopy.PAID}"
                } ?: summary.plannedRows.firstOrNull { it.head.name == head }?.let { row ->
                    val rawLeft = row.head.amount - row.spent
                    val days = summary.daysLeft.coerceAtLeast(1)
                    "${leftTodayText(toPaise(rawLeft))} · " +
                        "${rupees(max(0.0, rawLeft) / days)}/day"
                }
            },
            onOpen = { drillHead = null; vm.edit(it) },
            onEditCap = {
                drillHead = null
                val row = committedRow
                    ?: summary.plannedRows.firstOrNull { it.head.name == head }
                if (row != null) editingHead = HeadEdit(
                    row.head.name, row.head.role,
                    if (row.head.role == BudgetRole.COMMITTED) {
                        row.ceiling.takeIf { it > 0.0 } ?: row.head.amount
                    } else row.head.amount,
                    row.head.dueDay, row.head.excluded
                )
            },
            onDismiss = { drillHead = null },
            billActionLabel = billActionLabel,
            billActionHelp = billActionHelp,
            onBillAction = when {
                committedRow == null || billActionLabel == null -> null
                committedRow.canReopen -> ({ vm.reopenBill(committedRow.head.name, month) })
                else -> ({
                    drillHead = null
                    settlingBill = committedRow.head.name
                })
            },
            charts = headCharts
        )
    }
}

/**
 * The Month tab's head editor: a bill is an exact payment or a ceiling, a spending cap is a
 * monthly ceiling, and Flexible balance stays unplanned. Over-budget never blocks saving; see
 * the hero card.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayPlan(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val categories by vm.categories.collectAsState()
    val dailyLimits by vm.dailyLimits.collectAsState()
    val adjusted by vm.prefs.adjustedDaily.collectAsState()
    val monthlyOnly by vm.prefs.monthlyOnlyHeads.collectAsState()

    val now = LocalDate.now()
    val month = monthKey(now)
    val budget = budgets.firstOrNull { it.name == OVERALL }?.amount ?: 0.0
    val heads = remember(categories, budgets) { budgetHeads(categories, budgets) }
    val targetByHead = remember(dailyLimits, month) { dailyLimitsForMonth(dailyLimits, month) }
    val safe = remember(budget, heads, monthlyOnly, txns, now, dailyLimits) {
        safeTodaySummary(budget, heads, monthlyOnly, txns, now, dailyLimits = dailyLimits)
    }
    val zone = java.time.ZoneId.systemDefault()
    val monthStart = remember(now) { now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val todayStart = remember(now) { now.atStartOfDay(zone).toInstant().toEpochMilli() }
    val tomorrowStart = remember(now) {
        now.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
    val beforeByHead = remember(txns, heads, monthStart, todayStart) {
        safeTodaySpendByHead(txns, monthStart, todayStart, heads, emptySet())
    }
    val todayByHead = remember(txns, heads, todayStart, tomorrowStart) {
        safeTodaySpendByHead(txns, todayStart, tomorrowStart, heads, emptySet())
    }
    val rows = remember(heads, monthlyOnly, beforeByHead, todayByHead, targetByHead) {
        daySafeHeadRows(heads, monthlyOnly, beforeByHead, todayByHead, targetByHead)
    }
    val includedRows = remember(rows) { rows.filter { it.counted } }
    val offRows = remember(rows) { rows.filterNot { it.counted } }
    val daysInMonth = now.lengthOfMonth()
    val daysLeft = (daysInMonth - now.dayOfMonth + 1).coerceAtLeast(1)

    var editingBudget by remember { mutableStateOf(false) }
    var targetingRow by remember { mutableStateOf<DayHeadRow?>(null) }

    LazyColumn(modifier.fillMaxSize()) {
        item(key = "safe-today") {
            SafeTodayCard(
                safe = safe,
                adjusted = adjusted,
                onModeChange = { vm.prefs.setAdjustedDaily(it) },
                onSetBudget = { editingBudget = true },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }
        item(key = "day-heading") {
            Column(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 4.dp)
            ) {
                Cap(BudgetCopy.TODAY_COUNTED_HEADS, color = L.muted)
                Spacer(Modifier.height(2.dp))
                Text(BudgetCopy.DAY_HEADS_HELP, color = L.muted, fontSize = 11.sp)
            }
        }
        if (rows.isEmpty()) {
            item(key = "day-empty") {
                Text(
                    BudgetCopy.NO_COUNTED_HEADS, color = L.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
            }
        } else {
            if (includedRows.isNotEmpty()) {
                item(key = "day-included-heading") {
                    DayGroupHeading(BudgetCopy.INCLUDED, includedRows.size)
                }
                items(includedRows, key = { "di-${it.name}" }) { row ->
                    SafeHeadChoiceRow(
                        row = row,
                        adjusted = adjusted,
                        daysInMonth = daysInMonth,
                        daysLeft = daysLeft,
                        onToggle = { vm.prefs.setMonthlyOnlyHead(row.name, monthlyOnlyValueFor(!row.counted)) },
                        onLongPress = { targetingRow = row }
                    )
                }
            }
            if (offRows.isNotEmpty()) {
                item(key = "day-off-heading") {
                    DayGroupHeading(BudgetCopy.OFF, offRows.size)
                }
                items(offRows, key = { "do-${it.name}" }) { row ->
                    SafeHeadChoiceRow(
                        row = row,
                        adjusted = adjusted,
                        daysInMonth = daysInMonth,
                        daysLeft = daysLeft,
                        onToggle = { vm.prefs.setMonthlyOnlyHead(row.name, monthlyOnlyValueFor(!row.counted)) },
                        onLongPress = { targetingRow = row }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(110.dp)) }
    }

    if (editingBudget) BudgetAmountSheet(vm, budget, null) { editingBudget = false }

    targetingRow?.let { row ->
        DailyTargetSheet(
            vm = vm,
            row = row,
            adjusted = adjusted,
            daysInMonth = daysInMonth,
            daysLeft = daysLeft,
            onDismiss = { targetingRow = null }
        )
    }
}

@Composable
private fun DayGroupHeading(label: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cap(label, color = L.muted)
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(), color = L.muted, fontSize = 11.sp,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

private data class HeadEdit(
    val name: String, val role: String, val amount: Double, val dueDay: Int, val excluded: Boolean
)

/** One of the three calm cards: a small muted caps header, then its rows. */
@Composable
private fun BudgetCard(
    title: String, detail: String, content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(shape).background(L.surface)
            .border(1.dp, L.border.copy(alpha = 0.8f), shape)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Cap(title, color = L.muted)
            Spacer(Modifier.width(10.dp))
            Text(
                detail, color = L.muted, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        Hairline(Modifier.padding(horizontal = 16.dp))
        content()
    }
}

@Composable
private fun BudgetMonthHero(
    summary: MonthlyBudget,
    split: MonthSplit,
    reviewed: Boolean,
    onEdit: () -> Unit,
    onReview: () -> Unit,
    onRaise: () -> Unit,
    onLowerLimit: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Cap(BudgetCopy.MONTHLY_BUDGET, color = L.muted)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onEdit),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(L.surface)
                        .border(1.dp, L.border, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Edit, "Edit monthly budget", tint = L.text, modifier = Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (!summary.hasBudget) {
            Text(BudgetCopy.NOT_SET_YET, color = L.text, fontSize = 26.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(4.dp))
            Text(BudgetCopy.NO_BUDGET_HELP, color = L.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            MonoButton(
                BudgetCopy.SET_MONTHLY_BUDGET, onEdit,
                Modifier.heightIn(min = 48.dp)
            )
        } else {
            val left = leftOfTotalPaise(toPaise(summary.remaining), toPaise(summary.budget))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    left.leftText,
                    color = if (summary.remaining < -0.004) L.warn else L.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Light,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    left.totalText,
                    color = L.muted,
                    fontSize = 14.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            MonthSplitBar(split)
            Spacer(Modifier.height(8.dp))
            split.lines.forEach { line ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape).background(splitPartColor(split, line.part))
                    )
                    Spacer(Modifier.width(8.dp))
                    Cap(line.label, color = L.muted)
                    Spacer(Modifier.weight(1f))
                    Num(line.amountText, size = 12.sp, color = L.text)
                }
            }
            if (split.over) {
                Spacer(Modifier.height(10.dp))
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier.fillMaxWidth().clip(shape)
                        .background(L.warn.copy(alpha = 0.10f))
                        .border(1.dp, L.warn.copy(alpha = 0.35f), shape)
                        .padding(12.dp)
                ) {
                    Text(
                        split.warningText ?: "",
                        color = L.warn, fontSize = 13.sp, fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MonoButton(
                            split.raiseLabel ?: "", onRaise,
                            Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        MonoButton(
                            BudgetCopy.LOWER_A_LIMIT, onLowerLimit,
                            Modifier.weight(1f).heightIn(min = 48.dp), filled = false
                        )
                    }
                }
            }
            if (!reviewed) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.heightIn(min = 48.dp).clickable(onClick = onReview),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(BudgetCopy.REVIEW_MONTHLY_BUDGET, color = L.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun splitPartColor(split: MonthSplit, part: SplitPart): Color = when {
    split.over -> L.warn
    part == SplitPart.BILLS -> L.accent
    part == SplitPart.LIMITS -> L.accent.copy(alpha = 0.55f)
    else -> L.muted.copy(alpha = 0.45f)
}

@Composable
private fun MonthSplitBar(split: MonthSplit) {
    val shape = RoundedCornerShape(3.dp)
    Row(
        Modifier.fillMaxWidth().height(6.dp).clip(shape)
            .background(L.border.copy(alpha = 0.45f))
    ) {
        split.lines.forEach { line ->
            if (line.fraction > 0f) {
                Box(
                    Modifier.weight(line.fraction).fillMaxHeight()
                        .background(splitPartColor(split, line.part))
                )
            }
        }
    }
}

@Composable
private fun CommittedRow(
    row: HeadMonth, now: LocalDate, pad: Dp = 24.dp,
    onSettle: (() -> Unit)? = null, onReopen: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val due = dueLabel(row.head.dueDay, now)
    val status = statusLabel(row.status)
    val settled = row.status == CommitmentStatus.SETTLED
    val line = if (settled) {
        billStatusLine(row)
    } else {
        listOfNotNull(
            status, due,
            "${rupees(row.paid)} ${BudgetCopy.PAID} · ${rupees(row.unpaid)} ${BudgetCopy.TO_GO}"
        ).joinToString(" · ")
    }
    val lineColor = when {
        settled && row.overage > 0.004 -> L.warn
        !settled && due == "Overdue" -> L.warn
        else -> L.muted
    }
    val action: (@Composable () -> Unit)? = when {
        row.canReopen && onReopen != null -> {
            { RowAction(BudgetCopy.BILL_REOPEN, onReopen) }
        }
        !settled && onSettle != null -> {
            { RowAction(BudgetCopy.BILL_SETTLE_ACTION, onSettle) }
        }
        else -> null
    }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = pad, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeadTile(
                row.head.name, 34.dp,
                stored = row.head.icon.takeIf { it.isNotBlank() }, kind = "EXPENSE"
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.head.name, color = L.text, fontSize = 15.sp, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    line, color = lineColor,
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (action != null) {
                Spacer(Modifier.width(8.dp))
                action()
            }
            Spacer(Modifier.width(8.dp))
            Num(rupees(row.head.amount), size = 14.sp)
        }
        Hairline()
    }
}

@Composable
private fun RowAction(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.heightIn(min = 40.dp).clip(shape)
            .background(L.accent.copy(alpha = 0.10f))
            .border(1.dp, L.accent.copy(alpha = 0.35f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = L.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlannedRow(
    row: HeadMonth, month: String, nudges: Set<String>,
    pad: Dp = 24.dp,
    onSeen: (String) -> Unit, onClick: () -> Unit
) {
    val threshold = nudgeThreshold(row.spent, row.head.amount)
    val tone = when {
        row.spent > row.head.amount + 0.004 -> L.red
        row.spent >= row.head.amount * 0.8 -> L.warn
        else -> L.accent
    }
    val nudgeKey = threshold?.let { "$month|${row.head.name}|$it" }
    val nudge by remember(month, row.head.name, threshold) {
        mutableStateOf(threshold?.takeIf { nudgeKey != null && nudgeKey !in nudges })
    }
    LaunchedEffect(nudgeKey) { nudgeKey?.let(onSeen) }

    Column {
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(horizontal = pad, vertical = 12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HeadTile(
                    row.head.name, 34.dp,
                    stored = row.head.icon.takeIf { it.isNotBlank() }, kind = "EXPENSE"
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.head.name, color = L.text, fontSize = 15.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        spentOfTotal(row.spent, row.head.amount),
                        color = L.muted, fontSize = 11.sp, maxLines = 1
                    )
                }
                Spacer(Modifier.width(8.dp))
                Num(
                    if (row.head.excluded) BudgetCopy.EXCLUDED
                    else leftTodayText(toPaise(row.head.amount - row.spent)),
                    size = 12.sp, color = if (row.over) L.red else L.muted
                )
            }
            Spacer(Modifier.height(8.dp))
            ThinProgress(
                row.spent, row.head.amount.coerceAtLeast(0.0001), height = 4.dp,
                fill = tone, track = L.border.copy(alpha = 0.45f)
            )
            if (nudge != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (nudge == 100) BudgetCopy.LIMIT_USED else BudgetCopy.MOST_LIMIT_USED,
                    color = if (nudge == 100) L.warn else L.muted, fontSize = 11.sp
                )
            }
        }
        Hairline()
    }
}

@Composable
private fun EverythingElseRow(summary: MonthlyBudget, pad: Dp = 24.dp, onClick: () -> Unit) {
    val shownPool = if (summary.hasBudget) max(0.0, summary.openPool) else 0.0
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = pad, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(L.surface)
                    .border(1.dp, L.border, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("E", color = L.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(BudgetCopy.EVERYTHING_ELSE, color = L.text, fontSize = 15.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (summary.hasBudget) "${spentOfTotal(summary.openSpent, shownPool)} ${BudgetCopy.SPENT}"
                    else BudgetCopy.EVERYTHING_ELSE_NO_BUDGET,
                    color = L.muted, fontSize = 11.sp, maxLines = 2
                )
            }
            Spacer(Modifier.width(8.dp))
            Num(
                if (summary.hasBudget) rupees(shownPool) else "—",
                size = 14.sp, color = if (summary.hasBudget && summary.openPool < 0) L.warn else L.text
            )
        }
        Hairline()
    }
}

@Composable
private fun EverythingElseWarningCard(onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp)).background(L.surface)
            .border(1.dp, L.border, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text(BudgetCopy.EVERYTHING_ELSE_WARNING, color = L.text, fontSize = 13.sp)
        Spacer(Modifier.height(3.dp))
        Text(
            BudgetCopy.EVERYTHING_ELSE_WARNING_HELP,
            color = L.muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.heightIn(min = 48.dp).clickable(onClick = onDismiss),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(BudgetCopy.GOT_IT, color = L.accent, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SuggestedRow(name: String, lastMonth: Double, pad: Dp = 24.dp, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = pad, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeadTile(name, 30.dp, kind = "EXPENSE")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = L.text, fontSize = 14.sp, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    lastMonthHint(toPaise(lastMonth)) ?: "",
                    color = L.muted, fontSize = 11.sp
                )
            }
            Text(
                "${BudgetCopy.USE_PREFIX}${rupees(roundUpTo100(lastMonth))}",
                color = L.accent, fontSize = 12.sp
            )
        }
        Hairline()
    }
}

@Composable
private fun BudgetAmountSheet(
    vm: MainViewModel, current: Double, prefill: Double?, onDismiss: () -> Unit
) {
    val start = prefill ?: current
    var value by remember(current, prefill) { mutableStateOf(if (start > 0) fmtAmt(start) else "") }
    var error by remember { mutableStateOf<String?>(null) }
    AppSheet(onDismiss = onDismiss, heightFraction = 0.52f) {
        SheetHeader(
            BudgetCopy.MONTHLY_BUDGET,
            BudgetCopy.ONE_NUMBER,
            onDismiss
        )
        SheetSection(BudgetCopy.AMOUNT, BudgetCopy.BUDGET_HELP) {
            Field(BudgetCopy.AMOUNT_LABEL, value, { value = cleanAmount(it) }, kb = KeyboardType.Decimal)
        }
        if (error != null) Text(error!!, color = L.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton(BudgetCopy.CLEAR, {
                vm.setOverallBudget(0.0, done = onDismiss, fail = { error = it })
            }, Modifier.weight(1f).heightIn(min = 48.dp), filled = false)
            MonoButton(BudgetCopy.SAVE, {
                val amount = value.toDoubleOrNull() ?: 0.0
                vm.setOverallBudget(amount, done = onDismiss, fail = { error = it })
            }, Modifier.weight(1f).heightIn(min = 48.dp))
        }
    }
}

@Composable
private fun HeadPickerSheet(
    heads: List<MonthHead>, onPick: (MonthHead) -> Unit, onDismiss: () -> Unit
) {
    AppSheet(onDismiss = onDismiss, heightFraction = 0.78f) {
        SheetHeader(BudgetCopy.HEADS, BudgetCopy.HEADS_HELP, onDismiss)
        if (heads.isEmpty()) {
            Text(BudgetCopy.NO_HEADS, color = L.muted, fontSize = 13.sp)
        }
        heads.sortedWith(compareBy<MonthHead> { roleOrder(it.role) }.thenBy { it.name.lowercase() })
            .forEach { h ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(h) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeadTile(
                        h.name, 30.dp,
                        stored = h.icon.takeIf { it.isNotBlank() }, kind = "EXPENSE"
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.name, color = L.text, fontSize = 14.sp, maxLines = 1)
                        Text(roleDisplayName(h.role), color = L.muted, fontSize = 11.sp)
                    }
                    if (h.amount > 0.0) Num(rupees(h.amount), size = 13.sp, color = L.muted)
                    if (h.excluded) {
                        Spacer(Modifier.width(8.dp))
                        Text(BudgetCopy.EXCLUDED, color = L.muted, fontSize = 11.sp)
                    }
                }
                Hairline()
            }
    }
}

private fun roleOrder(role: String): Int = when (role) {
    BudgetRole.COMMITTED -> 0
    BudgetRole.PLANNED -> 1
    else -> 2
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(if (selected) L.accent.copy(alpha = 0.12f) else L.bg)
            .border(1.dp, if (selected) L.accent.copy(alpha = 0.45f) else L.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(18.dp).clip(CircleShape)
                .border(1.5.dp, if (selected) L.accent else L.muted, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Box(Modifier.size(9.dp).clip(CircleShape).background(L.accent))
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = L.text, fontSize = 12.sp, maxLines = 2)
    }
}

@Composable
private fun HeadBudgetSheet(
    vm: MainViewModel, edit: HeadEdit, monthlyOnly: Set<String>,
    lastMonth: Double, onDismiss: () -> Unit
) {
    var role by remember(edit) { mutableStateOf(edit.role) }
    var amount by remember(edit) { mutableStateOf(if (edit.amount > 0) fmtAmt(edit.amount) else "") }
    var dueDay by remember(edit) { mutableStateOf(if (edit.dueDay in 1..31) edit.dueDay.toString() else "") }
    var excluded by remember(edit) { mutableStateOf(edit.excluded) }
    var countInSafe by remember(edit) { mutableStateOf(countsInSafeToday(monthlyOnly, edit.name)) }
    var error by remember { mutableStateOf<String?>(null) }
    val name = edit.name
    val lastMonthPaise = toPaise(lastMonth)
    val lastHint = lastMonthHint(lastMonthPaise)
    val useLabel = useLastMonthLabel(lastMonthPaise)
    val roleChoices = listOf(
        BudgetRole.COMMITTED to BudgetCopy.BILL_CHOICE,
        BudgetRole.PLANNED to BudgetCopy.LIMIT_CHOICE,
        BudgetRole.OPEN to BudgetCopy.EVERYTHING_ELSE_CHOICE
    )

    AppSheet(onDismiss = onDismiss, heightFraction = 0.82f) {
        SheetHeader(name.ifBlank { BudgetCopy.HEAD }, BudgetCopy.ROLE_HELP, onDismiss)
        SheetSection(BudgetCopy.ROLE, BudgetCopy.ROLE_HELP) {
            roleChoices.forEach { (choiceRole, label) ->
                ChoiceRow(label, selected = role == choiceRole) { role = choiceRole }
            }
        }
        if (role != BudgetRole.OPEN) {
            SheetSection(BudgetCopy.AMOUNT, null) {
                Field(
                    if (role == BudgetRole.COMMITTED) BudgetCopy.AMOUNT_LABEL
                    else BudgetCopy.LIMIT_AMOUNT_LABEL,
                    amount, { amount = cleanAmount(it) }, kb = KeyboardType.Decimal
                )
                if (role == BudgetRole.PLANNED && lastHint != null && useLabel != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(lastHint, color = L.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Chip(useLabel, selected = false, tall = true) {
                            amount = fmtAmt(roundUpTo100Paise(lastMonthPaise) / 100.0)
                        }
                    }
                }
                if (role == BudgetRole.COMMITTED) {
                    Field(
                        BudgetCopy.DUE_DAY_LABEL, dueDay,
                        { dueDay = it.filter(Char::isDigit).take(2) }, kb = KeyboardType.Number
                    )
                }
            }
        }
        if (role == BudgetRole.PLANNED) {
            SheetSection(BudgetCopy.SAFE_TODAY, BudgetCopy.COUNT_HELP) {
                SwitchRow(BudgetCopy.COUNT_IN_SAFE_TODAY, countInSafe) { countInSafe = it }
            }
        }
        SheetSection(BudgetCopy.BUDGET, BudgetCopy.BUDGET_EXCLUDED) {
            SwitchRow(BudgetCopy.EXCLUDE_FROM_BUDGET, excluded) { excluded = it }
        }
        if (error != null) Text(error!!, color = L.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton(BudgetCopy.CLEAR, {
                vm.prefs.setMonthlyOnlyHead(name, false)
                vm.setHeadBudget(
                    name, BudgetRole.OPEN, 0.0, 0, excluded,
                    done = onDismiss, fail = { error = it }
                )
            }, Modifier.weight(1f).heightIn(min = 48.dp), filled = false)
            MonoButton(BudgetCopy.SAVE, {
                val parsed = if (role == BudgetRole.OPEN) 0.0 else amount.toDoubleOrNull() ?: 0.0
                if (role == BudgetRole.PLANNED) {
                    vm.prefs.setMonthlyOnlyHead(name, monthlyOnlyValueFor(countInSafe))
                } else {
                    vm.prefs.setMonthlyOnlyHead(name, false)
                }
                vm.setHeadBudget(
                    name, role, parsed,
                    if (role == BudgetRole.COMMITTED) dueDay.toIntOrNull() ?: 0 else 0,
                    excluded,
                    done = onDismiss, fail = { error = it }
                )
            }, Modifier.weight(1f).heightIn(min = 48.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SafeHeadChoiceRow(
    row: DayHeadRow,
    adjusted: Boolean,
    daysInMonth: Int,
    daysLeft: Int,
    onToggle: () -> Unit,
    onLongPress: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val rawShare = safeTodayHeadRawSharePaise(
        row.limitPaise, row.remainingBeforeTodayPaise, adjusted, daysInMonth, daysLeft
    )
    Column {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    onClick = onToggle,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress()
                    }
                )
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeadTile(row.name, 34.dp, kind = "EXPENSE")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    row.name, color = L.text, fontSize = 15.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val balance = if (row.remainingPaise < 0L) {
                    "${rupeesPaise(-row.remainingPaise)} over"
                } else {
                    "${rupeesPaise(row.remainingPaise)} left"
                }
                val today = if (row.todayPaise != 0L) " · ${rupeesPaise(row.todayPaise)} today" else ""
                Text(
                    "$balance of ${rupeesNumberPaise(row.limitPaise)}$today",
                    color = if (row.remainingPaise < 0L) L.warn else L.muted,
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (row.dailyTargetPaise > 0L) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        dailyTargetRowText(row.dailyTargetPaise, rawShare),
                        color = L.muted, fontSize = 11.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            IncludedPill(row.counted)
        }
        Hairline()
    }
}

@Composable
private fun IncludedPill(counted: Boolean) {
    val shape = RoundedCornerShape(50)
    val fill = if (counted) L.accent.copy(alpha = 0.12f) else Color.Transparent
    val line = if (counted) L.accent.copy(alpha = 0.35f) else L.border
    val ink = if (counted) L.accent else L.muted
    Box(
        Modifier.clip(shape).background(fill).border(1.dp, line, shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (counted) BudgetCopy.INCLUDED else BudgetCopy.OFF,
            color = ink, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1
        )
    }
}

@Composable
private fun DailyTargetSheet(
    vm: MainViewModel,
    row: DayHeadRow,
    adjusted: Boolean,
    daysInMonth: Int,
    daysLeft: Int,
    onDismiss: () -> Unit
) {
    var amount by remember(row.name, row.dailyTargetPaise) {
        mutableStateOf(if (row.dailyTargetPaise > 0L) fmtAmt(row.dailyTargetPaise / 100.0) else "")
    }
    var error by remember(row.name) { mutableStateOf<String?>(null) }
    val rawShare = safeTodayHeadRawSharePaise(
        row.limitPaise, row.remainingBeforeTodayPaise, adjusted, daysInMonth, daysLeft
    )
    val parsed = amount.trim().toDoubleOrNull()
    val targetPaise = parsed
        ?.takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
        ?.let { toPaise(it) } ?: 0L
    AppSheet(onDismiss = onDismiss, heightFraction = 0.62f) {
        SheetHeader(row.name, BudgetCopy.DAILY_TARGET_HELP, onDismiss)
        SheetSection(BudgetCopy.DAILY_TARGET, BudgetCopy.DAILY_TARGET_STAYS) {
            Field(
                BudgetCopy.DAILY_TARGET_LABEL, amount,
                { amount = cleanAmount(it); error = null },
                kb = KeyboardType.Decimal
            )
            Text(
                BudgetCopy.DAILY_TARGET_SHARE_PREFIX + rupeesPaise(rawShare) +
                    BudgetCopy.DAILY_TARGET_SHARE_SUFFIX,
                color = L.muted, fontSize = 12.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            if (targetPaise > 0L) {
                Text(
                    dailyTargetEffectText(targetPaise, rawShare),
                    color = if (targetPaise < rawShare) L.text else L.muted,
                    fontSize = 12.sp
                )
            }
        }
        if (error != null) Text(error!!, color = L.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton(BudgetCopy.CLEAR, {
                vm.setDailyLimit(row.name, null, done = onDismiss, fail = { error = it })
            }, Modifier.weight(1f).heightIn(min = 48.dp), filled = false)
            MonoButton(BudgetCopy.SAVE, {
                val value = amount.trim().toDoubleOrNull()
                when {
                    value == null || !value.isFinite() || value <= 0.0 ->
                        error = BudgetCopy.DAILY_TARGET_EMPTY_ERROR
                    value > 1_000_000_000.0 -> error = BudgetCopy.DAILY_TARGET_TOO_LARGE
                    else -> vm.setDailyLimit(row.name, value, done = onDismiss, fail = { error = it })
                }
            }, Modifier.weight(1f).heightIn(min = 48.dp))
        }
    }
}

/**
 * Full & final settlement for one bill month. Expenses already logged in the head count toward
 * the actual paid amount; any difference is added as a linked expense on the chosen account.
 * Paying below the standing ceiling frees the unused part for this month only.
 */
@Composable
private fun BillSettleSheet(
    vm: MainViewModel,
    row: HeadMonth,
    month: String,
    accounts: List<Account>,
    onDismiss: () -> Unit
) {
    val name = row.head.name
    val ceiling = row.ceiling.takeIf { it > 0.0 } ?: row.head.amount
    val logged = row.paid
    var actual by remember(name, ceiling, logged) {
        mutableStateOf(fmtAmt(if (logged > 0.004) logged else ceiling))
    }
    var accountId by remember(name, accounts) {
        mutableStateOf(accounts.firstOrNull()?.id ?: 0L)
    }
    var pickingAccount by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val typed = actual.trim().toDoubleOrNull()
    val clean = typed?.takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
        ?.let { round2(it) }
    val delta = clean?.let { round2(it - logged) }
    val extra = delta?.takeIf { it > 0.004 } ?: 0.0
    val unused = clean?.let { max(0.0, round2(ceiling - it)) } ?: 0.0
    val over = clean?.let { max(0.0, round2(it - ceiling)) } ?: 0.0
    val chosen = accounts.firstOrNull { it.id == accountId }
    val validation = when {
        actual.isBlank() -> null
        typed == null || !typed.isFinite() || typed <= 0.0 -> BudgetCopy.BILL_SETTLE_ERROR_EMPTY
        typed > 1_000_000_000.0 -> BudgetCopy.BILL_SETTLE_ERROR_TOO_LARGE
        clean != null && clean < logged - 0.004 -> BudgetCopy.BILL_SETTLE_ERROR_LOWER
        extra > 0.0 && (accounts.isEmpty() || accountId == 0L) -> BudgetCopy.BILL_SETTLE_ERROR_ACCOUNT
        else -> null
    }
    val shownError = error ?: validation

    AppSheet(onDismiss = onDismiss, heightFraction = 0.82f) {
        SheetHeader(name, BudgetCopy.BILL_SETTLE_FULL_FINAL, onDismiss)
        SheetSection(BudgetCopy.BILL_SETTLE_FULL_FINAL, BudgetCopy.BILL_SETTLE_HINT) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(BudgetCopy.BILL_SETTLE_CEILING_LABEL, color = L.muted, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Num(rupees(ceiling), size = 13.sp)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(BudgetCopy.BILL_SETTLE_LOGGED_LABEL, color = L.muted, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Num(rupees(logged), size = 13.sp)
            }
            Field(
                BudgetCopy.BILL_SETTLE_ACTUAL_LABEL, actual,
                { actual = cleanAmount(it); error = null },
                kb = KeyboardType.Decimal
            )
            Text(BudgetCopy.BILL_SETTLE_ACTUAL_HELP, color = L.muted, fontSize = 12.sp)
            if (clean != null) {
                if (delta != null && delta > 0.004) {
                    Text(
                        BudgetCopy.BILL_SETTLE_EXTRA_PREFIX + rupees(delta) +
                            BudgetCopy.BILL_SETTLE_EXTRA_SUFFIX,
                        color = L.text, fontSize = 12.sp
                    )
                } else if (delta != null && delta >= -0.004) {
                    Text(BudgetCopy.BILL_SETTLE_MATCHES, color = L.muted, fontSize = 12.sp)
                }
                if (unused > 0.004) {
                    Text(
                        BudgetCopy.BILL_TERM_UNUSED_PREFIX + rupees(unused) +
                            BudgetCopy.BILL_TERM_UNUSED_SUFFIX,
                        color = L.accent, fontSize = 12.sp
                    )
                }
                if (over > 0.004) {
                    Text(
                        BudgetCopy.BILL_TERM_OVER_PREFIX + rupees(over) +
                            BudgetCopy.BILL_TERM_OVER_SUFFIX,
                        color = L.warn, fontSize = 12.sp
                    )
                }
            }
            Text(BudgetCopy.BILL_SETTLE_KEEPS_CEILING, color = L.muted, fontSize = 11.sp)
        }
        if (extra > 0.0) {
            SheetSection(BudgetCopy.BILL_SETTLE_PAY_FROM, BudgetCopy.BILL_SETTLE_PAY_FROM_HELP) {
                when {
                    accounts.isEmpty() -> Text(
                        BudgetCopy.BILL_SETTLE_NO_ACCOUNTS, color = L.muted, fontSize = 12.sp
                    )
                    chosen == null -> MonoButton(
                        BudgetCopy.BILL_SETTLE_CHOOSE_ACCOUNT, { pickingAccount = true },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp), filled = false
                    )
                    else -> Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp)).clickable { pickingAccount = true }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeadTile(chosen.name, 30.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Cap(BudgetCopy.BILL_SETTLE_ACCOUNT, color = L.muted)
                            Text(chosen.name, color = L.text, fontSize = 14.sp, maxLines = 1)
                        }
                        Text(BudgetCopy.BILL_SETTLE_CHANGE, color = L.accent, fontSize = 12.sp)
                    }
                }
            }
        }
        if (shownError != null) Text(shownError, color = L.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton(
                BudgetCopy.BILL_SETTLE_CANCEL, onDismiss,
                Modifier.weight(1f).heightIn(min = 48.dp), filled = false
            )
            MonoButton(BudgetCopy.BILL_SETTLE_SAVE, {
                when {
                    typed == null || !typed.isFinite() || typed <= 0.0 ->
                        error = BudgetCopy.BILL_SETTLE_ERROR_EMPTY
                    typed > 1_000_000_000.0 -> error = BudgetCopy.BILL_SETTLE_ERROR_TOO_LARGE
                    clean != null && clean < logged - 0.004 ->
                        error = BudgetCopy.BILL_SETTLE_ERROR_LOWER
                    extra > 0.0 && (accounts.isEmpty() || accountId == 0L) ->
                        error = BudgetCopy.BILL_SETTLE_ERROR_ACCOUNT
                    else -> {
                        error = null
                        vm.settleBill(
                            name, typed, accountId, month,
                            done = onDismiss, fail = { error = it }
                        )
                    }
                }
            }, Modifier.weight(1f).heightIn(min = 48.dp))
        }
    }
    if (pickingAccount) AccountPickerSheet(
        title = BudgetCopy.BILL_SETTLE_ACCOUNT_PICKER_TITLE,
        accounts = accounts,
        selectedId = accountId,
        onPick = {
            accountId = it
            pickingAccount = false
            error = null
        },
        onDismiss = { pickingAccount = false }
    )
}

/**
 * One head for one month: the entries, what they add up to, and a pencil for the role and ceiling.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadTransactionsSheet(
    head: String, periodLabel: String, txns: List<Txn>,
    names: Map<Long, String>, people: Map<Long, String>,
    tripNames: Map<Long, String> = emptyMap(),
    note: String?, onOpen: (Txn) -> Unit, onEditCap: () -> Unit, onDismiss: () -> Unit,
    paren: Boolean = false,
    billActionLabel: String? = null, billActionHelp: String? = null,
    onBillAction: (() -> Unit)? = null,
    charts: HeadChartHost? = null
) {
    // The list is already the exact set of rows behind Spent; count and total come from it.
    val net = txns.sumOf { if (it.isRefund) -it.myAmount else it.myAmount }
    val sorted = txns.sortedByDescending { it.date }
    var chartsExpanded by rememberSaveable { mutableStateOf(false) }
    var addChartOpen by remember { mutableStateOf(false) }
    var removedChart by remember { mutableStateOf<RemovedHeadChart?>(null) }
    LaunchedEffect(removedChart) {
        val pending = removedChart
        if (pending != null) {
            delay(6000)
            if (removedChart == pending) removedChart = null
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.bg,
        dragHandle = {
            Box(
                Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 8.dp)
                    .width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(L.border)
            )
        }
    ) {
        LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeadTile(head, 42.dp, kind = "EXPENSE")
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(head, color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "$periodLabel · ${txns.size} ${if (txns.size == 1) "entry" else "entries"}",
                            color = L.muted, fontSize = 12.sp
                        )
                    }
                    Box(
                        Modifier.size(48.dp).clickable(onClick = onEditCap),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(L.surface)
                                .border(1.dp, L.border, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Edit, BudgetCopy.EDIT_HEAD, tint = L.text,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cap(BudgetCopy.SPENT, Modifier.weight(1f), color = L.muted)
                    Num(rupees(net), size = 18.sp, color = L.text)
                }
                if (note != null) {
                    Text(
                        note, color = L.muted, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp)
                    )
                }
                if (billActionLabel != null && onBillAction != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MonoButton(
                            billActionLabel, onBillAction,
                            Modifier.heightIn(min = 44.dp)
                        )
                        if (billActionHelp != null) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                billActionHelp, color = L.muted, fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Hairline()
            }
            if (charts != null) {
                item(key = "head-charts") {
                    HeadChartsSection(
                        host = charts,
                        expanded = chartsExpanded,
                        onToggle = { chartsExpanded = !chartsExpanded },
                        onAdd = { addChartOpen = true },
                        removed = removedChart,
                        onRemoved = { removedChart = it }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (sorted.isEmpty()) {
                item {
                    Text(
                        "${BudgetCopy.NO_ENTRIES_PREFIX}$periodLabel.",
                        color = L.muted, fontSize = 13.sp,
                        modifier = Modifier.padding(24.dp, 16.dp)
                    )
                }
            } else {
                // Same day cards and rounded transaction rows as the Insights drill sheet.
                val days = sorted.groupBy { it.date }.entries.toList()
                days.forEachIndexed { dayIndex, (date, list) ->
                    item(key = "bh-$date") {
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            DayCardHeader(date, dayNet(list), paren)
                        }
                    }
                    itemsIndexed(list, key = { _, t -> "bt-${t.id}" }) { i, t ->
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            TxnCardItem(
                                t, names, people, dayRowSlot(i, list.size), tripNames = tripNames,
                                onClick = { onOpen(t) }
                            )
                        }
                    }
                    if (dayIndex != days.lastIndex) item(key = "bg-$date") { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
        if (addChartOpen && charts != null) {
            AddHeadChartSheet(
                host = charts,
                onDismiss = { addChartOpen = false },
                onAdd = { type, period ->
                    val added = charts.prefs.addHeadChart(charts.head, type, period)
                    if (added) addChartOpen = false
                    added
                }
            )
        }
    }
}
