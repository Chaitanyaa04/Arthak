package com.arthak.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId

/**
 * Shared transaction cards: the Insights drill card, reused anywhere entries are listed.
 * A day card is one rounded silhouette (header + rows); a flat list uses standalone cards.
 */
internal val TXN_CARD_RADIUS = 12.dp

internal fun txnCardShape(slot: RowSlot): Shape = when (slot) {
    RowSlot.SINGLE -> RoundedCornerShape(TXN_CARD_RADIUS)
    RowSlot.FIRST -> RoundedCornerShape(topStart = TXN_CARD_RADIUS, topEnd = TXN_CARD_RADIUS)
    RowSlot.MIDDLE -> RectangleShape
    RowSlot.LAST -> RoundedCornerShape(bottomStart = TXN_CARD_RADIUS, bottomEnd = TXN_CARD_RADIUS)
}

/** OLED keeps the screen black, so the card paints the screen colour; other themes use the fill. */
@Composable
internal fun txnCardFill(): Color = if (L.dayCardFill.alpha == 0f) L.bg else L.dayCardFill

@Composable
internal fun txnDivider(): Color =
    if (L.dayCardBorder.alpha > 0f) L.dayCardBorder.copy(alpha = 0.09f)
    else L.border.copy(alpha = 0.7f)

/**
 * Draws only the outer silhouette of a segmented card: top corners on the first segment,
 * side rails on the middle, bottom corners on the last. The straight part of the rounded
 * rectangle is pushed outside the row and clipped, which turns one stroke into a clean
 * single outer edge without doubling at the joins.
 */
internal fun Modifier.txnCardOutline(slot: RowSlot, color: Color, radius: Dp = TXN_CARD_RADIUS): Modifier =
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
internal fun DayCardHeader(date: Long, net: Double, paren: Boolean, masked: Boolean = false) {
    val shape = txnCardShape(RowSlot.FIRST)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(txnCardFill())
            .txnCardOutline(RowSlot.FIRST, L.dayCardBorder, TXN_CARD_RADIUS)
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
            NetPill(net, paren, masked)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(txnDivider()))
    }
}

