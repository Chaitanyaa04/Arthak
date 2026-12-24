package com.arthak.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private fun typeName(t: String) = when (t) {
    "CASH" -> "Cash"
    "CARD" -> "Credit card"
    "UPI" -> "UPI wallet"
    "WALLET" -> "Wallet / UPI"
    "BANK" -> "Bank account"
    else -> t.lowercase().replaceFirstChar { it.uppercase() }
}

/** UPI and wallets behave the same here, so they share one meaningful type. Old UPI data stays valid. */
private fun isWalletLike(t: String) = t == "WALLET" || t == "UPI"

private val ACCOUNT_TYPES = listOf(
    "Bank account" to "BANK", "Cash" to "CASH",
    "Wallet / UPI" to "WALLET", "Credit card" to "CARD", "Custom…" to "CUSTOM"
)

/** Custom labels are stored as short uppercase tokens so backups stay portable and safe to parse. */
private fun customAccountType(raw: String): String {
    val s = raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "_").trim('_')
    return if (s.length < 3) "OTHER" else s.take(24)
}

private fun delta(t: Txn, id: Long): Double = LedgerMath.delta(t, id)

/** Balance of one account over the last [days] days, for the card sparkline. */
fun accountSeries(a: Account, txns: List<Txn>, days: Int = 30): List<Double> {
    val flows = txns.filter { it.accountId == a.id || it.toAccountId == a.id }.sortedBy { it.date }
    val start = LocalDate.now().minusDays((days - 1).toLong())
    var run = a.openingBalance
    var idx = 0
    val out = ArrayList<Double>(days)
    for (i in 0 until days) {
        val dm = dayMillis(start.plusDays(i.toLong()))
        while (idx < flows.size && flows[idx].date <= dm) { run += delta(flows[idx], a.id); idx++ }
        out.add(run)
    }
    return out
}

