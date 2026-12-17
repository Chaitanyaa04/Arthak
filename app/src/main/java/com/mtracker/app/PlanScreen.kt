package com.mtracker.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * One monthly budget, split into Committed, Planned and Open. No day/month tabs: the month is
 * the unit, and each head is one calm row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BudgetsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val txns by vm.txns.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val categories by vm.categories.collectAsState()
    val commitments by vm.commitments.collectAsState()
    val reviewed by vm.prefs.budgetReviewed.collectAsState()
    val nudges by vm.prefs.budgetNudges.collectAsState()
    val openWarningMonth by vm.prefs.openWarningMonth.collectAsState()
    val accs by vm.accounts.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val trips by vm.trips.collectAsState()
    val names = remember(accs) { accs.associate { it.id to it.name } }
    val tripNames = remember(trips) { trips.associate { it.id to it.name } }

    val now = LocalDate.now()
    val month = monthKey(now)
    val budget = budgets.firstOrNull { it.name == OVERALL }?.amount ?: 0.0
    val heads = remember(categories, budgets) { budgetHeads(categories, budgets) }
    val summary = remember(budget, heads, commitments, txns, month, now) {
        budgetSummary(budget, heads, commitments, txns, now)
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
    var drillHead by remember { mutableStateOf<String?>(null) }

    LazyColumn(modifier.fillMaxSize()) {
        item(key = "hero") {
            BudgetMonthHero(
                summary = summary,
                reviewed = reviewed,
                onEdit = { vm.prefs.markBudgetReviewed(); editingBudget = true },
                onReview = { vm.prefs.markBudgetReviewed(); editingBudget = true }
            )
        }

        if (summary.committedRows.isNotEmpty()) {
            item(key = "committed-band") {
                BudgetCard(
                    "Committed",
                    "${inr(summary.committedTotal)} for ${summary.committedRows.size} " +
                        "commitment${if (summary.committedRows.size == 1) "" else "s"}"
                ) {
                    summary.committedRows.forEach { row ->
                        CommittedRow(row, now, pad = 16.dp) { drillHead = row.head.name }
                    }
                }
            }
        }

        item(key = "planned-band") {
            BudgetCard(
                "Planned",
                if (summary.plannedRows.isEmpty()) "No planned caps yet"
                else "${inr(summary.plannedTotal)} across ${summary.plannedRows.size} heads"
            ) {
                if (summary.plannedRows.isEmpty()) {
                    Text(
                        "Plan the heads you can predict. The rest stays Open.",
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

        item(key = "open-band") {
            BudgetCard("Open", "What is left after the commitments and caps") {
                OpenRow(summary, pad = 16.dp) { drillHead = "" }
            }
        }

        if (summary.hasBudget && summary.openPool > 0.0 &&
            summary.openSpent > summary.openPool * 0.15 && openWarningMonth != month
        ) {
            item(key = "open-warning") {
                OpenWarningCard(onDismiss = { vm.prefs.dismissOpenWarning(month) })
            }
        }

        if (hasPastMonth && summary.hasBudget && suggestions.isNotEmpty()) {
            item(key = "suggested-band") {
                BudgetCard("Suggested plans", "Based on last month") {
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
                MonoButton("+ Add or change a head", { pickingHead = true }, filled = false)
            }
        }
        item { Spacer(Modifier.height(110.dp)) }
    }

    editingHead?.let { edit ->
        HeadBudgetSheet(
            vm = vm, edit = edit,
            onDismiss = { editingHead = null }
        )
    }

    if (editingBudget) BudgetAmountSheet(vm, budget) { editingBudget = false }

    if (pickingHead) HeadPickerSheet(
        heads = heads,
        onPick = { h ->
            pickingHead = false
            editingHead = HeadEdit(h.name, h.role, h.amount, h.dueDay, h.excluded)
        },
        onDismiss = { pickingHead = false }
    )

    drillHead?.let { head ->
        val isOpenGroup = head.isEmpty()
        val title = if (isOpenGroup) "Open" else head
        val zone = java.time.ZoneId.systemDefault()
        val from = remember(now) {
            now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val to = remember(now) {
            now.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        // Spent, the entry count and the listed rows all come from this one list.
        val monthTxns = remember(txns, head, from, to, heads) {
            budgetHeadEntries(txns, if (isOpenGroup) null else head, from, to, heads)
        }
        HeadTransactionsSheet(
            head = title,
            periodLabel = "This month",
            txns = monthTxns,
            names = names, people = peopleNames, tripNames = tripNames,
            note = when {
                isOpenGroup -> "Everything in the Open pool"
                else -> summary.committedRows.firstOrNull { it.head.name == head }
                    ?.let { "${statusLabel(it.status)} · ${inr(it.paid)} of ${inr(it.head.amount)}" }
                    ?: summary.plannedRows.firstOrNull { it.head.name == head }?.let { row ->
                        val left = max(0.0, row.head.amount - row.spent)
                        "${inr(left)} left · ${inr(left / summary.daysLeft.coerceAtLeast(1))}/day left"
                    }
            },
            onOpen = { drillHead = null; vm.edit(it) },
            onEditCap = {
                drillHead = null
                val row = summary.committedRows.firstOrNull { it.head.name == head }
                    ?: summary.plannedRows.firstOrNull { it.head.name == head }
                if (row != null) editingHead = HeadEdit(
                    row.head.name, row.head.role, row.head.amount, row.head.dueDay, row.head.excluded
                )
            },
            onDismiss = { drillHead = null }
        )
    }
}

private fun roundUpTo100(v: Double): Double = Math.ceil(v / 100.0) * 100.0

private data class HeadEdit(
    val name: String, val role: String, val amount: Double, val dueDay: Int, val excluded: Boolean
)

/** One of the three calm cards: a small header, then its rows. */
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
            Text(title, color = L.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text(detail, color = L.muted, fontSize = 11.sp, maxLines = 1)
        }
        Hairline(Modifier.padding(horizontal = 16.dp))
        content()
    }
}

@Composable
private fun BudgetMonthHero(
    summary: MonthlyBudget, reviewed: Boolean, onEdit: () -> Unit, onReview: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Monthly budget", color = L.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(L.surface)
                    .border(1.dp, L.border, CircleShape).clickable(onClick = onEdit),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Edit, "Edit monthly budget", tint = L.text, modifier = Modifier.size(16.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        if (!summary.hasBudget) {
            Text("Not set yet", color = L.text, fontSize = 26.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(4.dp))
            Text("Set one number. Every head stays Open until you plan it.", color = L.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            MonoButton("Set your monthly budget", onEdit)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(inr(summary.budget), color = L.text, fontSize = 30.sp, fontWeight = FontWeight.Light)
                Spacer(Modifier.width(8.dp))
                Text(
                    "${inr(max(0.0, summary.remaining))} left",
                    color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            ThinProgress(
                summary.totalSpent, summary.budget.coerceAtLeast(0.0001), height = 6.dp,
                fill = if (summary.remaining < -0.004) L.red else L.accent,
                track = L.border.copy(alpha = 0.45f)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "${inr(summary.totalSpent)} spent of ${inr(summary.budget)}",
                color = L.muted, fontSize = 12.sp, maxLines = 2
            )
            if (!reviewed) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Review your monthly budget",
                    color = L.muted, fontSize = 12.sp,
                    modifier = Modifier.clickable(onClick = onReview).padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun CommittedRow(row: HeadMonth, now: LocalDate, pad: androidx.compose.ui.unit.Dp = 24.dp, onClick: () -> Unit) {
    val due = dueLabel(row.head.dueDay, now)
    val status = statusLabel(row.status)
    val line = if (row.status == CommitmentStatus.SETTLED) {
        status
    } else {
        listOfNotNull(status, due, "${inr(row.paid)} paid · ${inr(row.unpaid)} to go")
            .joinToString(" · ")
    }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = pad, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeadTile(row.head.name, 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.head.name, color = L.text, fontSize = 15.sp, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    line, color = if (due == "Overdue" && row.status != CommitmentStatus.SETTLED) L.warn else L.muted,
                    fontSize = 11.sp, maxLines = 1
                )
            }
            Spacer(Modifier.width(8.dp))
            Num(inr(row.head.amount), size = 14.sp)
        }
        Hairline()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlannedRow(
    row: HeadMonth, month: String, nudges: Set<String>,
    pad: androidx.compose.ui.unit.Dp = 24.dp,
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
                HeadTile(row.head.name, 34.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(row.head.name, color = L.text, fontSize = 15.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${inr(row.spent)} of ${inr(row.head.amount)}",
                        color = L.muted, fontSize = 11.sp, maxLines = 1
                    )
                }
                Spacer(Modifier.width(8.dp))
                Num(
                    if (row.head.excluded) "Excluded"
                    else if (row.over) "${inr(row.spent - row.head.amount)} over"
                    else "${inr(row.head.amount - row.spent)} left",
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
                    if (nudge == 100) "This plan is used up."
                    else "Most of this plan is used.",
                    color = if (nudge == 100) L.warn else L.muted, fontSize = 11.sp
                )
            }
        }
        Hairline()
    }
}

@Composable
private fun OpenRow(summary: MonthlyBudget, pad: androidx.compose.ui.unit.Dp = 24.dp, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = pad, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(L.surface)
                    .border(1.dp, L.border, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("O", color = L.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Open", color = L.text, fontSize = 15.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (summary.hasBudget) "${inr(summary.openSpent)} spent from this pool"
                    else "Set a monthly budget to see this pool",
                    color = L.muted, fontSize = 11.sp, maxLines = 2
                )
            }
            Spacer(Modifier.width(8.dp))
            Num(
                if (summary.hasBudget) inr(summary.openPool) else "—",
                size = 14.sp, color = if (summary.hasBudget && summary.openPool < 0) L.red else L.text
            )
        }
        Hairline()
    }
}

@Composable
private fun OpenWarningCard(onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(14.dp)).background(L.surface)
            .border(1.dp, L.border, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text("Open spending is above 15% of the pool", color = L.text, fontSize = 13.sp)
        Spacer(Modifier.height(3.dp))
        Text(
            "A plan for the heads you use most keeps the rest of the month calm.",
            color = L.muted, fontSize = 12.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Got it", color = L.accent, fontSize = 12.sp,
            modifier = Modifier.clickable(onClick = onDismiss).padding(vertical = 4.dp)
        )
    }
}

@Composable
private fun SuggestedRow(name: String, lastMonth: Double, pad: androidx.compose.ui.unit.Dp = 24.dp, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = pad, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeadTile(name, 30.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = L.text, fontSize = 14.sp, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text("${inr(lastMonth)} last month", color = L.muted, fontSize = 11.sp)
            }
            Text("Plan ${inr(roundUpTo100(lastMonth))}", color = L.accent, fontSize = 12.sp)
        }
        Hairline()
    }
}

@Composable
private fun BudgetAmountSheet(vm: MainViewModel, current: Double, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(if (current > 0) fmtAmt(current) else "") }
    var error by remember { mutableStateOf<String?>(null) }
    AppSheet(onDismiss = onDismiss, heightFraction = 0.46f) {
        SheetHeader(
            "Monthly budget",
            "One number for the whole month",
            onDismiss
        )
        SheetSection("Amount", "Committed and Planned caps draw from this. The rest is Open.") {
            Field("Amount (INR)", value, { value = cleanAmount(it) }, kb = KeyboardType.Decimal)
        }
        if (error != null) Text(error!!, color = L.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton("Clear", {
                vm.setOverallBudget(0.0, done = onDismiss, fail = { error = it })
            }, Modifier.weight(1f), filled = false)
            MonoButton("Save", {
                val amount = value.toDoubleOrNull() ?: 0.0
                vm.setOverallBudget(amount, done = onDismiss, fail = { error = it })
            }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun HeadPickerSheet(
    heads: List<MonthHead>, onPick: (MonthHead) -> Unit, onDismiss: () -> Unit
) {
    AppSheet(onDismiss = onDismiss, heightFraction = 0.78f) {
        SheetHeader("Heads", "Tap one to set its role and amount", onDismiss)
        if (heads.isEmpty()) {
            Text("Add an expense head first.", color = L.muted, fontSize = 13.sp)
        }
        heads.sortedWith(compareBy<MonthHead> { roleOrder(it.role) }.thenBy { it.name.lowercase() })
            .forEach { h ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(h) }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeadTile(h.name, 30.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.name, color = L.text, fontSize = 14.sp, maxLines = 1)
                        Text(roleLabel(h.role), color = L.muted, fontSize = 11.sp)
                    }
                    if (h.amount > 0.0) Num(inr(h.amount), size = 13.sp, color = L.muted)
                    if (h.excluded) {
                        Spacer(Modifier.width(8.dp))
                        Text("Excluded", color = L.muted, fontSize = 11.sp)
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

private fun roleLabel(role: String): String = when (role) {
    BudgetRole.COMMITTED -> "Committed"
    BudgetRole.PLANNED -> "Planned"
    else -> "Open"
}

@Composable
private fun HeadBudgetSheet(
    vm: MainViewModel, edit: HeadEdit, onDismiss: () -> Unit
) {
    val roles = listOf(BudgetRole.COMMITTED, BudgetRole.PLANNED, BudgetRole.OPEN)
    var role by remember(edit) { mutableStateOf(edit.role) }
    var amount by remember(edit) { mutableStateOf(if (edit.amount > 0) fmtAmt(edit.amount) else "") }
    var dueDay by remember(edit) { mutableStateOf(if (edit.dueDay in 1..31) edit.dueDay.toString() else "") }
    var excluded by remember(edit) { mutableStateOf(edit.excluded) }
    var error by remember { mutableStateOf<String?>(null) }
    val name = edit.name

    AppSheet(onDismiss = onDismiss, heightFraction = 0.72f) {
        SheetHeader(name.ifBlank { "Head" }, "Committed, Planned or Open", onDismiss)
        SheetSection("Role", "Committed is a known bill. Planned is a cap. Open is everything else.") {
            SegmentedChoice(
                labels = listOf("Committed", "Planned", "Open"),
                selected = roles.indexOf(role).coerceAtLeast(0),
                onSelect = { role = roles[it] },
                fill = true
            )
            if (role != BudgetRole.OPEN) {
                Field(
                    if (role == BudgetRole.COMMITTED) "Amount (INR)" else "Cap for the month (INR)",
                    amount, { amount = cleanAmount(it) }, kb = KeyboardType.Decimal
                )
            }
            if (role == BudgetRole.COMMITTED) {
                Field(
                    "Due day (optional)", dueDay,
                    { dueDay = it.filter(Char::isDigit).take(2) }, kb = KeyboardType.Number
                )
            }
        }
        SheetSection("Budget", "Excluded heads stay in the ledger but never touch this budget.") {
            SwitchRow("Exclude from budget", excluded) { excluded = it }
        }
        if (error != null) Text(error!!, color = L.red, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton("Clear", {
                role = BudgetRole.OPEN
                amount = ""
                dueDay = ""
                vm.setHeadBudget(name, BudgetRole.OPEN, 0.0, 0, excluded, done = onDismiss, fail = { error = it })
            }, Modifier.weight(1f), filled = false)
            MonoButton("Save", {
                val parsed = amount.toDoubleOrNull() ?: 0.0
                vm.setHeadBudget(
                    name, role, parsed, dueDay.toIntOrNull() ?: 0, excluded,
                    done = onDismiss, fail = { error = it }
                )
            }, Modifier.weight(1f))
        }
    }
}

/**
 * One head for one month: the entries, what they add up to, and a pencil for the role and cap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadTransactionsSheet(
    head: String, periodLabel: String, txns: List<Txn>,
    names: Map<Long, String>, people: Map<Long, String>, tripNames: Map<Long, String>,
    note: String?, onOpen: (Txn) -> Unit, onEditCap: () -> Unit, onDismiss: () -> Unit
) {
    // The list is already the exact set of rows behind Spent; count and total come from it.
    val net = txns.sumOf { if (it.isRefund) -it.myAmount else it.myAmount }
    val sorted = txns.sortedByDescending { it.date }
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
                    HeadTile(head, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(head, color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "$periodLabel · ${txns.size} ${if (txns.size == 1) "entry" else "entries"}",
                            color = L.muted, fontSize = 12.sp
                        )
                    }
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(L.bg)
                            .border(1.dp, L.border, CircleShape).clickable(onClick = onEditCap),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Edit, "Edit head", tint = L.text, modifier = Modifier.size(17.dp)) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cap("Spent", Modifier.weight(1f), color = L.muted)
                    Num(inr(net), size = 18.sp, color = L.text)
                }
                if (note != null) {
                    Text(note, color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp))
                }
                Spacer(Modifier.height(8.dp))
                Hairline()
            }
            if (sorted.isEmpty()) {
                item {
                    Text(
                        "No entries in this head for $periodLabel.",
                        color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 16.dp)
                    )
                }
            } else {
                sorted.groupBy { it.date }.entries.forEach { (date, list) ->
                    item(key = "bh-$date") { DayHeaderRow(date, pad = 18.dp) }
                    items(list, key = { "bt-${it.id}" }) { t ->
                        TxnRow(
                            t, names, people, tripNames,
                            onClick = { onOpen(t) }, onDelete = {}, canDelete = false
                        )
                    }
                }
            }
        }
    }
}