/** A quiet "Net ₹X" pill: colour says the sign, position says it belongs to the day. */
@Composable
internal fun NetPill(net: Double, paren: Boolean, masked: Boolean = false) {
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
            if (masked) "••••" else fmtMoney(net, paren), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

// ---------- formatting ----------

/** Shared title: note, then merchant, then the head; transfers and people keep their own titles. */
internal fun txnTitle(t: Txn, names: Map<Long, String>, people: Map<Long, String>): String = when (t.type) {
    "TRANSFER" -> "${names[t.accountId] ?: "Account"} → ${t.toAccountId?.let { names[it] } ?: "Account"}"
    "PERSON_OUT" -> "Lent to ${people[t.personId] ?: "someone"}"
    "PERSON_IN" -> "Received from ${people[t.personId] ?: "someone"}"
    "PERSON_ADJ" -> "${people[t.personId] ?: "Someone"} paid for you"
    else -> t.note.trim().ifBlank { t.merchant.trim() }.ifBlank { t.category }.ifBlank { "Entry" }
}

/** What one person's share of a row is on their History page. */
internal fun personShareFor(t: Txn, personId: Long): Double {
    val sp = if (t.type == "EXPENSE" && t.personId == 0L) parseSplit(t.items) else null
    return if (sp?.oneRow == true) sp.shares[personId] ?: 0.0 else t.owed
}

/**
 * Shared rich subtitle. Order: head (unless special title), account, merchant, route,
 * trip, item count, split/owes details, tag, refund/excluded, and the date only when the
 * list has no day header. Segments already carried by the title are dropped.
 */
internal fun txnCardSubtitle(
    t: Txn,
    names: Map<Long, String>,
    people: Map<Long, String>,
    tripNames: Map<Long, String> = emptyMap(),
    includeDate: Boolean = false,
    includeAccount: Boolean = true,
    personId: Long? = null,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    maskAmounts: Boolean = false
): String {
    val title = txnTitle(t, names, people)
    val isTransfer = t.type == "TRANSFER"
    val isPersonType = t.type.startsWith("PERSON")
    val out = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    fun money(v: Double): String = if (maskAmounts) "••••" else inr(v)

    fun add(segment: String?) {
        val value = segment?.trim().orEmpty()
        if (value.isEmpty()) return
        val key = value.lowercase()
        if (!seen.add(key)) return
        if (title.contains(value, ignoreCase = true)) return
        out += value
    }

    if (!isTransfer && !isPersonType) add(t.category)
    if (includeAccount && t.accountId != 0L) add(names[t.accountId])
    if ((isPersonType || isTransfer) && t.note.isNotBlank()) add(t.note)
    if (!isTransfer && !isPersonType) add(t.merchant)

    val route = listOf(t.routeFrom.trim(), t.routeTo.trim())
        .filter { it.isNotEmpty() }.joinToString(" → ")
    if (route.isNotBlank()) add(route)

    tripNames[t.tripId]?.takeIf { it.isNotBlank() }?.let { add("event: $it") }

    val items = itemCount(t.items)
    if (items > 0) add(if (items == 1) "1 item" else "$items items")

    val split = if (t.type == "EXPENSE" && t.personId == 0L) parseSplit(t.items) else null
    if (personId != null) {
        val share = personShareFor(t, personId)
        val detail = when {
            t.type == "EXPENSE" && split?.oneRow == true && split?.noteOnly == true ->
                "note only (${money(t.amount)}) · no dues"
            t.type == "EXPENSE" && split?.oneRow == true ->
                "bill ${money(t.amount)} · share ${money(share)}"
            t.type == "EXPENSE" && splitGroupId(t.items) != 0L -> "share ${money(t.amount)}"
            t.type == "EXPENSE" && t.owed >= t.amount - 0.005 && t.owed > 0 -> "you covered ${money(t.amount)}"
            t.type == "EXPENSE" && t.owed > 0 -> "bill ${money(t.amount)} split"
            t.type == "EXPENSE" -> "note only (${money(t.amount)})"
            t.type == "INCOME" -> "income received · no dues"
            else -> ""
        }
        if (detail.isNotBlank()) add(detail)
    } else {
        val splitWith = split?.shares?.keys
            ?.mapNotNull { people[it]?.takeIf { name -> name.isNotBlank() } }
            ?.joinToString(", ")
            .orEmpty()
        if (splitWith.isNotBlank()) {
            if (split?.noteOnly == true) add("note only with $splitWith · no dues")
            else add("split with $splitWith · you pay ${money(t.myAmount)}")
        }
        val who = people[t.personId]?.takeIf { it.isNotBlank() }
        if (who != null && !isPersonType) {
            when {
                splitGroupId(t.items) != 0L -> add("split with $who · ${money(t.owed)}")
                t.owed >= t.amount - 0.005 && t.owed > 0 -> add("$who owes all")
                t.owed > 0 -> add("split with $who")
                else -> add("with $who")
            }
        }
    }

    if (t.tag.isNotBlank()) add("#${t.tag.trim()}")
    if (t.isRefund) add("Refund")
    if (t.excludeFromBudget) add(if (t.category == "Adjustment") "Adjustment" else "excluded")
    if (includeDate) add(shortDayWithWeekday(t.date, now, zone))
    return out.joinToString(" · ")
}

/** Signed amount shown on the right of a shared card. */
internal fun txnAmountText(t: Txn, parenNeg: Boolean = false): String = when (t.type) {
    "INCOME", "PERSON_IN" -> "+" + fmtMoney(t.amount)
    "EXPENSE" -> fmtMoney(-t.myAmount, parenNeg)
    "PERSON_OUT" -> fmtMoney(-t.amount, parenNeg)
    else -> fmtMoney(t.amount)
}

@Composable
internal fun txnAmountColor(t: Txn): Color = when (t.type) {
    "INCOME", "PERSON_IN" -> L.green
    "EXPENSE", "PERSON_OUT" -> L.red
    else -> L.muted
}

@Composable
internal fun TxnHeadIcon(t: Txn, people: Map<Long, String>, size: Dp = 36.dp) {
    when {
        t.type == "TRANSFER" -> HeadTile("Transfer", size, stored = "swap")
        t.type.startsWith("PERSON") -> HeadTile(people[t.personId] ?: "People", size, stored = "person")
        else -> HeadTile(
            t.category, size,
            kind = if (t.type == "INCOME") "INCOME" else "EXPENSE"
        )
    }
}

// ---------- cards ----------

/** One shared card row. The caller owns padding, grouping and any swipe wrapper. */
@Composable
internal fun TxnCardRow(
    t: Txn,
    names: Map<Long, String>,
    people: Map<Long, String>,
    slot: RowSlot,
    modifier: Modifier = Modifier,
    tripNames: Map<Long, String> = emptyMap(),
    includeDate: Boolean = false,
    includeAccount: Boolean = true,
    personId: Long? = null,
    title: String? = null,
    subtitle: String? = null,
    amountText: String? = null,
    amountColor: Color? = null,
    maskAmounts: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val shape = txnCardShape(slot)
    val titleText = title ?: txnTitle(t, names, people)
    val subText = subtitle ?: txnCardSubtitle(
        t, names, people, tripNames, includeDate, includeAccount, personId,
        maskAmounts = maskAmounts
    )
    val signed = amountText ?: txnAmountText(t, LocalNegParen.current)
    val color = amountColor ?: txnAmountColor(t)
    Column(
        modifier.fillMaxWidth().clip(shape).background(txnCardFill())
            .txnCardOutline(slot, L.dayCardBorder, TXN_CARD_RADIUS)
            .then(if (onClick != null) Modifier.tactile(pressedScale = 0.995f, onClick = onClick) else Modifier)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TxnHeadIcon(t, people, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    titleText, color = L.text, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (subText.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subText, color = L.muted, fontSize = 11.sp, lineHeight = 14.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Num(signed, size = 14.sp, color = color)
        }
        if (slot != RowSlot.LAST) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(txnDivider()))
        }
    }
}