@Composable
fun Sparkline(v: List<Double>, modifier: Modifier, color: Color) {
    Canvas(modifier) {
        if (v.size < 2) return@Canvas
        val mn = v.min(); val mx = v.max()
        val span = if (mx - mn > 0) mx - mn else 1.0
        val pad = 3.dp.toPx()
        val path = Path()
        v.forEachIndexed { i, y ->
            val px = size.width * i / (v.size - 1)
            val py = size.height - pad - ((y - mn) / span * (size.height - 2 * pad)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

/** Every account card and the add tile share one height, so a credit card never jumps taller. */
private val ACCOUNT_CARD_HEIGHT = 208.dp

@Composable
fun AccountCard(
    a: Account, balance: Double, series: List<Double>, hide: Boolean, parens: Boolean = false,
    onEdit: (() -> Unit)? = null, bill: CardCycleMath.Bill? = null,
    onPay: (() -> Unit)? = null, onStatement: (() -> Unit)? = null
) {
    val base = cardColor(a.color)
    // Saturated gradients read well on dark themes. Paper gets a soft tinted card with dark
    // text so it belongs to the light palette instead of repeating the black-theme card.
    val dark = L.dark
    val fg = if (dark) Color.White else L.text
    val fgMuted = if (dark) Color.White.copy(alpha = 0.6f) else L.muted
    val top = if (dark) base else lerp(base, Color.White, 0.84f)
    val bottom = if (dark) lerp(base, Color.Black, 0.5f) else lerp(base, Color.White, 0.95f)
    val shape = RoundedCornerShape(22.dp)
    val billed = bill != null && bill.hasCycle
    val graphColor = if (dark) Color.White.copy(alpha = 0.75f) else lerp(base, Color.Black, 0.38f)
    Box(
        Modifier.fillMaxWidth().height(ACCOUNT_CARD_HEIGHT).clip(shape)
            .background(Brush.linearGradient(listOf(top, bottom)))
            .then(
                if (dark) Modifier
                else Modifier.border(1.dp, lerp(base, Color.Black, 0.16f).copy(alpha = 0.26f), shape)
            )
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            // Name owns the row; the type sits underneath so long names can still ellipsize.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        a.name, color = fg, fontSize = 17.sp, lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        typeName(a.type), color = fgMuted, fontSize = 10.5.sp,
                        lineHeight = 12.sp, letterSpacing = 0.6.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (onEdit != null) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).tactile(onEdit),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Edit, "Edit account or balance", tint = fg.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (billed && bill != null) {
                CardBillBody(
                    bill, base, fg, fgMuted, hide, series, graphColor, onPay, onStatement,
                    Modifier.fillMaxWidth().weight(1f)
                )
            } else {
                // Every account gets the balance + sparkline treatment, including cards.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    val isCard = a.type == "CARD"
                    val owedCard = isCard && balance < -0.004
                    val cardCredit = isCard && balance > 0.004
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                owedCard -> "YOU OWE"
                                cardCredit -> "CARD CREDIT"
                                else -> "BALANCE"
                            }, color = fgMuted, fontSize = 11.sp,
                            lineHeight = 12.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        val txt = when {
                            hide -> "••••••"
                            owedCard -> inrS(balance)
                            cardCredit -> inrS(balance)
                            else -> balanceText(balance, parens)
                        }
                        Text(
                            txt, color = when {
                                hide -> fg
                                owedCard -> L.red
                                cardCredit -> L.green
                                else -> fg
                            },
                            style = TextStyle(
                                fontSize = 30.sp, lineHeight = 32.sp, fontWeight = FontWeight.Light,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isCard) {
                        // A card without a saved cycle keeps a compact way in beside its graph.
                        Column(horizontalAlignment = Alignment.End) {
                            Sparkline(series, Modifier.width(84.dp).height(28.dp), graphColor)
                            Spacer(Modifier.height(3.dp))
                            Box(
                                Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(11.dp))
                                    .border(1.dp, if (dark) Color.White.copy(alpha = 0.24f) else L.border, RoundedCornerShape(11.dp))
                                    .tactile { onEdit?.invoke() }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Set billing cycle", color = fg, fontSize = 11.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Sparkline(
                            series, Modifier.width(92.dp).height(42.dp), graphColor
                        )
                    }
                }
            }
        }
    }
}

/**
 * Credit-card slots: current balance as the head with total outstanding tucked beside it, one
 * settlement line when closed statements are unpaid and one action row. The outer card height
 * is shared with every other account, so the body uses the same scale and padding.
 */
@Composable
private fun CardBillBody(
    bill: CardCycleMath.Bill, base: Color, fg: Color, muted: Color, hide: Boolean,
    series: List<Double>, graphColor: Color,
    onPay: (() -> Unit)?, onStatement: (() -> Unit)?, modifier: Modifier = Modifier
) {
    val credit = bill.outstanding < -0.004
    val owed = bill.outstanding > 0.004
    val currentCredit = bill.currentBalance < -0.004
    val settlement = bill.settlementOutstanding
    val showSettlement = settlement > 0.005
    val due = bill.nextDue
    val days = if (due != null) bill.dueInDays else null
    val dueSoon = days != null && days <= 3
    val urgent = dueSoon
    val dueColor = when {
        days != null && days < 0 -> L.red
        dueSoon -> L.warn
        else -> muted
    }
    Column(modifier, verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    "CURRENT BALANCE", color = muted, fontSize = 11.sp, lineHeight = 12.sp,
                    letterSpacing = 1.1.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    when {
                        hide -> "••••••"
                        currentCredit -> "Credit ${inrS(-bill.currentBalance)}"
                        else -> inrS(bill.currentBalance)
                    },
                    color = when { hide -> fg; currentCredit -> L.green; else -> fg },
                    style = TextStyle(
                        fontSize = 30.sp, lineHeight = 32.sp, fontWeight = FontWeight.Light,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            // Same right-side sparkline slot as every other account card; the total owed or
            // credit sits directly under it instead of wrapping onto a third text line.
            Column(horizontalAlignment = Alignment.End) {
                Sparkline(series, Modifier.width(76.dp).height(26.dp), graphColor)
                Spacer(Modifier.height(5.dp))
                Text(
                    if (credit) "CREDIT" else "OUTSTANDING", color = muted,
                    fontSize = 9.sp, lineHeight = 10.sp, letterSpacing = 0.9.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    when {
                        hide -> "••••"
                        credit -> inrS(bill.credit)
                        owed -> inrS(bill.outstanding)
                        else -> inrS(0.0)
                    },
                    color = if (credit && !hide) L.green else fg,
                    fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (showSettlement) {
                // The line opens statement history; the action row owns payment so an urgent
                // bill has one clear red "Pay bill" button instead of two competing prompts.
                val lineClick = onStatement ?: onPay
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .then(if (lineClick != null) Modifier.clickable(onClick = lineClick) else Modifier)
                        .padding(vertical = 1.dp)
                ) {
                    Text(
                        "Settlement · ${if (hide) "••••" else inrS(settlement)}",
                        color = fg, fontSize = 12.5.sp, lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    val line = if (due != null && due.dueDate != null) buildString {
                        append(due.label)
                        append(" · due ").append(dayShort(due.dueDate))
                        append(" · ").append(dueInShort(days))
                    } else bill.previous?.let {
                        "${it.label} · ${statementStatus(it)}"
                    } ?: "Opening balance"
                    Text(
                        line, color = dueColor, fontSize = 10.5.sp, lineHeight = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 42.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (owed && onPay != null) {
                    Box(
                        Modifier.weight(1f).heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (urgent) L.red else fg).tactile(onPay),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Pay bill",
                            color = when {
                                urgent -> Color.White
                                L.dark -> base
                                else -> L.surface
                            },
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onStatement != null) {
                    Box(
                        Modifier.weight(if (owed && onPay != null) 0.8f else 1f).heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(12.dp)).border(1.dp, fg.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .tactile(onStatement),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (credit) "Credit details" else "Statements", color = fg, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun dayShort(ms: Long): String =
    java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH))

/** Same timing without the repeated "due" when the date is already in the line. */
private fun dueInShort(days: Long?): String = when {
    days == null -> ""
    days < 0 -> "overdue by ${-days} ${if (days == -1L) "day" else "days"}"
    days == 0L -> "today"
    days == 1L -> "tomorrow"
    else -> "in $days days"
}

@Composable
private fun AddCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth().height(ACCOUNT_CARD_HEIGHT).clip(shape).border(1.dp, L.border, shape)
            .tactile(pressedScale = 0.985f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("+", color = L.text, fontSize = 36.sp, fontWeight = FontWeight.Light)
            Cap("Add account", color = L.text)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color = L.text) {
    Column { Cap(label); Spacer(Modifier.height(4.dp)); Num(value, size = 15.sp, color = valueColor) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WalletView(vm: MainViewModel, onTransfer: () -> Unit, onMsg: (String) -> Unit, modifier: Modifier = Modifier) {
    val allAccs by vm.orderedAccounts.collectAsState()
    val bal by vm.balances.collectAsState()
    val txns by vm.txns.collectAsState()
    val hide by vm.prefs.hideBalances.collectAsState()
    val parens by vm.prefs.parenNegatives.collectAsState()
    val peopleNames by vm.peopleNames.collectAsState()
    val trips by vm.trips.collectAsState()
    val tripNames = remember(trips) { trips.associate { it.id to it.name } }
    val oldAdjustments by vm.oldAdjustmentIds.collectAsState()
    val cardRepairs by vm.cardRepairCandidates.collectAsState()
    var reviewRepairs by remember { mutableStateOf(false) }
    val order by vm.prefs.accountOrder.collectAsState()
    val bills by vm.cardBills.collectAsState()
    val cycles by vm.cardCycles.collectAsState()
    val accs = remember(allAccs, order) {
        val active = allAccs.filter { !it.archived }
        val byId = active.associateBy { it.id }
        order.mapNotNull(byId::get) + active.filter { it.id !in order }
    }
    var draggingId by remember { mutableLongStateOf(0L) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    // Reorder locally first: cards slide immediately, and the saved order is written once on release.
    var dragOrder by remember { mutableStateOf<List<Long>>(emptyList()) }
    val reordering = draggingId != 0L
    var settling by remember { mutableStateOf(false) }
    val shown = remember(accs, dragOrder) {
        if (dragOrder.isEmpty()) accs
        else {
            val byId = accs.associateBy { it.id }
            dragOrder.mapNotNull(byId::get) + accs.filter { it.id !in dragOrder }
        }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<Account?>(null) }
    var statementFor by remember { mutableStateOf<Account?>(null) }
    var selectedId by remember { mutableLongStateOf(-1L) }
    // Track the account, not its slot, so archiving or reordering cannot silently
    // make Edit / Recent point at a different account.
    LaunchedEffect(shown) {
        if (dragOrder.isNotEmpty() && accs.map { it.id } == dragOrder) dragOrder = emptyList()
        if (selectedId !in shown.map { it.id }) selectedId = shown.firstOrNull()?.id ?: 0L
    }
    LaunchedEffect(listState.firstVisibleItemIndex) {
        if (!reordering && !settling && dragOrder.isEmpty())
            selectedId = shown.getOrNull(listState.firstVisibleItemIndex)?.id ?: 0L
    }
    fun m(s: String) = if (hide) "••••••" else s
    fun total(type: String) = accs.filter { it.type == type }.sumOf { bal[it.id] ?: 0.0 }
    val net = accs.sumOf { bal[it.id] ?: 0.0 }
    val cashBank = total("BANK") + total("CASH")
    val owed = total("CARD").let { if (it < 0) -it else 0.0 }
    val names = remember(allAccs) { allAccs.associate { it.id to it.name } }
    val cur = shown.firstOrNull { it.id == selectedId }
    val currentIndex = if (selectedId == 0L) shown.size else shown.indexOfFirst { it.id == selectedId }.let { if (it < 0) 0 else it }

    /** Returns the slots actually moved, so edge stops never consume the drag distance. */
    fun moveLocal(id: Long, delta: Int): Int {
        if (delta == 0) return 0
        val ids = (if (dragOrder.isEmpty()) shown.map { it.id } else dragOrder).toMutableList()
        val from = ids.indexOfFirst { it == id }
        if (from < 0 || ids.size < 2) return 0
        val to = (from + delta).coerceIn(0, ids.lastIndex)
        if (from == to) return 0
        ids.add(to, ids.removeAt(from))
        dragOrder = ids
        return to - from
    }

    LazyColumn(modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(24.dp, 12.dp, 24.dp, 18.dp)) {
                if (cardRepairs.isNotEmpty()) {
                    Surface(color = L.surface, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, L.border)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Card credit sign check", color = L.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${cardRepairs.size} earlier card reconcile${if (cardRepairs.size == 1) "" else "s"} may have turned a credit into an amount owed because of the old balance form. Review before changing anything.", color = L.muted, fontSize = 12.sp, lineHeight = 17.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MonoButton("Review", { reviewRepairs = true }, Modifier.weight(1f))
                                MonoButton("Not now", { vm.dismissCardRepairs() }, Modifier.weight(1f), filled = false)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (oldAdjustments.isNotEmpty()) {
                    Surface(color = L.surface, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, L.border)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Old balance adjustments found", color = L.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${oldAdjustments.size} old Suspense balance-adjustment row${if (oldAdjustments.size == 1) "" else "s"} can be converted to the separate Adjustment head. Nothing changes without your confirmation.", color = L.muted, fontSize = 12.sp, lineHeight = 17.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MonoButton("Convert", { vm.convertOldAdjustments { n -> onMsg(if (n > 0) "Converted $n adjustment${if (n == 1) "" else "s"}" else "No adjustments converted") } }, Modifier.weight(1f))
                                MonoButton("Not now", { vm.dismissOldAdjustments() }, Modifier.weight(1f), filled = false)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    CapInfo("Net worth", "Money across your active accounts. Cards owed are subtracted.", color = L.text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(
                            if (hide) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Toggle balances", tint = L.text,
                            modifier = Modifier.size(20.dp).clickable { vm.prefs.setHide(!hide) }
                        )
                        Icon(Icons.Rounded.SwapHoriz, "Transfer money", tint = L.text,
                            modifier = Modifier.size(20.dp).clickable(onClick = onTransfer))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Num(m(balanceText(net, parens)), size = 46.sp, weight = FontWeight.Light, color = if (net < 0 && !hide) L.red else L.text)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    Stat("Cash & bank", m(inrS(cashBank)))
                    Stat("Cards owed", m(if (owed > 0.004) inrS(-owed) else inrS(0.0)), valueColor = if (!hide && owed > 0.004) L.red else L.text)
                    Stat("Wallets & UPI", m(inrS(accs.filter { isWalletLike(it.type) }.sumOf { bal[it.id] ?: 0.0 })))
                }
            }
        }
        item {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cardWidth = maxWidth - 48.dp
                val slotPx = with(LocalDensity.current) { (cardWidth + 12.dp).toPx() }
                val liftPx = with(LocalDensity.current) { 12.dp.toPx() }
                val haptic = LocalHapticFeedback.current
                val allowHaptic = LocalHaptics.current
                val snap = rememberSnapFlingBehavior(listState)
                LazyRow(
                    state = listState,
                    flingBehavior = snap,
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    userScrollEnabled = !reordering
                ) {
                    items(shown, key = { it.id }) { a ->
                        val held = draggingId == a.id
                        Box(
                            Modifier.width(cardWidth)
                                // Neighbours slide to their new place; the held card must stay under the finger.
                                .then(if (held) Modifier else Modifier.animateItemPlacement())
                                .zIndex(if (held) 1f else 0f)
                                .graphicsLayer {
                                    translationX = if (held) dragDx else 0f
                                    val s = if (held) 1.03f else 1f
                                    scaleX = s
                                    scaleY = s
                                    shadowElevation = if (held) liftPx else 0f
                                }
                                .pointerInput(a.id, slotPx, accs.map { it.id }) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragOrder = accs.map { it.id }
                                            draggingId = a.id
                                            dragDx = 0f
                                            if (allowHaptic) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = {
                                            val committed = dragOrder
                                            if (committed.isNotEmpty() && committed != accs.map { it.id })
                                                vm.prefs.setAccountOrder(committed)
                                            val target = committed.indexOfFirst { it == a.id }
                                            draggingId = 0L
                                            dragDx = 0f
                                            if (target >= 0) {
                                                settling = true
                                                scope.launch {
                                                    listState.animateScrollToItem(target)
                                                    selectedId = a.id
                                                    settling = false
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            dragOrder = emptyList()
                                            draggingId = 0L
                                            dragDx = 0f
                                        }
                                    ) { change, drag ->
                                        change.consume()
                                        dragDx += drag.x
                                        val wanted = (dragDx / slotPx).roundToInt()
                                        if (wanted != 0) {
                                            val moved = moveLocal(a.id, wanted)
                                            if (moved != 0) {
                                                dragDx -= moved * slotPx
                                                if (allowHaptic) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                        // Keep the held card under the finger instead of drifting at an edge.
                                        dragDx = dragDx.coerceIn(-slotPx / 2f, slotPx / 2f)
                                    }
                                }
                        ) {
                            AccountCard(a, bal[a.id] ?: 0.0,
                                remember(a, txns) { accountSeries(a, txns) }, hide, parens,
                                onEdit = { editing = a },
                                bill = bills[a.id],
                                onPay = { vm.payCard(a.id) },
                                onStatement = { statementFor = a })
                        }
                    }
                    item(key = "add") { Box(Modifier.width(cardWidth)) { AddCard { adding = true } } }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(shown.size + 1) { i ->
                    Box(Modifier.padding(3.dp).size(if (i == currentIndex) 7.dp else 5.dp)
                        .background(if (i == currentIndex) L.text else L.border, CircleShape))
                }
                Spacer(Modifier.width(8.dp))
                InfoTip("Long-press a card and slide it to reorder.")
            }
            Hairline(Modifier.padding(top = 8.dp))
        }
        if (cur != null) {
            val mine = txns.filter { it.accountId == cur.id || it.toAccountId == cur.id }.take(15)
            item(key = "rh") { Cap("Recent · ${cur.name}", Modifier.padding(24.dp, 20.dp, 24.dp, 6.dp), color = L.text) }
            if (mine.isEmpty()) item(key = "re") { Text("No activity yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 8.dp)) }
            else itemsIndexed(mine, key = { _, t -> "a${cur.id}-${t.id}" }) { i, t ->
                val d = delta(t, cur.id)
                val canOpen = !t.type.startsWith("PERSON")
                Column(Modifier.padding(horizontal = 20.dp)) {
                    TxnCardItem(
                        t = t, names = names, people = peopleNames, slot = RowSlot.SINGLE,
                        tripNames = tripNames, includeDate = true, includeAccount = false,
                        amountText = (if (d >= 0) "+" else "−") + inr(d),
                        amountColor = if (d >= 0) L.green else L.text,
                        onClick = if (canOpen) ({ vm.edit(t) }) else null
                    )
                    if (i != mine.lastIndex) Spacer(Modifier.height(8.dp))
                }
            }
        }
        item { Spacer(Modifier.height(110.dp)) }
    }

    if (reviewRepairs && cardRepairs.isNotEmpty()) {
        CardRepairSheet(
            cardRepairs,
            onRepair = { ids ->
                reviewRepairs = false
                vm.repairCardSigns(ids) { msg -> onMsg(msg) }
            },
            onDismiss = { reviewRepairs = false }
        )
    }
    if (adding) AccountDialog(null, { adding = false }, { saved, _, cycle -> vm.saveAccount(saved, cycle); adding = false }, {})
    editing?.let { a ->
        AccountDialog(
            a, { editing = null },
            { saved, target, cycle ->
                if (target == null) vm.saveAccount(saved, cycle)
                else vm.saveAccount(saved, target, cycle) { _, msg -> onMsg(msg) }
                editing = null
            },
            { deleteCandidate = a; editing = null },
            currentBalance = bal[a.id] ?: 0.0,
            reconcile = true,
            cycle = cycles.filter { it.accountId == a.id }.maxByOrNull { it.effectiveFrom }
        )
    }
    deleteCandidate?.let { a ->
        ConfirmDeleteAccountDialog(
            a,
            { vm.deleteAccount(a.id); deleteCandidate = null },
            { deleteCandidate = null }
        )
    }
    statementFor?.let { a ->
        bills[a.id]?.let { bill ->
            CardStatementSheet(
                a, bill, allAccs.associate { it.id to it.name }, hide,
                onDismiss = { statementFor = null },
                onPay = { statementFor = null; vm.payCard(a.id) },
                onMinDue = { end, v -> vm.setMinimumDue(a.id, end, v) }
            )
        }
    }
}

/** One statement at a glance: what was billed, what was paid, and which payments cleared it. */
@Composable
fun CardStatementSheet(
    account: Account, bill: CardCycleMath.Bill, names: Map<Long, String>, hide: Boolean,
    onDismiss: () -> Unit, onPay: () -> Unit, onMinDue: (Long, Double?) -> Unit
) {
    val statements = bill.statements.sortedByDescending { if (it.opening) Long.MIN_VALUE else it.periodEnd }
    AppSheet(onDismiss = onDismiss, heightFraction = 0.86f) {
        SheetHeader(
            "${account.name} statements",
            "Built from this card's transactions · payments clear the oldest bill first",
            onDismiss
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f)) {
                Cap("Total outstanding")
                Spacer(Modifier.height(4.dp))
                Num(
                    when {
                        hide -> "••••••"
                        bill.credit > 0.005 -> "Credit ${inrS(bill.credit)}"
                        else -> inrS(bill.outstanding)
                    },
                    size = 30.sp, color = when {
                        hide -> L.text
                        bill.credit > 0.005 -> L.green
                        else -> L.text
                    }, weight = FontWeight.Light
                )
            }
            Column {
                Cap("Current balance")
                Spacer(Modifier.height(4.dp))
                Num(
                    when {
                        hide -> "••••"
                        bill.currentBalance < -0.005 -> "Credit ${inrS(-bill.currentBalance)}"
                        else -> inrS(bill.currentBalance)
                    },
                    size = 15.sp
                )
            }
        }
        if (bill.outstanding > 0.005) MonoButton("Pay bill", onPay, Modifier.fillMaxWidth().heightIn(min = 48.dp))

        if (statements.isEmpty()) {
            Text(
                "No statement has closed yet. Purchases in the open cycle appear here as soon as the statement day passes.",
                color = L.muted, fontSize = 13.sp, lineHeight = 19.sp
            )
        }
        statements.forEach { s ->
            val label = if (s.opening) "Opening balance" else s.label
            val period = when {
                s.opening -> "Before the first cycle"
                s.periodStart <= 0L -> "Until ${dayShort(s.periodEnd)}"
                else -> "${dayShort(s.periodStart)} – ${dayShort(s.periodEnd)}"
            }
            SheetSection(label, "$period · ${statementStatus(s)}") {
                StatementAmount("Billed", s.billed, hide)
                if (s.paid > 0.005) StatementAmount("Paid", s.paid, hide, color = L.green)
                StatementAmount("Remaining", s.remaining, hide,
                    color = if (s.remaining > 0.005) L.red else L.muted)
                if (!s.opening) {
                    val next = bill.nextDue?.periodEnd == s.periodEnd
                    val timing = if (next) dueInShort(bill.dueInDays) else ""
                    val dueText = when {
                        s.status == CardCycleMath.Status.PAID ->
                            s.paidOn?.let { "Paid ${dayShort(it)}" } ?: "Paid"
                        s.dueDate != null -> buildString {
                            append("Due ").append(dayShort(s.dueDate))
                            if (timing.isNotBlank()) append(" · ").append(timing)
                        }
                        else -> ""
                    }
                    if (dueText.isNotBlank()) {
                        val days = if (next) bill.dueInDays else null
                        val warn = next && days != null && days <= 3
                        val dueColor = when {
                            !warn -> L.muted
                            days != null && days < 0 -> L.red
                            else -> L.warn
                        }
                        Text(
                            dueText,
                            color = dueColor,
                            fontSize = 12.sp,
                            modifier = if (warn) Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onPay)
                                .padding(vertical = 8.dp)
                            else Modifier
                        )
                    }
                }
                if (s.repayments.isNotEmpty()) {
                    Cap("Repayments", color = L.muted)
                    s.repayments.forEach { part ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (hide) "Payment applied" else inrS(part.amount),
                                    color = L.text, fontSize = 13.sp
                                )
                                Text(
                                    "${dayShort(part.date)} · from ${names[part.fromAccountId] ?: "account"}",
                                    color = L.muted, fontSize = 11.sp, maxLines = 1
                                )
                            }
                        }
                    }
                }
                if (!s.opening) {
                    MinDueField(s.periodEnd, s.minimumDue, hide, onMinDue)
                }
            }
        }
        Text(
            "Statements are always rebuilt from transactions. Deleting a repayment reopens the oldest bill it covered; nothing is frozen.",
            color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
        )
    }
}

@Composable
private fun StatementAmount(label: String, value: Double, hide: Boolean, color: Color = L.text) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = L.muted, fontSize = 13.sp)
        Num(if (hide) "••••" else inrS(value), size = 13.sp, color = color)
    }
}

private fun statementStatus(s: CardCycleMath.Statement): String = when (s.status) {
    CardCycleMath.Status.UNPAID -> "Unpaid"
    CardCycleMath.Status.PARTLY_PAID -> "Partly paid"
    CardCycleMath.Status.PAID -> "Paid"
}

/** Minimum due is optional and stored beside the closed statement only. */
@Composable
private fun MinDueField(periodEnd: Long, value: Double?, hide: Boolean, onSave: (Long, Double?) -> Unit) {
    var text by remember(periodEnd, value) { mutableStateOf(value?.let { fmtAmt(it) } ?: "") }
    val masked = hide && value != null && text == value?.let { fmtAmt(it) }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(
            "Minimum due (optional)", if (masked) "••••" else text,
            { text = cleanAmount(it) }, Modifier.weight(1f), KeyboardType.Decimal
        )
        if (text.isNotBlank() || value != null) {
            Box(
                Modifier.height(48.dp).clip(RoundedCornerShape(12.dp))
                    .border(1.dp, L.border, RoundedCornerShape(12.dp))
                    .tactile { onSave(periodEnd, text.toDoubleOrNull()) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) { Text(if (value == null) "Add" else "Save", color = L.text, fontSize = 12.sp) }
        }
    }
}

@Composable
fun ConfirmDeleteAccountDialog(account: Account, onConfirm: () -> Unit, onDismiss: () -> Unit) {    AppSheet(onDismiss = onDismiss, heightFraction = 0.52f) {
        SheetHeader("Delete ${account.name}?", "Ordinary transactions go to the Recycle Bin; other changes are permanent", onDismiss)
        SheetSection("What happens", "Nothing is destroyed silently.") {
            Text(
                "Ordinary transactions move to the Recycle Bin, so they can be restored later. Settlement and transfer records stay in your history so debts and account balances keep their money trail. The account is archived and hidden from pickers. Repeating entries and pending prompts for this account will be removed.",
                color = L.muted, fontSize = 13.sp, lineHeight = 19.sp
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton("Cancel", onDismiss, Modifier.weight(1f), filled = false)
            MonoButton("Delete", onConfirm, Modifier.weight(1f), danger = true)
        }
    }
}

/**
 * Reviewable repair for earlier card reconciles that the old form flipped from credit to owed.
 * Nothing is changed until the user confirms the selected audit rows; the original adjustment
 * and audit rows stay in place and receive a clearly labelled compensating entry instead.
 */
@Composable
private fun CardRepairSheet(
    candidates: List<CardSignRepair.Candidate>,
    onRepair: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember(candidates) { mutableStateOf(candidates.map { it.historyId }.toSet()) }
    val chosen = candidates.filter { it.historyId in selected }
    AppSheet(onDismiss = onDismiss, heightFraction = 0.74f) {
        SheetHeader(
            "Card credit sign check",
            "Review earlier card reconciles before repairing",
            onDismiss
        )
        SheetSection(
            "Earlier card reconciles",
            "Uncheck any move from credit to owed that you made on purpose."
        ) {
            candidates.forEach { c ->
                val on = c.historyId in selected
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .tactile { selected = if (on) selected - c.historyId else selected + c.historyId }
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (on) "Selected" else "Not selected",
                        tint = if (on) L.text else L.muted,
                        modifier = Modifier.padding(top = 1.dp).size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            c.accountName, color = L.text, fontSize = 14.sp, lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${dayShort(c.changedAt)} · was ${inrS(c.from)} credit, recorded as ${inrS(-c.to)} owed",
                            color = L.muted, fontSize = 12.sp, lineHeight = 16.sp
                        )
                        Text(
                            "Repair restores ${inrS(-c.to)} credit (+${inrS(c.delta)} to the ledger).",
                            color = L.muted, fontSize = 11.5.sp, lineHeight = 15.sp
                        )
                    }
                }
            }
        }
        SheetSection("Safety", "Nothing is overwritten or deleted.") {
            Text(
                "Repairing appends a new Adjustment row for each selected audit entry and a repair entry to Change history. Original rows, backups and pending payment prompts stay untouched. A private safety snapshot is saved first.",
                color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
            )
            Text(
                "Only reconciles whose audit row moved a card from credit to owed are listed. If an opening balance was flipped by the old edit dialog, correct it in Edit account; opening balances have no audit row.",
                color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
            )
        }
        MonoButton(
            if (chosen.isEmpty()) "Select a reconcile to repair"
            else "Repair ${chosen.size} selected",
            { onRepair(chosen.map { it.historyId }.toSet()) },
            Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty()
        )
        MonoButton("Cancel", onDismiss, Modifier.fillMaxWidth(), filled = false)
    }
}

/**
 * Card balances are stored as ledger balances: an amount owed is negative and a card credit is
 * positive. The card form shows the same convention to the user (positive = owed,
 * negative = credit), so displaying and saving only flips the sign.
 */
private fun displayAmountFor(t: String, balance: Double) =
    if (t == "CARD") CardSignRepair.displayCardAmount(balance) else balance
private fun storedAmountFor(t: String, input: Double) =
    if (t == "CARD") CardSignRepair.storedCardAmount(input) else input

private fun cleanSignedAmount(s: String): String {
    val negative = s.trimStart().startsWith("-")
    val body = cleanAmount(s)
    return if (negative && body.isNotBlank() && body != "0") "-$body" else body
}

@Composable
fun AccountDialog(
    account: Account?, onDismiss: () -> Unit, onSave: (Account, Double?, CardCycleSetting?) -> Unit,
    onDelete: () -> Unit, currentBalance: Double = 0.0, reconcile: Boolean = false,
    cycle: CardCycleSetting? = null
) {
    var name by remember { mutableStateOf(account?.name ?: "") }
    var type by remember { mutableStateOf(account?.type ?: "BANK") }
    var customType by remember {
        mutableStateOf(account?.type?.takeIf { t -> ACCOUNT_TYPES.none { it.second == t } } ?: "")
    }
    var color by remember { mutableIntStateOf(account?.color ?: ((name.length + 3) % CARD_COLORS.size)) }
    var archived by remember { mutableStateOf(account?.archived ?: false) }
    var isDefault by remember { mutableStateOf(account?.isDefault ?: false) }
    // The latest saved rule pre-fills the sheet; leaving it untouched never creates a version.
    var cycleOn by remember { mutableStateOf(cycle != null) }
    var statementDay by remember { mutableStateOf((cycle?.statementDay ?: 1).toString()) }
    var dueRule by remember { mutableStateOf(cycle?.dueRule ?: CardCycleMath.DAY_OF_MONTH) }
    var dueValue by remember {
        mutableStateOf((cycle?.dueValue ?: if (dueRule == CardCycleMath.DAY_OF_MONTH) 20 else 20).toString())
    }
    var notifyOn by remember { mutableStateOf(cycle?.notifyEnabled ?: false) }
    var notifyDays by remember { mutableStateOf((cycle?.notifyDaysBefore ?: 3).toString()) }
    var openingText by remember {
        mutableStateOf(account?.let { fmtAmt(displayAmountFor(it.type, it.openingBalance)) } ?: "")
    }
    var actualText by remember(account?.id, currentBalance, type) {
        mutableStateOf(if (account == null || !reconcile) "" else fmtAmt(displayAmountFor(type, currentBalance)))
    }
    var prevType by remember { mutableStateOf(type) }
    androidx.compose.runtime.LaunchedEffect(type) {
        if (prevType == type) return@LaunchedEffect
        openingText.toDoubleOrNull()?.let { openingText = fmtAmt(displayAmountFor(type, storedAmountFor(prevType, it))) }
        actualText.toDoubleOrNull()?.let { actualText = fmtAmt(displayAmountFor(type, storedAmountFor(prevType, it))) }
        prevType = type
    }
    val actualTarget = actualText.toDoubleOrNull()?.let { storedAmountFor(type, it) }
    val balanceGap = if (reconcile) actualTarget?.let { round2(it - currentBalance) } else null
    val canAdjust = balanceGap != null && abs(balanceGap) >= 0.005
    val openLabel = if (type == "CARD") "Amount owed (₹)" else "Opening balance (₹)"
    val currentLabel = if (type == "CARD") "Amount owed now (₹)" else "Actual balance (₹)"
    val typeHint = when (type) {
        "BANK" -> "Savings or current account. A negative balance is allowed."
        "CASH" -> "Money you carry. No special rules."
        "CARD" -> "Enter what you owe as a positive amount; a negative amount means the card is in credit. Owed amounts show in red."
        "WALLET", "UPI" -> "UPI apps and prepaid wallets behave the same: a plain balance."
        else -> "Your own label. It stays inside your backup."
    }
    fun builtAccount(): Account {
        val v = openingText.toDoubleOrNull() ?: 0.0
        val savedType = if (type == "CUSTOM") customAccountType(customType) else type
        return Account(account?.id ?: 0, name.trim(), savedType, storedAmountFor(savedType, v),
            color, archived, isDefault && !archived)
    }
    fun builtCycle(): CardCycleSetting? {
        if (type != "CARD" || !cycleOn) return null
        val rule = if (dueRule == CardCycleMath.DAYS_AFTER) CardCycleMath.DAYS_AFTER else CardCycleMath.DAY_OF_MONTH
        val dueMax = if (rule == CardCycleMath.DAY_OF_MONTH) 31 else 60
        val dueMin = if (rule == CardCycleMath.DAY_OF_MONTH) 1 else 0
        return CardCycleSetting(
            accountId = account?.id ?: 0L,
            effectiveFrom = 0L,   // the repository stamps the day the user saves
            statementDay = statementDay.toIntOrNull()?.coerceIn(1, 31) ?: 1,
            dueRule = rule,
            dueValue = (dueValue.toIntOrNull() ?: 20).coerceIn(dueMin, dueMax),
            notifyEnabled = notifyOn,
            notifyDaysBefore = (notifyDays.toIntOrNull() ?: 3).coerceIn(0, 60)
        )
    }
    AppSheet(onDismiss = onDismiss) {
        SheetHeader(
            title = if (account == null) "New account" else "Edit account",
            subtitle = if (account == null) "Set up where your money lives" else "Details, balance and visibility",
            onDismiss = onDismiss,
            onDelete = if (account != null) onDelete else null
        )
        if (name.isBlank()) Text("Add a name to save this account.", color = L.red, fontSize = 12.sp)

        SheetSection("Identity", "How this account reads across Arthak.") {
            Field("Name", name, { name = it })
            Picker("Type", typeName(type), ACCOUNT_TYPES, { type = it })
            Text(typeHint, color = L.muted, fontSize = 12.sp, lineHeight = 18.sp)
            if (type == "CUSTOM") Field("Custom type (e.g. Gold)", customType, { customType = it })
        }

        SheetSection(
            "Balance",
            if (reconcile) "Starting figure and today's real-world balance." else "Starting figure for this account."
        ) {
            Field(openLabel, openingText, { openingText = cleanSignedAmount(it) }, kb = KeyboardType.Decimal)
            if (reconcile) {
                Hairline()
                CapInfo("Current balance", "Save or Save balance; the difference is recorded as a separate balance adjustment.", color = L.text)
                Field(currentLabel, actualText, { actualText = cleanSignedAmount(it) }, kb = KeyboardType.Decimal)
                Num(
                    if (canAdjust && balanceGap != null) {
                        val gap = inr(abs(balanceGap))
                        if (type == "CARD") {
                            if (balanceGap > 0) "Will reduce the amount owed by $gap (recorded as Adjustment)."
                            else "Will increase the amount owed by $gap (recorded as Adjustment)."
                        } else {
                            "Will record ${if (balanceGap > 0) "an increase" else "a decrease"} of $gap as Adjustment."
                        }
                    } else "No change yet.",
                    size = 12.sp, color = L.muted
                )
                MonoButton("Save balance", {
                    if (canAdjust && actualTarget != null) onSave(builtAccount(), round2(actualTarget), builtCycle())
                }, Modifier.fillMaxWidth(), filled = false, enabled = canAdjust)
            }
        }

        if (type == "CARD") {
            SheetSection(
                "Billing cycle",
                "Statements are rebuilt from transactions. The latest statement day applies to every cycle, so spend after the new cut-off moves to the current period."
            ) {
                SwitchRow("Build statements for this card", cycleOn) { cycleOn = it }
                if (cycleOn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Field(
                            "Statement day", statementDay,
                            { statementDay = it.filter { c -> c.isDigit() }.take(2) },
                            Modifier.weight(1f), KeyboardType.Number
                        )
                        Field(
                            if (dueRule == CardCycleMath.DAY_OF_MONTH) "Due day" else "Days after", dueValue,
                            { dueValue = it.filter { c -> c.isDigit() }.take(2) },
                            Modifier.weight(1f), KeyboardType.Number
                        )
                    }
                    Picker(
                        "Due date",
                        if (dueRule == CardCycleMath.DAY_OF_MONTH) "Day of the month" else "Days after the statement",
                        listOf("Day of month" to CardCycleMath.DAY_OF_MONTH, "Days after statement" to CardCycleMath.DAYS_AFTER),
                        { dueRule = it }
                    )
                    Text(
                        "Days 29–31 use the last day of shorter months.",
                        color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
                    )
                    Hairline()
                    SwitchRow("Remind me before the due date", notifyOn) { notifyOn = it }
                    if (notifyOn) Field(
                        "Days before", notifyDays,
                        { notifyDays = it.filter { c -> c.isDigit() }.take(2) },
                        kb = KeyboardType.Number
                    )
                    Text(
                        "One quiet reminder at 09:00, once per statement. The lock screen never shows an amount.",
                        color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
                    )
                }
            }
        }

        SheetSection("Behaviour", "Defaults and how the card appears.") {
            SwitchRow("Use as default account", isDefault) { isDefault = it }
            SwitchRow("Archive (hide from pickers)", archived) { archived = it }
            Cap("Card colour", color = L.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                CARD_COLORS.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(32.dp).background(c, CircleShape)
                            .border(if (i == color) 2.dp else 1.dp, if (i == color) L.text else L.border, CircleShape)
                            .tactile { color = i }
                    )
                }
            }
        }
        MonoButton("Save account", {
            if (name.isNotBlank()) {
                val target = if (canAdjust && actualTarget != null) round2(actualTarget) else null
                onSave(builtAccount(), target, builtCycle())
            }
        }, Modifier.fillMaxWidth())
    }
}

/** Wallet cards for your accounts, a Splits view for people, and trips with their own debts. */
@Composable
fun AccountsScreen(
    vm: MainViewModel, onTransfer: () -> Unit, onMsg: (String) -> Unit, modifier: Modifier = Modifier
) {
    var view by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.padding(24.dp, 4.dp, 24.dp, 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Chip("Wallet", view == 0) { view = 0 }
            Chip("Splits", view == 1) { view = 1 }
            Chip("Events", view == 2) { view = 2 }
        }
        when (view) {
            0 -> WalletView(vm, onTransfer, onMsg, Modifier.weight(1f))
            1 -> PeopleView(vm, Modifier.weight(1f))
            else -> TripsView(vm, Modifier.weight(1f))
        }
    }
}
