package com.arthak.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// ------------------------------------------------------------------ itemised bills
data class LineItem(val name: String = "", val price: String = "")
/** sign: -1 = discount, +1 = extra charge (tax, delivery…). amount may be "10%" for discounts. */
data class Adj(val label: String = "", val amount: String = "", val sign: Int = -1)

/** Three clear choices: no one involved, memory only, or real dues. */
enum class ForMode { ME, NOTE, OWES }

/** A calm summary of who this expense is for. Selection is colour and shape, never a tick. */
@Composable
private fun ForSummaryRow(
    people: List<Person>, selected: Set<Long>, groups: List<OccasionGroup>, groupFilter: Long,
    trips: List<Trip>, tripId: Long, yourShare: Double, noteOnly: Boolean, onClick: () -> Unit
) {
    val names = people.filter { it.id in selected }.map { it.name }
    val title = when {
        names.isEmpty() -> "Just me"
        names.size == 1 -> names.first()
        else -> "${names.first()} +${names.size - 1}"
    }
    val context = buildList {
        if (groupFilter != 0L) add(groups.firstOrNull { it.id == groupFilter }?.name ?: "Group")
        if (tripId != 0L) add("Event · " + (trips.firstOrNull { it.id == tripId }?.name ?: "Linked"))
        if (selected.isNotEmpty()) add(if (noteOnly) "Note only · no dues" else "You pay ${inr(yourShare.coerceAtLeast(0.0))}")
    }.joinToString(" · ").ifBlank { "Tap to split with someone" }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).tactile(onClick)
            .background(L.bg).border(1.dp, if (selected.isEmpty()) L.border else L.accent.copy(alpha = 0.55f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(L.surface)
                .border(1.dp, if (selected.isEmpty()) L.border else L.accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            val first = people.firstOrNull { it.id in selected }
            if (first != null) Avatar(first.name, first.photoUri, 32)
            else Icon(Icons.Rounded.Person, null, tint = L.muted, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = L.text, fontSize = 15.sp, maxLines = 1)
            Text(context, color = L.muted, fontSize = 12.sp, maxLines = 1)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ForPersonRow(
    name: String, photo: String, share: Double, selected: Boolean, noteOnly: Boolean, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick)
            .background(if (selected) L.accent.copy(alpha = 0.12f) else L.bg)
            .border(1.dp, if (selected) L.accent.copy(alpha = 0.55f) else L.border, shape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(name, photo, 34)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = L.text, fontSize = 15.sp, maxLines = 1)
            Text(
                if (!selected) "Tap to include" else if (noteOnly) "Note only · no dues" else "Owes ${inr(share)}",
                color = if (selected) L.accent else L.muted, fontSize = 12.sp, maxLines = 1
            )
        }
        Box(
            Modifier.size(32.dp).clip(CircleShape)
                .background(if (selected) L.accent else L.surface)
                .border(1.dp, if (selected) L.accent else L.border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(if (selected) "−" else "+", color = if (selected) L.onAccent else L.text, fontSize = 17.sp)
        }
    }
}

/** A calm summary of who is behind an income entry. It never implies a due. */
@Composable
private fun IncomeSummaryRow(
    people: List<Person>, selected: Set<Long>, payer: Long,
    settle: Boolean, due: Double, youOwe: Boolean, onClick: () -> Unit
) {
    val chosen = people.filter { it.id in selected }
    val title = when {
        chosen.isEmpty() -> "From person"
        chosen.size == 1 -> chosen.first().name
        else -> "${chosen.first().name} +${chosen.size - 1}"
    }
    val payerName = chosen.firstOrNull { it.id == payer }?.name ?: chosen.firstOrNull()?.name.orEmpty()
    val context = when {
        chosen.isEmpty() -> "Optional · tap to add who paid"
        !settle -> "$payerName paid · no dues"
        due > 0.004 -> "Repayment · settles ${inr(due)}"
        youOwe -> "You owe them · use People → Lend"
        else -> "Repayment · leaves them in credit"
    }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).tactile(onClick)
            .background(L.bg)
            .border(1.dp, if (chosen.isEmpty()) L.border else L.accent.copy(alpha = 0.55f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(L.surface)
                .border(1.dp, if (chosen.isEmpty()) L.border else L.accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            val first = chosen.firstOrNull()
            if (first != null) Avatar(first.name, first.photoUri, 32)
            else Icon(Icons.Rounded.Person, null, tint = L.muted, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = L.text, fontSize = 15.sp, maxLines = 1)
            Text(context, color = L.muted, fontSize = 12.sp, maxLines = 1)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun IncomePersonRow(
    name: String, photo: String, selected: Boolean, paid: Boolean, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick)
            .background(if (selected) L.accent.copy(alpha = 0.12f) else L.bg)
            .border(1.dp, if (selected) L.accent.copy(alpha = 0.55f) else L.border, shape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(name, photo, 34)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = L.text, fontSize = 15.sp, maxLines = 1)
            Text(
                if (paid) "Paid for the others" else if (selected) "Included · no dues" else "Tap to include",
                color = if (selected) L.accent else L.muted, fontSize = 12.sp, maxLines = 1
            )
        }
        Box(
            Modifier.size(32.dp).clip(CircleShape)
                .background(if (selected) L.accent else L.surface)
                .border(1.dp, if (selected) L.accent else L.border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(if (selected) "−" else "+", color = if (selected) L.onAccent else L.text, fontSize = 17.sp)
        }
    }
}

/**
 * One people directory for income too. Nobody owes anything from this sheet; if two people are
 * involved, the payer is marked so the receipt is attributed once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IncomePeopleSheet(
    people: List<Person>, selected: Set<Long>, payer: Long,
    onToggle: (Long) -> Unit, onPayer: (Long) -> Unit,
    onAddPerson: () -> Unit, onDone: () -> Unit, onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border)) }
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("From person", color = L.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text("Optional. No dues are created.", color = L.muted, fontSize = 12.sp)
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Close", tint = L.muted) }
                }
                if (people.isEmpty()) Text("No people yet. Add someone below.", color = L.muted, fontSize = 13.sp)
                people.forEach { p ->
                    val isSel = p.id in selected
                    IncomePersonRow(
                        name = p.name, photo = p.photoUri, selected = isSel,
                        paid = isSel && selected.size > 1 && p.id == payer,
                        onClick = { onToggle(p.id) }
                    )
                }
                if (selected.size > 1) {
                    Cap("Who paid", color = L.text)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        people.filter { it.id in selected }.forEach { p -> Chip(p.name, p.id == payer) { onPayer(p.id) } }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onAddPerson).padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) { Text("+ Add person", color = L.text, fontSize = 14.sp) }
            }
            Spacer(Modifier.height(12.dp))
            MonoButton("Done", onDone, Modifier.fillMaxWidth())
        }
    }
}

/** A focused chooser: one decision at a time, big targets, no ticks, thumb-friendly actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForSheet(
    people: List<Person>, groups: List<OccasionGroup>, groupMembers: List<GroupMember>, trips: List<Trip>,
    selected: Set<Long>, mode: ForMode, groupFilter: Long, tripId: Long, total: Double, yourShare: Double,
    shareOf: (Long) -> Double,
    onToggle: (Long) -> Unit, onJustMe: () -> Unit, onNoteOnly: () -> Unit, onWithPeople: () -> Unit,
    onGroup: (Long) -> Unit, onTrip: (Long) -> Unit, onAddPerson: () -> Unit, onDismiss: () -> Unit
) {
    val shownPeople = if (groupFilter == 0L) people else
        (people.filter { p -> groupMembers.any { m -> m.groupId == groupFilter && m.personId == p.id } }
            + people.filter { it.id in selected }).distinctBy { it.id }
    val justMe = mode == ForMode.ME
    val noteOnly = mode == ForMode.NOTE
    val owes = mode == ForMode.OWES
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border)) }
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Cap("Split & people", color = L.accent)
                        Text("Who's involved?", color = L.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(L.bg).border(1.dp, L.border, CircleShape)
                            .clickable(onClick = onDismiss), contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Close, "Close", tint = L.text, modifier = Modifier.size(18.dp)) }
                }

                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(L.bg)
                        .border(1.dp, L.border, RoundedCornerShape(13.dp)).padding(4.dp)
                ) {
                    listOf(
                        Triple("Just me", justMe, onJustMe),
                        Triple("Note only", noteOnly, onNoteOnly),
                        Triple("With people", owes, onWithPeople)
                    ).forEach { (label, active, action) ->
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (active) L.accent else Color.Transparent)
                                .clickable { action() }.padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(label, color = if (active) L.onAccent else L.text, fontSize = 12.sp, maxLines = 1) }
                    }
                }

                if (selected.isNotEmpty()) Num(
                    if (noteOnly) "Bill ${inr(total)} · note only, nobody owes you"
                    else "Bill ${inr(total)} · you pay ${inr(yourShare.coerceAtLeast(0.0))}",
                    size = 13.sp, color = L.muted
                )
                if (owes && selected.isEmpty()) Text("Pick at least one person, or use Just me / Note only.", color = L.muted, fontSize = 12.sp)

                if (groups.isNotEmpty() || trips.isNotEmpty()) {
                    Cap("Filter people · link event", color = L.muted)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Chip("Everyone", groupFilter == 0L && tripId == 0L) { onGroup(0L); onTrip(0L) }
                        groups.forEach { g ->
                            Chip(g.name, groupFilter == g.id) {
                                onGroup(if (groupFilter == g.id) 0L else g.id)
                            }
                        }
                        trips.forEach { t ->
                            Chip("Event · ${t.name}", tripId == t.id) {
                                onTrip(if (tripId == t.id) 0L else t.id)
                            }
                        }
                    }
                    Text("Groups narrow this list. Events tag the entry; they don't split it.", color = L.muted, fontSize = 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (shownPeople.isEmpty()) Text(
                        if (people.isEmpty()) "Add someone to split a bill with." else "No one in this group yet.",
                        color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp)
                    )
                    shownPeople.forEach { p ->
                        ForPersonRow(
                            name = p.name, photo = p.photoUri, share = shareOf(p.id),
                            selected = p.id in selected, noteOnly = noteOnly, onClick = { onToggle(p.id) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(L.bg)
                        .border(1.dp, L.border, RoundedCornerShape(13.dp))
                        .clickable(onClick = onAddPerson).padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) { Text("+ Add person", color = L.text, fontSize = 14.sp) }
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(L.accent)
                        .clickable(onClick = onDismiss).padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when {
                            justMe -> "Done"
                            selected.isEmpty() -> if (owes) "Select people" else "Done · just me"
                            noteOnly -> "Done · note ${selected.size}"
                            else -> "Done · ${selected.size}"
                        },
                        color = L.onAccent, fontSize = 14.sp
                    )
                }
            }
        }
    }
}

fun adjValue(a: Adj, subtotal: Double): Double {
    val t = a.amount.trim()
    val v = if (t.endsWith("%")) subtotal * (t.dropLast(1).toDoubleOrNull() ?: 0.0) / 100.0 else t.toDoubleOrNull() ?: 0.0
    return a.sign * v
}

fun itemsJson(items: List<LineItem>, adjs: List<Adj>, subtotal: Double, split: SplitInfo? = null): String {
    val ia = JSONArray()
    items.filter { it.name.isNotBlank() || (it.price.toDoubleOrNull() ?: 0.0) > 0 }
        .forEach { ia.put(JSONArray().put(it.name.trim()).put(it.price.toDoubleOrNull() ?: 0.0)) }
    val aa = JSONArray()
    adjs.forEach { val v = adjValue(it, subtotal); if (v != 0.0) aa.put(JSONArray().put(it.label.trim()).put(v)) }
    val bill = if (ia.length() == 0) "" else JSONObject().put("i", ia).put("a", aa).toString()
    return attachSplit(bill, split)
}

fun parseItems(json: String): Pair<List<LineItem>, List<Adj>> = try {
    val o = JSONObject(json)
    val i = o.getJSONArray("i"); val a = o.getJSONArray("a")
    (0 until i.length()).map { i.getJSONArray(it) }.map { LineItem(it.getString(0), fmtAmt(it.getDouble(1))) } to
        (0 until a.length()).map { a.getJSONArray(it) }.map { Adj(it.getString(0), fmtAmt(kotlin.math.abs(it.getDouble(1))), if (it.getDouble(1) < 0) -1 else 1) }
} catch (e: Exception) { emptyList<LineItem>() to emptyList<Adj>() }

fun itemCount(json: String): Int = if (json.isBlank()) 0 else parseItems(json).first.size

fun cleanAmount(s: String): String {
    var dot = false
    val sb = StringBuilder()
    for (ch in s) if (ch.isDigit()) sb.append(ch) else if (ch == '.' && !dot) { dot = true; sb.append(ch) }
    val t = sb.toString(); val i = t.indexOf('.')
    return if (i >= 0 && t.length - i > 3) t.substring(0, i + 3) else t
}

@Composable
private fun Quiet(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    kb: KeyboardType = KeyboardType.Text, right: Boolean = false, size: Int = 15
) {
    BasicTextField(
        value, onChange, singleLine = true,
        textStyle = TextStyle(color = L.text, fontSize = size.sp, fontFeatureSettings = "tnum", textAlign = if (right) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start),
        cursorBrush = SolidColor(L.text),
        keyboardOptions = KeyboardOptions(keyboardType = kb, imeAction = ImeAction.Next),
        modifier = modifier,
        decorationBox = { inner ->
            Box(contentAlignment = if (right) Alignment.CenterEnd else Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = L.muted.copy(alpha = 0.6f), fontSize = size.sp)
                inner()
            }
        }
    )
}

/** One calm row that opens a focused picker, matching the merchant and For rows. */
@Composable
private fun EntryChoiceRow(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).tactile(onClick).background(L.bg)
        .border(1.dp, L.border, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Cap(label, color = L.muted)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, color = if (value == "Add a tag" || value == "Select") L.muted else L.text,
                fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = L.muted, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountPickerSheet(
    title: String, accounts: List<Account>, selectedId: Long,
    onPick: (Long) -> Unit, onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp)) {
            Cap(title, color = L.text)
            Spacer(Modifier.height(8.dp))
            accounts.forEach { a ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).tactile { onPick(a.id) }
                        .background(if (a.id == selectedId) L.accent.copy(alpha = 0.14f) else L.bg)
                        .border(1.dp, if (a.id == selectedId) L.accent.copy(alpha = 0.6f) else L.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeadTile(a.name, 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, color = L.text, fontSize = 15.sp, maxLines = 1)
                        Cap(if (a.type == "CARD") "Credit card" else a.type.lowercase().replaceFirstChar { it.uppercase() }, color = L.muted)
                    }
                    if (a.id == selectedId) Cap("Selected", color = L.accent)
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagPickerSheet(
    tags: List<String>, current: String, onPick: (String) -> Unit, onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf("") }
    val shown = tags.filter { it.contains(q.trim(), true) }.take(40)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Cap("Tag", Modifier.weight(1f), color = L.text)
                if (!searchOpen) CompactSearch(q, { q = it }, "Search tags", false, { searchOpen = true })
            }
            if (searchOpen) {
                Spacer(Modifier.height(8.dp))
                CompactSearch(q, { q = it }, "Search tags", true, { searchOpen = it })
            }
            if (shown.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.forEach { t -> Chip("#$t", t == current) { onPick(t) } }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("New tag", custom, { custom = it.replace("#", "") }) }
                MonoButton("Use", { onPick(custom.trim().replace("#", "")) })
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** A bill breakdown: items first, then discounts/charges, then a live total. */
@Composable
private fun Receipt(items: MutableList<LineItem>, adjs: MutableList<Adj>, subtotal: Double, total: Double) {
    val shape = RoundedCornerShape(18.dp)
    var showAdj by remember { mutableStateOf(false) }
    val activeAdjs = adjs.map { it to adjValue(it, subtotal) }.filter { it.second != 0.0 }
    val adjTotal = activeAdjs.sumOf { it.second }
    Column(Modifier.fillMaxWidth().clip(shape).background(L.bg).border(1.dp, L.border, shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Receipt, null, tint = L.muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Cap("Bill breakdown", color = L.text)
            Spacer(Modifier.weight(1f))
            InfoTip("Add what you bought, then any discount or extra charge. The total fills the amount above.")
            Spacer(Modifier.width(8.dp))
            Icon(
                if (showAdj) Icons.Rounded.ExpandLess else Icons.Rounded.MoreVert,
                contentDescription = if (showAdj) "Hide discounts and charges" else "Show discounts and charges",
                tint = L.muted,
                modifier = Modifier.size(18.dp).clickable { showAdj = !showAdj }
            )
        }
        Spacer(Modifier.height(12.dp))
        Cap("Items", color = L.muted)
        Spacer(Modifier.height(2.dp))
        items.forEachIndexed { i, it ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(L.surface), contentAlignment = Alignment.Center) {
                    Num("${i + 1}", size = 12.sp, color = L.muted)
                }
                Spacer(Modifier.width(10.dp))
                Quiet(it.name, { v -> items[i] = it.copy(name = v) }, "Item name", Modifier.weight(1f))
                Quiet(it.price, { v -> items[i] = it.copy(price = cleanAmount(v)) }, "0.00", Modifier.width(84.dp), KeyboardType.Decimal, right = true)
                Icon(Icons.Rounded.Close, "Remove item", tint = L.muted, modifier = Modifier.padding(start = 10.dp).size(18.dp).clickable { if (items.size > 1) items.removeAt(i) else items[0] = LineItem() })
            }
            Hairline()
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("+ Add item", false) { items.add(LineItem()) }
        }
        if (!showAdj && activeAdjs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${activeAdjs.size} adjustment${if (activeAdjs.size == 1) "" else "s"} hidden · ${inrS(adjTotal)}",
                color = L.muted, fontSize = 12.sp, maxLines = 1
            )
        }
        if (showAdj) {
            if (adjs.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Cap("Adjustments", color = L.muted)
                Spacer(Modifier.height(2.dp))
            }
            adjs.forEachIndexed { i, a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (a.sign < 0) "−" else "+", color = if (a.sign < 0) L.green else L.muted, fontSize = 15.sp)
                    Spacer(Modifier.width(10.dp))
                    Quiet(a.label, { v -> adjs[i] = a.copy(label = v) }, if (a.sign < 0) "Discount" else "Charge", Modifier.weight(1f))
                    Quiet(a.amount, { v -> adjs[i] = a.copy(amount = v.filter { c -> c.isDigit() || c == '.' || c == '%' }.take(9)) }, if (a.sign < 0) "₹ or 10%" else "0.00", Modifier.width(96.dp), right = true)
                    Icon(Icons.Rounded.Close, "Remove adjustment", tint = L.muted, modifier = Modifier.padding(start = 10.dp).size(18.dp).clickable { adjs.removeAt(i) })
                }
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("+ Discount", false) { adjs.add(Adj("Discount", "", -1)) }
                Chip("+ Charge", false) { adjs.add(Adj("Charge", "", 1)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Hairline()
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Subtotal", color = L.muted, fontSize = 13.sp); Num(inr(subtotal), size = 13.sp, color = L.muted)
        }
        if (showAdj) adjs.forEach { a ->
            val v = adjValue(a, subtotal)
            if (v != 0.0) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(a.label.ifBlank { if (a.sign < 0) "Discount" else "Charge" }, color = L.muted, fontSize = 13.sp)
                Num((if (v < 0) "−" else "+") + inr(v), size = 13.sp, color = if (v < 0) L.green else L.muted)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Total", color = L.text, fontSize = 15.sp)
            Num(inr(total), size = 18.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditTransactionSheet(
    d: Draft, accounts: List<Account>, heads: List<Category>, usage: Map<String, Int>,
    recents: List<Txn>, merchantNames: List<String>, allTags: List<String>, lookup: (String) -> Txn?,
    layouts: Map<String, EntryLayout> = EntryForm.decodeAll(null),
    people: List<Person>, personBalances: Map<Long, Double> = emptyMap(),
    groups: List<OccasionGroup>, groupMembers: List<GroupMember>, trips: List<Trip>,
    lastTrip: () -> Txn?, places: () -> List<String>, routes: () -> List<Pair<String, String>>,
    onAddPerson: (String, (Long) -> Unit) -> Unit,
    onAddHead: (String, String, String) -> Unit, onDelete: (Txn) -> Unit, onDismiss: () -> Unit, onSave: (List<Txn>, String, Boolean) -> Unit,
    cardBills: Map<Long, CardCycleMath.Bill> = emptyMap(), hideBalances: Boolean = false
) {
    val isNew = d.id == 0L
    // The draft is remembered through rotation and process death, so scrolling or a rebuild
    // never wipes what has already been typed.
    var type by rememberSaveable(d.id) { mutableStateOf(d.type) }
    // Each entry view has its own saved layout; switching tabs switches the form immediately.
    val layout = layouts[type] ?: EntryForm.defaultFor(type)
    var amount by rememberSaveable(d.id) { mutableStateOf(d.amount) }
    var merchant by rememberSaveable(d.id) { mutableStateOf(d.merchant) }
    var note by rememberSaveable(d.id) { mutableStateOf(d.note) }
    var date by rememberSaveable(d.id) { mutableLongStateOf(d.date) }
    var category by rememberSaveable(d.id) { mutableStateOf(d.category) }
    var accId by rememberSaveable(d.id) { mutableLongStateOf(d.accountId) }
    var toId by rememberSaveable(d.id) { mutableLongStateOf(d.toAccountId) }
    var tag by rememberSaveable(d.id) { mutableStateOf(d.tag) }
    var exclude by rememberSaveable(d.id) { mutableStateOf(d.exclude) }
    var isRefund by rememberSaveable(d.id) { mutableStateOf(d.isRefund) }
    var commitmentOptOut by rememberSaveable(d.id) { mutableStateOf(d.commitmentOptOut) }
    var repeat by rememberSaveable(d.id) { mutableStateOf(d.repeat) }
    var routeFrom by rememberSaveable(d.id) { mutableStateOf(d.routeFrom) }
    var routeTo by rememberSaveable(d.id) { mutableStateOf(d.routeTo) }
    var editingTo by rememberSaveable(d.id) { mutableStateOf(false) }
    val livePeople = people.map { it.id }.toSet()
    // Old zero-owed person rows were "note only" entries; keep that meaning when they are edited.
    val legacyNoteOnly = d.type == "EXPENSE" && d.personId != 0L && d.owed <= 0.0 && parseSplit(d.items) == null
    val initialShares = d.splitShares.ifEmpty {
        // Income names people in its own picker; it must not seed the expense split fields.
        if (d.type != "INCOME" && d.personId != 0L && d.personId in livePeople)
            mapOf(d.personId to d.owed.coerceAtLeast(0.0)) else emptyMap()
    }.filterKeys { it == 0L || it in livePeople }   // removed people never come back from old metadata
    var peopleSel by remember { mutableStateOf(initialShares.keys.filter { it != 0L }.toSet()) }
    var shares by remember { mutableStateOf(initialShares.mapValues { fmtAmt(it.value) }) }
    var forMode by remember {
        mutableStateOf(
            when {
                peopleSel.isEmpty() -> ForMode.ME
                d.splitNoteOnly || legacyNoteOnly -> ForMode.NOTE
                else -> ForMode.OWES
            }
        )
    }
    val noteOnly = forMode == ForMode.NOTE
    // Income names the people behind the money too; this selection never creates a due.
    val initialIncome = remember(d.id) {
        (incomePeople(d.items) + listOfNotNull(d.personId.takeIf { d.type == "INCOME" && it != 0L }))
            .filter { it in livePeople }.distinct()
    }
    var incomePeopleSel by remember { mutableStateOf(initialIncome.toSet()) }
    var incomePayerId by remember { mutableLongStateOf(if (d.type == "INCOME") d.personId else 0L) }
    var incomeSettle by rememberSaveable(d.id) { mutableStateOf(false) }
    var showIncomePeople by remember { mutableStateOf(false) }
    var askIncomeKind by remember { mutableStateOf(false) }
    var incomeKindAnswered by remember { mutableStateOf(d.type == "INCOME" && initialIncome.isNotEmpty()) }
    val incomePayer = incomePayerId.takeIf { it in incomePeopleSel } ?: incomePeopleSel.firstOrNull() ?: 0L
    // Repayment may only credit people who owe you; someone you owe is never a target.
    val incomePlan = PeopleMath.repaymentPlan(incomePeopleSel, personBalances)
    var tripId by rememberSaveable(d.id) { mutableLongStateOf(d.tripId) }
    var addingPerson by remember { mutableStateOf(false) }
    val parsed = remember { if (d.items.isNotBlank()) parseItems(d.items) else emptyList<LineItem>() to emptyList<Adj>() }
    var itemized by remember { mutableStateOf(parsed.first.isNotEmpty()) }   // split-only JSON is not a bill
    val items = remember { mutableStateListOf<LineItem>().also { it.addAll(parsed.first.ifEmpty { listOf(LineItem(), LineItem()) }) } }
    val adjs = remember { mutableStateListOf<Adj>().also { it.addAll(parsed.second) } }
    var error by remember { mutableStateOf("") }
    var showDate by remember { mutableStateOf(false) }
    var showHeads by remember { mutableStateOf(false) }
    var showMerchants by remember { mutableStateOf(false) }
    var showFor by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var accountPicker by remember { mutableStateOf<String?>(null) }
    var showMore by rememberSaveable(d.id) { mutableStateOf(!isNew || d.type == "TRANSFER") }
    var groupFilter by remember { mutableLongStateOf(0L) }   // just narrows the people row; never saved as a head
    var catTouched by rememberSaveable(d.id) { mutableStateOf(!isNew || d.category.isNotBlank()) }   // a head picked first stays picked
    var accTouched by rememberSaveable(d.id) { mutableStateOf(!isNew || d.pendingId != 0L) }
    var confirmExit by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()

    // A close or a downward drag never silently throws work away: the sheet asks first.
    val initialPicked = remember(d.id) { initialShares.keys.filter { it != 0L }.toSet() }
    val dirty = if (isNew) {
        amount.isNotBlank() || merchant.isNotBlank() || note.isNotBlank() || category.isNotBlank() ||
            tag.isNotBlank() || routeFrom.isNotBlank() || routeTo.isNotBlank() || itemized ||
            peopleSel.isNotEmpty() || incomePeopleSel.isNotEmpty() || date != d.date ||
            adjs.any { it.label.isNotBlank() || it.amount.isNotBlank() }
    } else {
        type != d.type || amount != d.amount || merchant != d.merchant || note != d.note ||
            date != d.date || category != d.category || accId != d.accountId || toId != d.toAccountId ||
            tag != d.tag || exclude != d.exclude || isRefund != d.isRefund ||
            commitmentOptOut != d.commitmentOptOut || repeat != d.repeat || routeFrom != d.routeFrom ||
            routeTo != d.routeTo || peopleSel != initialPicked ||
            incomePeopleSel != initialIncome.toSet() || incomeSettle ||
            shares != initialShares.filterKeys { it != 0L }.mapValues { fmtAmt(it.value) }
    }

    // Keep an already-selected archived account visible while editing an old transaction,
    // so saving a note never silently moves money to a different account.
    val activeAccounts = accounts.filter { !it.archived || it.id == accId || it.id == toId }
    // A payment prompt puts the app's linked accounts at the top of the existing picker.
    val ctx = LocalContext.current
    val linkedAccounts = remember(d.fromPkg) {
        if (d.fromPkg.isBlank()) emptySet()
        else AppPrefs.get(ctx).appAccounts.value[d.fromPkg].orEmpty()
    }
    val pickerAccounts = remember(activeAccounts, linkedAccounts) {
        if (linkedAccounts.isEmpty()) activeAccounts
        else activeAccounts.sortedBy { if (it.id in linkedAccounts) 0 else 1 }
    }
    LaunchedEffect(activeAccounts) { if (accId == 0L && activeAccounts.isNotEmpty()) accId = activeAccounts.first().id }
    LaunchedEffect(Unit) {
        // No forced keyboard: the + flow opens calmly and the amount is tapped only when wanted.
        if (isNew && d.merchant.isNotBlank()) lookup(d.merchant)?.let { if (it.type == type) { category = it.category; if (tag.isBlank()) tag = it.tag } }
    }
    val kind = if (type == "INCOME") "INCOME" else "EXPENSE"
    val headNames = heads.filter { it.kind == kind }.map { it.name }
    val order = if (kind == "INCOME") DEFAULT_INCOME_CATEGORIES else DEFAULT_EXPENSE_CATEGORIES
    val baseQuick = remember(kind, heads, usage) {
        headNames.sortedWith(
            compareByDescending<String> { usage["$kind|$it"] ?: 0 }.thenBy { order.indexOf(it).let { i -> if (i < 0) 999 else i } }
        )
    }
    // Keep the chosen head visible among up to 15 scrollable heads, without losing the full tray.
    val stripHeads = if (category.isNotBlank() && category !in baseQuick.take(15)) {
        (listOf(category) + baseQuick.take(14)).distinct()
    } else baseQuick
    fun accLabel(a: Account) = if (a.archived) "${a.name} (archived)" else a.name
    val accOptions = activeAccounts.map { accLabel(it) to it.id }
    val accName = { id: Long -> activeAccounts.firstOrNull { it.id == id }?.let { a -> accLabel(a) } ?: "Select" }
    val iconKey = (LocalHeadIcons.current["$type|$category"] ?: LocalHeadIcons.current[category])
        ?.takeIf { it in HEAD_ICON_MAP } ?: guessIconKey(category)
    val showTrip = type == "EXPENSE" && iconKey in setOf("car", "bus", "flight")

    val subtotal = items.sumOf { it.price.toDoubleOrNull() ?: 0.0 }
    val itemTotal = round2(subtotal + adjs.sumOf { adjValue(it, subtotal) })
    val totalValue: Double? = if (itemized) itemTotal else amount.toDoubleOrNull()
    val baseTotal = totalValue ?: 0.0
    val equalShare = round2(baseTotal / (peopleSel.size + 1))
    // Equal shares are only a starting point; typed numbers are never overwritten.
    LaunchedEffect(peopleSel, totalValue) {
        if (peopleSel.isNotEmpty()) shares = peopleSel.associateWith { shares[it] ?: fmtAmt(equalShare) }
    }
    // A cleared field means zero; a missing field means "not chosen yet" and still gets the equal share.
    fun shareOf(id: Long): Double = shares[id]?.let { it.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0 } ?: equalShare
    // One expense row now holds the whole bill; shares below are only for memory and balances.
    val othersTotal = if (noteOnly) 0.0 else peopleSel.sumOf { round2(shareOf(it)) }
    val yourShare = round2(baseTotal - othersTotal)
    val splitError = if (!noteOnly && peopleSel.isNotEmpty() && yourShare < 0.0) "Shares add up to more than the bill." else ""
    // The ViewModel always supplies a collision-checked id; never derive one from the clock here.
    val groupId = d.splitGroupId
    val signColor = when (type) { "EXPENSE" -> L.red; "INCOME" -> L.green; else -> L.muted }
    val signText = when (type) { "EXPENSE" -> "−"; "INCOME" -> "+"; else -> "" }

    fun fill(t: Txn) {
        merchant = t.merchant; note = t.note; amount = fmtAmt(t.amount); category = t.category
        // A prompt keeps the account it remembered; recent fills only move normal entries.
        if (d.pendingId == 0L) { accId = t.accountId; accTouched = true }
        tag = t.tag; catTouched = true; exclude = t.excludeFromBudget; isRefund = t.isRefund; commitmentOptOut = t.commitmentOptOut; tripId = t.tripId
        val sp = parseSplit(t.items)
        val bill = parseItems(t.items)
        items.clear(); items.addAll(bill.first.ifEmpty { listOf(LineItem(), LineItem()) })
        adjs.clear(); adjs.addAll(bill.second)
        itemized = bill.first.isNotEmpty()
        val oldShares = (sp?.shares ?: if (t.type != "INCOME" && t.personId != 0L && t.personId in livePeople)
            mapOf(t.personId to t.owed.coerceAtLeast(0.0)) else emptyMap())
            .filterKeys { it == 0L || it in livePeople }
        peopleSel = oldShares.keys.filter { it != 0L }.toSet()
        shares = oldShares.mapValues { fmtAmt(it.value) }
        // Filling from an income row restores who was behind the money; no due is implied.
        if (t.type == "INCOME") {
            incomePeopleSel = (incomePeople(t.items) + listOfNotNull(t.personId.takeIf { it != 0L }))
                .filter { it in livePeople }.toSet()
            incomePayerId = t.personId
            incomeSettle = false
            incomeKindAnswered = incomePeopleSel.isNotEmpty()
        }
        forMode = when {
            peopleSel.isEmpty() -> ForMode.ME
            sp?.noteOnly == true || (sp == null && t.type == "EXPENSE" && t.personId != 0L && t.owed <= 0.0) -> ForMode.NOTE
            else -> ForMode.OWES
        }
    }
    fun onMerchant(s: String) {
        merchant = s
        if (isNew && s.isNotBlank()) lookup(s)?.let {
            if (it.type == type) {
                if (!catTouched) category = it.category
                if (!accTouched) accId = it.accountId
                if (tag.isBlank()) tag = it.tag
            }
        }
    }

    fun placement(key: String): EntryPlacement = EntryForm.placement(layout, key)

    // Each requested field is one self-contained block. The saved order/placement below
    // decides where it lands, so customising the form never duplicates field logic.
    val amountField: @Composable () -> Unit = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cap(if (itemized) "Bill total" else "Amount"); Spacer(Modifier.weight(1f))
                if (type == "EXPENSE") Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { itemized = !itemized }
                        .background(if (itemized) L.accent else L.bg)
                        .border(1.dp, L.border, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Receipt, null, tint = if (itemized) L.onAccent else L.text,
                        modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (itemized) "Breakdown" else "Break down",
                        color = if (itemized) L.onAccent else L.text, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(signText + "₹", color = signColor, fontSize = 38.sp, fontWeight = FontWeight.Light)
                if (itemized) Num(fmtAmt(itemTotal), size = 44.sp, weight = FontWeight.Light)
                else BasicTextField(
                    amount, { amount = cleanAmount(it) }, singleLine = true,
                    textStyle = TextStyle(color = L.text, fontSize = 44.sp,
                        fontWeight = FontWeight.Light, fontFeatureSettings = "tnum"),
                    cursorBrush = SolidColor(L.text),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box { if (amount.isEmpty()) Text("0", color = L.muted.copy(alpha = 0.5f),
                            fontSize = 44.sp, fontWeight = FontWeight.Light); inner() }
                    }
                )
            }
            if (itemized) {
                Spacer(Modifier.height(10.dp))
                Receipt(items, adjs, subtotal, itemTotal)
            }
            // A transfer into a credit card offers the bill amounts already derived from its
            // transactions, with one calm line saying what this payment will clear.
            val cardBill = if (type == "TRANSFER") cardBills[toId] else null
            if (cardBill != null && cardBill.hasCycle) {
                val typed = amount.toDoubleOrNull() ?: 0.0
                val full = cardBill.closedRemaining.takeIf { it > 0.005 }
                val total = cardBill.outstanding.takeIf { it > 0.005 }
                // Hide a minimum chip that would only repeat the full or total chip.
                val minimum = cardBill.nextDue?.minimumDue
                    ?.takeIf { it > 0.005 }
                    ?.takeIf { v -> full?.let { abs(v - it) > 0.005 } != false }
                    ?.takeIf { v -> total?.let { abs(v - it) > 0.005 } != false }
                val presets = listOfNotNull(full, minimum, total).map { fmtAmt(it) }.toSet()
                Spacer(Modifier.height(8.dp))
                Text(
                    if (hideBalances)
                        CardCycleMath.previewPayment(cardBill, typed).replace(Regex("₹[\\d,.]+"), "₹•••")
                    else CardCycleMath.previewPayment(cardBill, typed),
                    color = if (typed > 0.005) L.text else L.muted, fontSize = 12.sp, lineHeight = 17.sp
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (full != null) {
                        Chip(
                            if (hideBalances) "Full bill" else "Full bill · ${inrS(full)}",
                            amount == fmtAmt(full), tall = true
                        ) { amount = fmtAmt(full) }
                    }
                    if (minimum != null) {
                        Chip(
                            if (hideBalances) "Minimum due" else "Minimum due · ${inrS(minimum)}",
                            amount == fmtAmt(minimum), tall = true
                        ) { amount = fmtAmt(minimum) }
                    }
                    if (total != null && (full == null || abs(total - full) > 0.005)) {
                        Chip(
                            if (hideBalances) "Total outstanding" else "Total outstanding · ${inrS(total)}",
                            amount == fmtAmt(total), tall = true
                        ) { amount = fmtAmt(total) }
                    }
                    Chip("Custom", amount.isNotBlank() && amount !in presets, tall = true) { amount = "" }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Payments are transfers into ${accName(toId)}. The oldest bill clears first; overpaying leaves credit on the card.",
                    color = L.muted, fontSize = 11.sp, lineHeight = 16.sp
                )
            }
            Hairline()
            val chips = if (isNew) recents.filter { it.type == type }.take(6) else emptyList()
            if (chips.isNotEmpty() && amount.isEmpty() && !itemized) {
                Spacer(Modifier.height(10.dp))
                Cap("Recent", color = L.text)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEach { t ->
                        val n = itemCount(t.items)
                        Chip(t.note.ifBlank { t.merchant } + " · " + fmtAmt(t.amount) +
                            if (n > 0) " · $n items" else "", false) { fill(t) }
                    }
                }
            }
        }
    }

    val titleField: @Composable () -> Unit = {
        Field(
            "Title", note, { note = it },
            capitalization = if (isNew) KeyboardCapitalization.Words else KeyboardCapitalization.None
        )
    }

    val headField: @Composable () -> Unit = {
        if (type != "TRANSFER") {
            val detailShape = RoundedCornerShape(18.dp)
            Column(
                Modifier.fillMaxWidth().clip(detailShape).background(L.surface)
                    .border(1.dp, L.border, detailShape).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HeadTile(category.ifBlank { "Other" }, 38.dp,
                        stored = if (category.isBlank()) "other" else null,
                        emphasized = category.isNotBlank(), kind = kind)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        CapInfo("Head", "Each head has its own icon and colour. … opens every head.",
                            color = L.text, required = true)
                    }
                }
                HeadStrip(stripHeads, category,
                    onPick = { category = it; catTouched = true }, onMore = { showHeads = true },
                    kind = kind)
            }
        }
    }

    val merchantField: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CapInfo("Merchant", "Search past names or add a new one. Optional.", color = L.text)
            val ms = RoundedCornerShape(12.dp)
            Row(
                Modifier.fillMaxWidth().clip(ms).tactile { showMerchants = true }
                    .background(L.bg).border(1.dp, L.border, ms).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = L.muted,
                    modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(10.dp))
                Text(merchant.ifBlank { "Search or add merchant" },
                    color = if (merchant.isBlank()) L.muted else L.text,
                    fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1)
                if (merchant.isNotBlank()) Icon(Icons.Rounded.Close, "Clear merchant", tint = L.muted,
                    modifier = Modifier.size(18.dp).clickable { onMerchant("") })
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = L.muted,
                    modifier = Modifier.size(18.dp))
            }
        }
    }

    val accountField: @Composable () -> Unit = {
        if (type != "TRANSFER") EntryChoiceRow("Account", accName(accId)) { accountPicker = "ACCOUNT" }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EntryChoiceRow("From", accName(accId), Modifier.weight(1f)) { accountPicker = "FROM" }
            EntryChoiceRow("To", accName(toId), Modifier.weight(1f)) { accountPicker = "TO" }
        }
    }

    val forField: @Composable () -> Unit = {
        if (type == "EXPENSE") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val forHint = when (forMode) {
                    ForMode.ME -> "No one else is involved."
                    ForMode.NOTE -> "Remember who was there. No dues are created."
                    ForMode.OWES -> "Choose who shares this expense."
                }
                CapInfo("For", forHint, color = L.text)
                // The premium For panel is deliberately kept exactly as it was approved.
                ForSummaryRow(
                    people = people, selected = peopleSel, groups = groups,
                    groupFilter = groupFilter, trips = trips, tripId = tripId,
                    yourShare = yourShare, noteOnly = noteOnly, onClick = { showFor = true }
                )
                if (peopleSel.isNotEmpty() && noteOnly) {
                    CapInfo("Note only", "Attached for your memory only. Nobody owes you.", color = L.text)
                    Text(people.filter { it.id in peopleSel }.joinToString(", ") { it.name },
                        color = L.accent, fontSize = 14.sp)
                } else if (peopleSel.isNotEmpty()) {
                    CapInfo("Shares", "What each person owes. 0 is allowed. Your share is the rest.", color = L.text)
                    peopleSel.forEach { id ->
                        val p = people.firstOrNull { it.id == id }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(p?.name ?: "?", p?.photoUri ?: "", 26)
                            Spacer(Modifier.width(10.dp))
                            Text(p?.name ?: "Person", color = L.text, fontSize = 15.sp,
                                modifier = Modifier.weight(1f), maxLines = 1)
                            Quiet(shares[id] ?: fmtAmt(equalShare), { v ->
                                shares = shares + (id to cleanAmount(v))
                            }, "0", Modifier.width(96.dp), KeyboardType.Decimal, right = true)
                        }
                        Hairline()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Equal split", false) { shares = peopleSel.associateWith { fmtAmt(equalShare) } }
                        Num("You pay ${inr(yourShare.coerceAtLeast(0.0))}", size = 12.sp,
                            color = if (yourShare < -0.005) L.red else L.muted)
                    }
                    if (splitError.isNotBlank()) Text(splitError, color = L.red, fontSize = 12.sp)
                }
                if (showTrip) {
                    val last = remember { lastTrip() }
                    val usual = remember { routes() }
                    val known = remember { places() }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapInfo("Route", "Optional travel detail for transport heads.", color = L.text)
                        if (isNew && last != null && routeFrom.isBlank() && routeTo.isBlank()) {
                            Text("Last: ${last.routeFrom} → ${last.routeTo}", color = L.muted, fontSize = 12.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Chip("↩ Return trip", false) { routeFrom = last.routeTo; routeTo = last.routeFrom }
                                Chip("→ Continuing from ${last.routeTo}", false) { routeFrom = last.routeTo; editingTo = true }
                                Chip("Something new", false) { editingTo = false }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Field("From", routeFrom, { routeFrom = it; editingTo = false }, Modifier.weight(1f))
                            Field("To", routeTo, { routeTo = it; editingTo = true }, Modifier.weight(1f))
                        }
                        val typed = if (editingTo) routeTo else routeFrom
                        val sugg = known.filter { typed.isNotBlank() && it.contains(typed.trim(), true) &&
                            !it.equals(typed.trim(), true) }.take(5)
                        if (sugg.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            sugg.forEach { p -> Chip(p, false) { if (editingTo) routeTo = p else routeFrom = p } }
                        } else if (routeFrom.isBlank() && routeTo.isBlank() && usual.isNotEmpty()) {
                            Cap("Usual routes", color = L.text)
                            Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                usual.forEach { (a, b) -> Chip("$a → $b", false) { routeFrom = a; routeTo = b } }
                            }
                        }
                    }
                }
            }
        }
    }

    val incomeField: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CapInfo(
                "From person",
                "Optional. Names the people behind this income; it never creates a due.",
                color = L.text
            )
            IncomeSummaryRow(
                people = people, selected = incomePeopleSel, payer = incomePayer,
                settle = incomeSettle, due = incomePlan.duesTotal,
                youOwe = incomePlan.youOwe.isNotEmpty(),
                onClick = { showIncomePeople = true }
            )
            if (incomePeopleSel.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Repayment", incomeSettle) { incomeSettle = true }
                    Chip("Just income", !incomeSettle) { incomeSettle = false }
                }
                val owedNames = incomePlan.youOwe.joinToString(", ") { id ->
                    people.firstOrNull { it.id == id }?.name ?: "someone"
                }
                Text(
                    when {
                        !incomeSettle -> "Records money received. Balances stay unchanged."
                        incomePlan.dues.isNotEmpty() -> buildString {
                            append("Settles ${inr(incomePlan.duesTotal)} of open dues, one row per person.")
                            if (owedNames.isNotBlank()) append(" $owedNames left unchanged.")
                        }
                        incomePlan.youOwe.isNotEmpty() ->
                            "You owe $owedNames. A receipt adds to that debt, so use People → Lend to pay them."
                        else -> "No open dues; the money leaves them in credit."
                    },
                    color = if (incomeSettle && incomePlan.blocked && incomePlan.youOwe.isNotEmpty()) L.red else L.muted,
                    fontSize = 12.sp
                )
            }
        }
    }

    val tagField: @Composable () -> Unit = {
        if (type != "TRANSFER") EntryChoiceRow(
            "Tag", if (tag.isBlank()) "Add a tag" else "#$tag"
        ) { showTags = true }
    }

    val dateField: @Composable () -> Unit = {
        Column(Modifier.clickable { showDate = true }) {
            Cap("Date")
            Text(
                Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)),
                color = L.text, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
            )
            Hairline()
        }
    }

    val excludeField: @Composable () -> Unit = {
        if (type == "EXPENSE") {
            SwitchRow("Exclude from budget", exclude) { exclude = it }
            SwitchRow("Refund", isRefund) { isRefund = it }
            val budgetHead = heads.firstOrNull { it.kind == "EXPENSE" && it.name == category }
            if (budgetHead?.budgetRole == BudgetRole.COMMITTED && !budgetHead.budgetExcluded) {
                SwitchRow("Not this commitment", commitmentOptOut) { commitmentOptOut = it }
            }
        }
    }

    val repeatField: @Composable () -> Unit = {
        if (isNew) Picker(
            "Repeat",
            listOf("NEVER" to "Never", "DAILY" to "Daily", "WEEKLY" to "Weekly",
                "MONTHLY" to "Monthly", "YEARLY" to "Yearly").first { it.first == repeat }.second,
            listOf("Never" to "NEVER", "Daily" to "DAILY", "Weekly" to "WEEKLY",
                "Monthly" to "MONTHLY", "Yearly" to "YEARLY"),
            { repeat = it }
        )
    }

    val renderers: Map<String, @Composable () -> Unit> = mapOf(
        EntryForm.TITLE to titleField, EntryForm.AMOUNT to amountField,
        EntryForm.HEAD to headField, EntryForm.MERCHANT to merchantField,
        EntryForm.ACCOUNT to accountField, EntryForm.FOR to forField,
        EntryForm.TAG to tagField, EntryForm.DATE to dateField,
        EntryForm.EXCLUDE to excludeField, EntryForm.REPEAT to repeatField
    )
    val mainFields = layout.order.filter { placement(it) == EntryPlacement.SHOW }
    val moreFields = layout.order.filter { placement(it) == EntryPlacement.MORE }
    // One header per section, in a fixed order, so the saved field order never leaves stray labels.
    val moreSections = listOf(
        "People" to listOf(EntryForm.FOR),
        "Details" to listOf(EntryForm.TAG, EntryForm.DATE, EntryForm.EXCLUDE),
        "Schedule" to listOf(EntryForm.REPEAT)
    ).map { label -> label.first to moreFields.filter { it in label.second } }.filter { it.second.isNotEmpty() }
    // A hidden field reappears only when the entry cannot be saved without it.
    val neededFields = layout.order.filter { key ->
        placement(key) == EntryPlacement.HIDE && when (key) {
            EntryForm.HEAD -> type != "TRANSFER" && category.isBlank()
            EntryForm.ACCOUNT -> accId == 0L
            else -> false
        }
    }

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            // A downward drag on a form with work in it gets a clear answer instead of
            // silently snapping back or discarding the draft.
            if (target == SheetValue.Hidden && dirty) {
                confirmExit = true
                false
            } else true
        }
    )
    ModalBottomSheet(
        onDismissRequest = { if (dirty) confirmExit = true else onDismiss() },
        sheetState = sheetState,
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border)) }
    ) {
        // Keep the height cap on the content, not the sheet: sizing the sheet itself makes
        // Material3 anchor the shortened sheet at the top. Here the sheet stays bottom-anchored
        // and rises smoothly, with the fields scrolling inside roughly three quarters of the screen.
        Column(
            Modifier.fillMaxHeight(0.78f).verticalScroll(rememberScrollState()).imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (type) { "INCOME" -> if (isNew) "Add income" else "Edit income"; "TRANSFER" -> "Transfer"; else -> if (isNew) "Add expense" else "Edit expense" },
                    color = L.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                InfoTip("A head groups the entry. Transfers only move money between your own accounts.")
                if (!isNew && d.original != null) IconButton(onClick = {
                    d.original?.let(onDelete)
                    onDismiss()
                }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete transaction", tint = L.red) }
                Box(
                    Modifier.padding(start = 2.dp).size(34.dp).clip(CircleShape)
                        .background(L.bg).border(1.dp, L.border, CircleShape)
                        .clickable { if (dirty) confirmExit = true else onDismiss() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Close, "Close", tint = L.muted, modifier = Modifier.size(17.dp)) }
            }
            // ---- what kind of entry: compact icons, heads follow the choice
            EntryTypeSwitch(
                selected = type,
                onSelect = { k ->
                    type = k
                    if (k == "TRANSFER") { itemized = false; showMore = true }
                    val nk = if (k == "INCOME") "INCOME" else "EXPENSE"
                    val names = heads.filter { it.kind == nk }.map { it.name }
                    if (category !in names) { category = ""; catTouched = false }
                },
                modifier = Modifier.fillMaxWidth()
            )

            // ---- fields follow the saved order: Show stays on the sheet, More is grouped below.
            mainFields.forEach { key -> renderers[key]?.invoke() }
            // Income always offers the people link, even when a saved layout keeps FOR hidden.
            if (type == "INCOME") incomeField()

            if (neededFields.isNotEmpty()) {
                val needShape = RoundedCornerShape(16.dp)
                Column(
                    Modifier.fillMaxWidth().clip(needShape)
                        .background(L.red.copy(alpha = 0.08f))
                        .border(1.dp, L.red.copy(alpha = 0.45f), needShape).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CapInfo("Needed to save", "A hidden field still needs a value for this entry.", color = L.red)
                    neededFields.forEach { renderers[it]?.invoke() }
                }
            }

            if (moreFields.isNotEmpty()) {
                val panel = RoundedCornerShape(18.dp)
                val moreSummary = moreSections.flatMap { it.second }.mapNotNull { key ->
                    when (key) {
                        EntryForm.FOR -> "People"
                        EntryForm.TAG -> "Tag"
                        EntryForm.DATE -> "Date"
                        EntryForm.EXCLUDE -> "Budget"
                        EntryForm.REPEAT -> "Repeat"
                        else -> null
                    }
                }.distinct().joinToString(" · ")
                Column(
                    Modifier.fillMaxWidth().clip(panel).background(L.surface)
                        .border(1.dp, L.border, panel)
                ) {
                    Row(
                        Modifier.fillMaxWidth().background(L.bg)
                            .clickable { showMore = !showMore }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("More details", color = L.text, fontSize = 13.sp,
                                fontWeight = FontWeight.Medium)
                            Cap(moreSummary, color = L.muted)
                        }
                        // One quiet arrow does the whole job: open, close, no competing label.
                        Icon(
                            if (showMore) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (showMore) "Hide more details" else "Show more details",
                            tint = L.muted, modifier = Modifier.size(20.dp)
                        )
                    }
                    if (showMore) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            moreSections.forEachIndexed { index, (label, keys) ->
                                if (index > 0) {
                                    Spacer(Modifier.height(14.dp))
                                    Hairline()
                                    Spacer(Modifier.height(14.dp))
                                }
                                Cap(label, color = L.muted)
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    keys.forEach { key -> renderers[key]?.invoke() }
                                }
                            }
                        }
                    }
                }
            }

            if (error.isNotEmpty()) Text(error, color = L.red, fontSize = 13.sp)

            MonoButton(if (totalValue != null && totalValue > 0) "Save · ${inr(totalValue)}" else "Save", {
                val v = totalValue
                val settleMode = type == "INCOME" && incomeSettle && incomePeopleSel.isNotEmpty()
                when {
                    v == null || v <= 0 -> error = "Enter an amount first"
                    type != "TRANSFER" && !settleMode && category.isBlank() -> error = "Choose a head"
                    accId == 0L -> error = "Pick an account"
                    type == "TRANSFER" && (toId == 0L || toId == accId) -> error = "Pick two different accounts"
                    // A receipt can settle what they owe, never what you owe; that would grow the debt.
                    settleMode && incomePlan.blocked -> {
                        val owedNames = incomePlan.youOwe.joinToString(", ") { id ->
                            people.firstOrNull { it.id == id }?.name ?: "someone"
                        }
                        error = "You owe $owedNames. Use People → Lend to pay them, or choose Just income."
                    }
                    splitError.isNotBlank() && !settleMode -> error = splitError
                    // A repayment is a people settlement, so it closes group/trip dues like People → Repaid.
                    settleMode -> {
                        // Zero-due people may still be recorded as credit; people you owe never are.
                        val dues = incomePlan.dues.ifEmpty { incomePeopleSel.associateWith { 0.0 } }
                        val alloc = PeopleMath.repaymentSplit(round2(v), dues)
                        val payerName = people.firstOrNull { it.id == incomePayer }?.name.orEmpty()
                        val rows = incomePeopleSel.sorted().mapNotNull { pid ->
                            val part = round2(alloc[pid] ?: 0.0)
                            if (part <= 0.0) null else Txn(
                                id = 0L, type = "PERSON_IN", amount = part,
                                note = buildList {
                                    if (note.isNotBlank()) add(note.trim())
                                    if (pid != incomePayer && payerName.isNotBlank()) add("Paid by $payerName")
                                }.joinToString(" · "),
                                date = date, category = "People", accountId = accId,
                                personId = pid, owed = -part, createdAt = d.createdAt
                            )
                        }
                        if (rows.isEmpty()) error = "Enter an amount first" else onSave(rows, "NEVER", true)
                    }
                    else -> {
                        val splitOn = type == "EXPENSE" && peopleSel.isNotEmpty()
                        // Note-only keeps the people but deliberately stores zero dues.
                        val exact = peopleSel.associateWith { if (noteOnly) 0.0 else round2(shareOf(it)) }
                        // If this edit folds an old multi-row split into one row, remember that group
                        // so its recycled siblings can never be restored on top of the new row.
                        val previousGroupId = d.splitRows.firstOrNull()?.let { old ->
                            parseSplit(old.items)?.supersedes?.takeIf { it != 0L } ?: splitGroupId(old.items)
                        } ?: 0L
                        val packed = attachSplit(
                            if (itemized && type == "EXPENSE") itemsJson(items, adjs, subtotal) else "",
                            if (splitOn) SplitInfo(
                                groupId, exact, noteOnly = noteOnly, oneRow = true,
                                supersedes = previousGroupId
                            ) else null
                        )
                        // Income names the people behind the money in the same JSON column; the
                        // payer is personId, everyone else is only a link. No dues are created.
                        val linked = if (type == "INCOME") incomePeopleSel.toList() else emptyList()
                        val packedWithPeople = if (linked.isEmpty()) packed else attachIncomePeople(packed, linked)
                        // One bill, one ledger row. Editing an old multi-row split reuses its "you" row
                        // when there is one; the obsolete siblings are retired by the caller.
                        val keepId = d.splitRows.firstOrNull { it.personId == 0L }?.id
                            ?: if (d.splitRows.isEmpty()) d.id else 0L
                        val row = Txn(
                            id = keepId, type = type, amount = round2(v),
                            merchant = merchant.trim(), note = note.trim(), date = date,
                            category = if (type == "TRANSFER") "Transfer" else category,
                            accountId = accId, toAccountId = if (type == "TRANSFER") toId else null,
                            tag = tag.trim(), excludeFromBudget = exclude && type == "EXPENSE",
                            isRefund = isRefund && type == "EXPENSE",
                            commitmentOptOut = commitmentOptOut && type == "EXPENSE",
                            commitmentId = d.commitmentId,
                            personId = if (type == "INCOME") incomePayer else 0L, owed = 0.0,
                            routeFrom = if (showTrip) routeFrom.trim() else "", routeTo = if (showTrip) routeTo.trim() else "",
                            items = packedWithPeople, tripId = if (type == "TRANSFER") 0L else tripId,
                            createdAt = d.createdAt
                        )
                        // Repeating rows are single-row templates; never turn a split into one row later.
                        onSave(listOf(row), if (isNew && !splitOn) repeat else "NEVER", false)
                    }
                }
            }, Modifier.fillMaxWidth())
        }
    }

    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        containerColor = L.surface,
        title = { Text("Leave without saving?", color = L.text, fontSize = 18.sp) },
        text = {
            Text(
                "Your draft is still here. Keep editing, or discard it and go back.",
                color = L.muted, fontSize = 14.sp
            )
        },
        confirmButton = {
            TextButton({ confirmExit = false; onDismiss() }) { Text("Discard", color = L.red) }
        },
        dismissButton = {
            TextButton({ confirmExit = false }) { Text("Keep editing", color = L.text) }
        }
    )

    if (showIncomePeople) IncomePeopleSheet(
        people = people, selected = incomePeopleSel, payer = incomePayer,
        onToggle = { id ->
            incomePeopleSel = if (id in incomePeopleSel) incomePeopleSel - id else incomePeopleSel + id
            if (incomePeopleSel.isEmpty()) { incomeSettle = false; incomePayerId = 0L; incomeKindAnswered = false }
        },
        onPayer = { incomePayerId = it },
        onAddPerson = { showIncomePeople = false; addingPerson = true },
        onDone = {
            showIncomePeople = false
            if (incomePeopleSel.isEmpty()) incomeSettle = false
            else if (!incomeKindAnswered) askIncomeKind = true
        },
        onDismiss = { showIncomePeople = false }
    )

    if (askIncomeKind) {
        val names = people.filter { it.id in incomePeopleSel }.joinToString(", ") { it.name }
        val due = incomePlan.duesTotal
        val owedNames = incomePlan.youOwe.joinToString(", ") { id ->
            people.firstOrNull { it.id == id }?.name ?: "someone"
        }
        AlertDialog(
            onDismissRequest = { askIncomeKind = false; incomeKindAnswered = true },
            containerColor = L.surface,
            shape = RoundedCornerShape(14.dp),
            title = { Text("Repayment or income?", color = L.text, fontSize = 18.sp) },
            text = {
                Text(
                    when {
                        due > 0.004 -> buildString {
                            append("Money from $names. Repayment settles ${inr(due)} of open dues")
                            if (owedNames.isNotBlank()) append(", and leaves $owedNames unchanged because you owe them")
                            append("; Just income records the money without changing any balance.")
                        }
                        incomePlan.youOwe.isNotEmpty() ->
                            "Money from $names, but you owe $owedNames. Repayment would add to that debt, so it is not offered; use People → Lend to pay them. Just income only records the money."
                        else ->
                            "Money from $names. Nobody has an open due, so Repayment would leave them in credit; Just income only records the money."
                    },
                    color = L.muted, fontSize = 14.sp, lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    { incomeSettle = true; incomeKindAnswered = true; askIncomeKind = false },
                    enabled = !incomePlan.blocked
                ) {
                    Text("Repayment", color = if (incomePlan.blocked) L.muted else L.accent)
                }
            },
            dismissButton = {
                TextButton({ incomeSettle = false; incomeKindAnswered = true; askIncomeKind = false }) {
                    Text("Just income", color = L.text)
                }
            }
        )
    }

    if (addingPerson) {
        var nm by remember { mutableStateOf("") }
        AppSheet(onDismiss = { addingPerson = false }, heightFraction = 0.44f) {
            SheetHeader("Add a person", "Only a name is needed to start", { addingPerson = false })
            SheetSection("Name", "Stored locally with your ledger.") {
                Field("Name", nm, { nm = it.take(100) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", { addingPerson = false }, Modifier.weight(1f), filled = false)
                MonoButton("Add", {
                    if (nm.isNotBlank()) onAddPerson(nm.trim()) { id ->
                        peopleSel = peopleSel + id
                        if (forMode == ForMode.ME) forMode = ForMode.OWES
                    }
                    addingPerson = false
                    showFor = false
                }, Modifier.weight(1f), enabled = nm.isNotBlank())
            }
        }
    }

    if (showFor && type == "EXPENSE") ForSheet(
        people = people, groups = groups, groupMembers = groupMembers, trips = trips,
        selected = peopleSel, mode = forMode, groupFilter = groupFilter, tripId = tripId,
        total = baseTotal, yourShare = yourShare, shareOf = { id -> shareOf(id) },
        onToggle = { id ->
            peopleSel = if (id in peopleSel) peopleSel - id else peopleSel + id
            shares = shares - id
            if (peopleSel.isEmpty()) forMode = ForMode.ME else if (forMode == ForMode.ME) forMode = ForMode.OWES
        },
        onJustMe = { forMode = ForMode.ME; peopleSel = emptySet(); shares = emptyMap(); groupFilter = 0L },
        onNoteOnly = { forMode = ForMode.NOTE },
        onWithPeople = { forMode = ForMode.OWES },
        onGroup = { groupFilter = it },
        onTrip = { tripId = it },
        onAddPerson = { showFor = false; addingPerson = true },
        onDismiss = {
            if (peopleSel.isEmpty() && forMode == ForMode.OWES) forMode = ForMode.ME
            showFor = false
        }
    )

    if (showHeads) HeadsSheet(
        heads = heads, initialKind = kind, selected = category, usage = usage, showKindSwitch = false,
        autoFocusSearch = false,
        onPick = { n, _ -> category = n; catTouched = true; showHeads = false },
        onCreate = { n, k, ic -> onAddHead(n, k, ic); category = n; catTouched = true; showHeads = false },
        onDismiss = { showHeads = false }
    )

    if (showMerchants) MerchantsSheet(merchantNames, merchant, { onMerchant(it); showMerchants = false }, { showMerchants = false })

    accountPicker?.let { target ->
        AccountPickerSheet(
            title = when (target) { "FROM" -> "Move money from"; "TO" -> "Move money to"; else -> "Pay from" },
            accounts = pickerAccounts,
            selectedId = if (target == "TO") toId else accId,
            onPick = { id ->
                if (target == "TO") { toId = id } else { accId = id; accTouched = true }
                accountPicker = null
            },
            onDismiss = { accountPicker = null }
        )
    }

    if (showTags) TagPickerSheet(
        tags = allTags, current = tag,
        onPick = { tag = it; showTags = false },
        onDismiss = { showTags = false }
    )

    if (showDate) {
        val st = rememberDatePickerState(
            initialSelectedDateMillis = Instant.ofEpochMilli(date).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = { TextButton({ st.selectedDateMillis?.let { date = pickerToLocal(it) }; showDate = false }) { Text("OK") } },
            dismissButton = { TextButton({ showDate = false }) { Text("Cancel") } }
        ) { DatePicker(st) }
    }
}