/** Shared card plus optional swipe action (hide from Insights, delete in the ledger). */
@Composable
internal fun TxnCardItem(
    t: Txn,
    names: Map<Long, String>,
    people: Map<Long, String>,
    slot: RowSlot,
    modifier: Modifier = Modifier,
    tripNames: Map<Long, String> = emptyMap(),
    includeDate: Boolean = false,
    includeAccount: Boolean = true,
    personId: Long? = null,
    amountText: String? = null,
    amountColor: Color? = null,
    maskAmounts: Boolean = false,
    onClick: (() -> Unit)? = null,
    swipeEnabled: Boolean = false,
    swipeLabel: String = "",
    onSwipe: () -> Unit = {},
    swipeBackground: (@Composable () -> Unit)? = null
) {
    val row: @Composable () -> Unit = {
        TxnCardRow(
            t, names, people, slot, modifier, tripNames, includeDate, includeAccount,
            personId, amountText = amountText, amountColor = amountColor,
            maskAmounts = maskAmounts, onClick = onClick
        )
    }
    if (swipeEnabled && swipeBackground != null) {
        SwipeActionBox(
            actionLabel = swipeLabel,
            onAction = onSwipe,
            modifier = Modifier.fillMaxWidth().clip(txnCardShape(slot)),
            background = swipeBackground
        ) { row() }
    } else {
        row()
    }
}

/**
 * Swipe toward the start to reveal one full-height action. Releasing past the shared
 * threshold runs the action and springs the row back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeActionBox(
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    background: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { it == SwipeToDismissBoxValue.Settled || it == SwipeToDismissBoxValue.EndToStart }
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
            onAction()
            state.reset()
        }
    }
    Box(modifier) {
        SwipeToDismissBox(
            state = state,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true,
            backgroundContent = { background() },
            modifier = Modifier.semantics {
                customActions = listOf(
                    CustomAccessibilityAction(actionLabel) {
                        onAction()
                        true
                    }
                )
            }
        ) { content() }
    }
}

@Composable
internal fun HideSwipeBackground(hidden: Boolean) {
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
}

@Composable
internal fun DeleteSwipeBackground() {
    Box(
        Modifier.fillMaxSize().background(L.red.copy(alpha = 0.15f)).padding(end = 24.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Cap("Delete", color = L.red)
    }
}

/** Insights-style grouped day row with a swipe-to-hide action. */
@Composable
internal fun TxnDayRow(
    t: Txn,
    names: Map<Long, String>,
    people: Map<Long, String>,
    slot: RowSlot,
    tripNames: Map<Long, String> = emptyMap(),
    hidden: Boolean = false,
    onOpen: () -> Unit,
    onHide: (() -> Unit)? = null,
    onUnhide: () -> Unit = {}
) {
    val hideBackground: (@Composable () -> Unit)? =
        if (onHide != null) { { HideSwipeBackground(hidden) } } else null
    TxnCardItem(
        t = t, names = names, people = people, slot = slot, tripNames = tripNames,
        onClick = onOpen,
        swipeEnabled = onHide != null,
        swipeLabel = swipeActionLabel(hidden),
        onSwipe = { if (hidden) onUnhide() else onHide?.invoke() },
        swipeBackground = hideBackground
    )
}
