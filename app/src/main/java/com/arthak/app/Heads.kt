package com.arthak.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Fastfood
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------- icons
val HEAD_ICON_KEYS: List<Pair<String, ImageVector>> = listOf(
    "food" to Icons.Rounded.Restaurant, "cafe" to Icons.Rounded.LocalCafe, "fastfood" to Icons.Rounded.Fastfood,
    "grocery" to Icons.Rounded.ShoppingCart, "shop" to Icons.Rounded.ShoppingBag, "cloth" to Icons.Rounded.Checkroom,
    "car" to Icons.Rounded.DirectionsCar, "bus" to Icons.Rounded.DirectionsBus, "fuel" to Icons.Rounded.LocalGasStation,
    "flight" to Icons.Rounded.Flight, "home" to Icons.Rounded.Home, "bolt" to Icons.Rounded.Bolt,
    "bill" to Icons.Rounded.Receipt, "phone" to Icons.Rounded.PhoneAndroid, "wifi" to Icons.Rounded.Wifi,
    "tools" to Icons.Rounded.Handyman, "movie" to Icons.Rounded.Movie, "tv" to Icons.Rounded.Tv,
    "music" to Icons.Rounded.MusicNote, "games" to Icons.Rounded.SportsEsports, "party" to Icons.Rounded.Celebration,
    "subs" to Icons.Rounded.Subscriptions, "spa" to Icons.Rounded.Spa, "health" to Icons.Rounded.HealthAndSafety,
    "meds" to Icons.Rounded.Medication, "fitness" to Icons.Rounded.FitnessCenter, "pets" to Icons.Rounded.Pets,
    "kids" to Icons.Rounded.ChildCare, "school" to Icons.Rounded.School, "book" to Icons.Rounded.MenuBook,
    "pencil" to Icons.Rounded.Create, "gift" to Icons.Rounded.CardGiftcard, "donate" to Icons.Rounded.VolunteerActivism,
    "invest" to Icons.Rounded.TrendingUp, "bank" to Icons.Rounded.AccountBalance, "card" to Icons.Rounded.CreditCard,
    "savings" to Icons.Rounded.Savings, "income" to Icons.Rounded.Payments, "work" to Icons.Rounded.Work,
    "refund" to Icons.Rounded.Replay, "reward" to Icons.Rounded.Redeem, "swap" to Icons.Rounded.SwapHoriz,
    "water" to Icons.Rounded.WaterDrop, "gas" to Icons.Rounded.LocalFireDepartment, "laundry" to Icons.Rounded.LocalLaundryService,
    "person" to Icons.Rounded.Person, "other" to Icons.Rounded.MoreHoriz, "tag" to Icons.Rounded.Label
)
val HEAD_ICON_MAP: Map<String, ImageVector> = HEAD_ICON_KEYS.toMap()

/** Broad buckets for the full head tray. Icons make each block recognisable at a glance. */
private data class HeadGroup(val title: String, val icon: ImageVector, val keys: Set<String>)
private val HEAD_GROUPS = listOf(
    HeadGroup("Daily needs", Icons.Rounded.Restaurant,
        setOf("food", "cafe", "fastfood", "grocery", "shop", "cloth", "water", "gas", "laundry")),
    HeadGroup("Getting around", Icons.Rounded.DirectionsCar, setOf("car", "bus", "fuel", "flight")),
    HeadGroup("Home & bills", Icons.Rounded.Home, setOf("home", "bolt", "bill", "phone", "wifi", "tools")),
    HeadGroup("Fun & leisure", Icons.Rounded.Movie, setOf("movie", "tv", "music", "games", "party", "subs", "spa")),
    HeadGroup("Health & care", Icons.Rounded.HealthAndSafety, setOf("health", "meds", "fitness", "pets", "kids")),
    HeadGroup("Learning & work", Icons.Rounded.Work,
        setOf("school", "book", "pencil", "work", "income", "invest", "bank", "card", "savings", "refund", "reward")),
    HeadGroup("Other", Icons.Rounded.MoreHoriz, setOf("gift", "donate", "person", "other", "tag", "swap"))
)

/** Picks a sensible icon from a head's name, so new heads look right without any setup. */
fun guessIconKey(name: String): String {
    val n = name.lowercase()
    return when {
        "cylinder" in n -> "gas"
        "water" in n -> "water"
        "laundry" in n -> "laundry"
        "vegetable" in n || "fruit" in n || "milk" in n || "dairy" in n -> "grocery"
        n.startsWith("emi") || "loan" in n -> "bank"
        "medicine" in n -> "meds"
        "stipend" in n || "freelance" in n || "pocket" in n -> "income"
        "dividend" in n || "cashback" in n -> "reward"
        "household" in n -> "home"
        "coffee" in n || "cafe" in n || "snack" in n -> "cafe"
        "dining" in n || "food" in n || "restaurant" in n || "meal" in n -> "food"
        "grocer" in n -> "grocery"
        "cloth" in n || "fashion" in n -> "cloth"
        "shop" in n -> "shop"
        "fuel" in n || "gas" in n || "petrol" in n -> "fuel"
        "transport" in n || "auto" in n || "cab" in n || "taxi" in n || "ride" in n -> "car"
        "metro" in n || "train" in n -> "bus"
        "travel" in n || "flight" in n || "trip" in n -> "flight"
        "rent" in n || "home & rep" in n || "house" in n -> "home"
        "repair" in n || "maint" in n -> "tools"
        "bill" in n || "utilit" in n || "electric" in n -> "bolt"
        "phone" in n || "recharge" in n || "mobile" in n -> "phone"
        "internet" in n || "wifi" in n -> "wifi"
        "entertain" in n || "movie" in n -> "movie"
        "subscr" in n -> "subs"
        "game" in n -> "games"
        "personal" in n || "care" in n || "salon" in n -> "spa"
        "health" in n || "insur" in n || "doctor" in n || "medic" in n -> "health"
        "gym" in n || "fitness" in n -> "fitness"
        "pet" in n -> "pets"
        "kid" in n || "family" in n || "child" in n -> "kids"
        "educat" in n || "school" in n || "tuition" in n || "course" in n || "exam" in n -> "school"
        "book" in n -> "book"
        "station" in n -> "pencil"
        "gift" in n || "donat" in n || "charity" in n -> "gift"
        "invest" in n || "sip" in n || "stock" in n || "mutual" in n -> "invest"
        "tax" in n || "fee" in n -> "bank"
        "salary" in n || "stipend" in n || "income" in n || "wage" in n -> "income"
        "refund" in n -> "refund"
        "interest" in n || "saving" in n -> "savings"
        "transfer" in n -> "swap"
        "other" in n -> "other"
        else -> "tag"
    }
}

private val HEAD_HUES = listOf(
    0xFF7C9CFF, 0xFF5FD1B4, 0xFFF2B35E, 0xFFF08A7E, 0xFFB391F5,
    0xFF6CC3E8, 0xFFE58FBF, 0xFF9BCB6A, 0xFFE0C46A, 0xFF8A9BB0
).map { Color(it) }

fun headColor(name: String, dark: Boolean): Color {
    val c = HEAD_HUES[(name.lowercase().hashCode() and 0x7fffffff) % HEAD_HUES.size]
    return if (dark) c else lerp(c, Color.Black, 0.35f)
}

val CARD_COLORS = listOf(
    0xFF2D3B55, 0xFF1F4D4A, 0xFF5A3E2B, 0xFF4A2F5C, 0xFF1E4E3A,
    0xFF5C2B38, 0xFF33415C, 0xFF3E4A22, 0xFF5E4B1F, 0xFF2B2B2B
).map { Color(it) }
fun cardColor(i: Int): Color = CARD_COLORS[((i % CARD_COLORS.size) + CARD_COLORS.size) % CARD_COLORS.size]

/** name -> stored icon key for custom heads; provided once at the top of the app. */
val LocalHeadIcons = compositionLocalOf<Map<String, String>> { emptyMap() }

@Composable
fun HeadTile(
    name: String, size: Dp = 40.dp, modifier: Modifier = Modifier,
    stored: String? = null, emphasized: Boolean = false, kind: String? = null
) {
    val icons = LocalHeadIcons.current
    val chosen = stored ?: if (kind != null) icons["$kind|$name"] else icons[name]
    val key = chosen?.takeIf { it in HEAD_ICON_MAP } ?: guessIconKey(name)
    // Each head keeps its own hue even when selected; selection only brightens it.
    val own = headColor(name, L.dark)
    val col = if (emphasized) lerp(own, L.text, 0.58f) else own
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.32f))
            .background(col.copy(alpha = if (emphasized) 0.30f else 0.22f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(HEAD_ICON_MAP.getValue(key), contentDescription = null, tint = col, modifier = Modifier.size(size * 0.55f))
    }
}

// ---------------------------------------------------------------- quick strip
@Composable
fun HeadChoice(
    name: String, selected: Boolean, modifier: Modifier = Modifier,
    kind: String? = null, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val fill by animateColorAsState(
        if (selected) L.text.copy(alpha = 0.055f) else Color.Transparent,
        tween(180), label = "headChoiceFill"
    )
    val label by animateColorAsState(
        if (selected) L.text else L.muted, tween(180), label = "headChoiceLabel"
    )
    Column(
        modifier.fillMaxWidth().clip(shape).background(fill)
            .semantics { this.selected = selected }
            .tactile(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HeadTile(name, 52.dp, emphasized = selected, kind = kind)
        Spacer(Modifier.height(5.dp))
        // Reserve the same two-line label area on every tile so rows stay aligned; long names
        // ellipsize cleanly on the second line instead of spilling or breaking mid-cell.
        Box(Modifier.fillMaxWidth().heightIn(min = 28.dp), contentAlignment = Alignment.TopCenter) {
            Text(
                name.trim(),
                color = label,
                fontSize = 12.sp, lineHeight = 14.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
    }
}

/** A pinned "..." that never scrolls away. It opens the full tray, whose last tile is "+ New". */
@Composable
fun PinnedMore(onMore: () -> Unit, height: Dp = 48.dp) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.padding(start = 8.dp).width(46.dp).height(height).clip(shape)
            .border(1.dp, L.border, shape).background(L.bg).tactile(onMore),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.MoreHoriz, "All heads", tint = L.text, modifier = Modifier.size(20.dp))
    }
}

/** A scrollable strip of up to 15 heads, plus a pinned "..." for the full tray. */
@Composable
fun HeadStrip(
    names: List<String>, selected: String, onPick: (String) -> Unit, onMore: () -> Unit,
    limit: Int = 15, kind: String? = null
) {
    val shown = names.take(limit)
    val scroll = rememberScrollState()
    val itemPx = with(LocalDensity.current) { 76.dp.roundToPx() }
    // When a new entry opens with a head already chosen (the "+ then pick a head" flow),
    // the strip has not been measured yet, so wait for a frame and recentre the chosen head.
    LaunchedEffect(selected, shown) {
        val idx = shown.indexOf(selected)
        if (idx < 0) return@LaunchedEffect
        repeat(4) { attempt ->
            withFrameNanos { }
            val max = scroll.maxValue
            if (max > 0) {
                val target = (idx * itemPx - (scroll.viewportSize - itemPx) / 2).coerceIn(0, max)
                scroll.animateScrollTo(target)
                return@LaunchedEffect
            }
            if (attempt == 3) return@LaunchedEffect
        }
    }
    Row(verticalAlignment = Alignment.Top) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.forEach { n ->
                HeadChoice(n, n == selected, Modifier.width(72.dp), kind = kind) { onPick(n) }
            }
        }
        Box(Modifier.padding(top = 12.dp)) { PinnedMore(onMore, 52.dp) }
    }
}

/** "Tea · 20", "Bus · 15" — the label a quick tile shows. */
fun quickTileLabel(t: Txn): String = quickTitle(t) + " · " + fmtAmt(t.amount)

/**
 * Everyday entries as one-tap chips, with a pinned "…" that opens the picker.
 * The chips scroll; the "…" never does, so curation is always one tap away.
 */
@Composable
fun QuickStrip(
    tiles: List<Txn>, onPick: (Txn) -> Unit, onManage: () -> Unit,
    onHold: (Txn) -> Unit = {}
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tiles.forEach { t ->
                Chip(quickTileLabel(t), selected = false, onLongClick = { onHold(t) }, onClick = { onPick(t) })
            }
        }
        PinnedMore(onManage, height = 44.dp)
    }
}

/** Every merchant you've used, searchable; type a new name to add it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MerchantsSheet(names: List<String>, selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    val typed = q.trim()
    val canAdd = typed.isNotBlank() && names.none { it.equals(typed, true) }
    val shown = names.filter { typed.isBlank() || it.contains(typed, ignoreCase = true) }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = L.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Cap("Merchants", Modifier.weight(1f), color = L.text)
                    if (!searchOpen) CompactSearch(q, { q = it }, "Search past merchants", false, { searchOpen = true })
                }
                if (searchOpen) CompactSearch(q, { q = it }, "Search past merchants", true, { searchOpen = it })
            }
            LazyColumn(Modifier.heightIn(max = 420.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                listItems(shown, key = { it }) { n ->
                    Column(Modifier.clickable { onPick(n) }) {
                        Row(Modifier.fillMaxWidth().padding(24.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(n, color = L.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            if (n.equals(selected, true)) Text("✓", color = L.text, fontSize = 16.sp)
                        }
                        Hairline(Modifier.padding(start = 24.dp))
                    }
                }
                if (shown.isEmpty() && typed.isNotBlank() && !canAdd) item(key = "__none") {
                    Text("Already in your list.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 14.dp))
                }
            }
            // Pinned action: always visible at the bottom of the sheet, never mixed into the list.
            Column(Modifier.fillMaxWidth().background(L.surface).padding(horizontal = 24.dp, vertical = 10.dp)) {
                Hairline()
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (canAdd) L.accent else L.bg)
                        .clickable(enabled = canAdd) { onPick(typed) }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = if (canAdd) L.onAccent else L.muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (canAdd) "Add “$typed”" else "Type a new merchant above",
                        color = if (canAdd) L.onAccent else L.muted,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/** Direction-first type switch: red out, green in, neutral move. Only the chosen tab is filled. */
@Composable
fun EntryTypeSwitch(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    showTransfer: Boolean = true
) {
    val outer = RoundedCornerShape(12.dp)
    val tabShape = RoundedCornerShape(9.dp)
    Row(modifier.clip(outer).background(L.bg).border(1.dp, L.border, outer).padding(3.dp)) {
        listOf(
            Triple("EXPENSE", "Expense", Icons.Rounded.ArrowUpward),
            Triple("INCOME", "Income", Icons.Rounded.ArrowDownward),
            Triple("TRANSFER", "Transfer", Icons.Rounded.SwapHoriz)
        ).filter { showTransfer || it.first != "TRANSFER" }.forEach { (key, label, icon) ->
            val on = selected == key
            val tint = when (key) {
                "EXPENSE" -> L.red
                "INCOME" -> L.green
                else -> L.muted
            }
            Row(
                Modifier.weight(1f).clip(tabShape)
                    .background(if (on) tint.copy(alpha = 0.20f) else Color.Transparent)
                    .border(if (on) 1.dp else 0.dp, if (on) tint.copy(alpha = 0.65f) else Color.Transparent, tabShape)
                    .semantics { this.selected = on }
                    .tactile { onSelect(key) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = tint,
                    modifier = Modifier.size(if (on) 15.dp else 14.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, color = if (on) tint else tint.copy(alpha = 0.82f),
                    fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------- the sliding tray
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadsSheet(
    heads: List<Category>, initialKind: String, selected: String?, usage: Map<String, Int>,
    showKindSwitch: Boolean, label: String = "Choose a head", hint: String? = null,
    autoFocusSearch: Boolean = true,
    quickTiles: List<Txn> = emptyList(), showQuick: Boolean = false,
    onQuickAdd: (Txn) -> Unit = {}, onQuickHold: (Txn) -> Unit = {}, onManageQuick: () -> Unit = {},
    onPick: (String, String) -> Unit, onCreate: ((String, String, String) -> Unit)? = null,
    onTransfer: (() -> Unit)? = null, onDismiss: () -> Unit
) {
    var kind by remember { mutableStateOf(initialKind) }
    var q by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(autoFocusSearch) }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(initialKind) { kind = initialKind; q = "" }   // a new intent can replace the pending draft
    val list = heads.filter { it.kind == kind && it.name != "Adjustment" }
    val names = list.map { it.name }
    val shown = list.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }.map { it.name }
    // "Other" stays last so it never crowds the common heads.
    val order = shown.withIndex().associate { it.value to it.index }
    val ordered = shown.sortedWith(compareBy<String> { it.equals("Other", ignoreCase = true) }
        .thenBy { order[it] ?: Int.MAX_VALUE })
    val popular = names.filter { !it.equals("Other", true) && (usage["$kind|$it"] ?: 0) > 0 }
        .sortedByDescending { usage["$kind|$it"] ?: 0 }.take(4)
    val icons = remember(heads, kind) {
        heads.filter { it.kind == kind }.associate { c ->
            c.name to (c.icon.takeIf { it in HEAD_ICON_MAP } ?: guessIconKey(c.name))
        }
    }
    val iconKeyOf = { name: String -> icons[name] ?: guessIconKey(name) }
    val groupOf = { name: String ->
        if (name.equals("Other", true)) HEAD_GROUPS.lastIndex
        else HEAD_GROUPS.indexOfFirst { iconKeyOf(name) in it.keys }.let { if (it < 0) HEAD_GROUPS.lastIndex else it }
    }
    val grouped = ordered.groupBy(groupOf)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border))
        }
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (hint != null) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(label, color = L.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        InfoTip(hint)
                    }
                } else Cap(label, Modifier.weight(1f), color = L.text)
                if (onCreate != null) IconButton(onClick = { creating = true }) {
                    Icon(Icons.Rounded.Add, "New head", tint = L.text)
                }
                if (!searchOpen) CompactSearch(q, { q = it }, "Search heads", false, { searchOpen = true })
            }
            if (showKindSwitch) EntryTypeSwitch(
                selected = kind,
                onSelect = { k ->
                    if (k == "TRANSFER" && onTransfer != null) onTransfer()
                    else { kind = k; q = "" }
                },
                modifier = Modifier.fillMaxWidth(),
                showTransfer = onTransfer != null
            )
            if (showQuick) {
                val quickForKind = quickTiles.filter { it.type == kind }
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Cap("Quick add", Modifier.weight(1f), color = L.text)
                        InfoTip(
                            "Everyday entries, one gesture away.",
                            points = listOf(
                                "Tap a chip to record it for today, exactly as saved.",
                                "Hold a chip to open the form with the amount and head already filled.",
                                "The … picks which entries live here. It never saves anything."
                            )
                        )
                        if (quickForKind.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Text("${quickForKind.size} of $QUICK_TILE_LIMIT", color = L.muted, fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text("Tap to record · hold to tweak", color = L.muted, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    if (quickForKind.isEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Nothing saved yet",
                                color = L.muted, fontSize = 12.sp, modifier = Modifier.weight(1f)
                            )
                            PinnedMore(onManageQuick, height = 44.dp)
                        }
                    } else QuickStrip(quickForKind, onQuickAdd, onManageQuick, onQuickHold)
                }
            }
            if (searchOpen) CompactSearch(q, { q = it }, "Search heads", true, { searchOpen = it }, autoFocus = autoFocusSearch)
        }
        // Fixed per screen so type switches never resize the tray, but short phones keep
        // the grid and the header together instead of pushing content off-screen.
        val maxGrid = if (showQuick) 344f else 420f
        val gridHeight = minOf(maxGrid, (LocalConfiguration.current.screenHeightDp * 0.52f).coerceAtLeast(180f)).dp
        LazyVerticalGrid(
            GridCells.Fixed(4), Modifier.fillMaxWidth().height(gridHeight),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (ordered.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                    Text(
                        if (q.isBlank()) "No heads yet. Add one with +." else "No heads match “${q.trim()}”.",
                        color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp, 16.dp)
                    )
                }
            }
            if (q.isBlank() && popular.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "hp") { Cap("Most used", Modifier.padding(8.dp, 12.dp, 8.dp, 2.dp), color = L.text) }
                items(popular, key = { "p$it" }) { n -> HeadChoice(n, n == selected, kind = kind) { onPick(n, kind) } }
            }
            HEAD_GROUPS.forEachIndexed { index, group ->
                val inGroup = grouped[index].orEmpty()
                if (inGroup.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "g$index") {
                        Row(Modifier.padding(8.dp, 12.dp, 8.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(group.icon, contentDescription = null, tint = L.muted, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(8.dp))
                            Cap(group.title, color = L.text)
                            Spacer(Modifier.weight(1f))
                            Num(inGroup.size.toString(), size = 12.sp, color = L.muted)
                        }
                    }
                    items(inGroup, key = { "a${index}_$it" }) { n -> HeadChoice(n, n == selected, kind = kind) { onPick(n, kind) } }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    onCreate?.let { create ->
        if (creating) NewHeadDialog(kind, { n, k, ic -> creating = false; create(n, k, ic) }, { creating = false })
    }
}

/**
 * Curate the quick row: choose up to [QUICK_TILE_LIMIT] entries from past transactions and
 * decide whether a tap saves straight away or opens the normal form first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickPickSheet(
    choices: List<Txn>,
    selected: List<Long>,
    instant: Boolean,
    onSave: (List<Long>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    val picked = remember(choices, selected) {
        val known = choices.mapTo(HashSet()) { it.id }
        mutableStateListOf<Long>().apply { addAll(selected.filter { it in known }.distinct().take(QUICK_TILE_LIMIT)) }
    }
    var saveNow by remember { mutableStateOf(instant) }
    val search = q.trim()
    val shown = choices.filter { t ->
        search.isBlank() || quickTitle(t).contains(search, ignoreCase = true) ||
            t.merchant.contains(search, ignoreCase = true) || t.category.contains(search, ignoreCase = true) ||
            fmtAmt(t.amount).contains(search, ignoreCase = true)
    }
    // One typed slot keeps the header trailing area unambiguous for the compiler.
    val searchButton: @Composable () -> Unit = {
        CompactSearch(q, { q = it }, "Search past entries", false, { searchOpen = true })
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f).imePadding()) {
            Column(
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SheetHeader(
                    "Quick add", "Tap-worthy entries, kept one gesture away", onDismiss,
                    trailing = if (searchOpen) null else searchButton
                )
                if (searchOpen) CompactSearch(q, { q = it }, "Search past entries", true, { searchOpen = it })
                SwitchInfoRow(
                    "Save immediately",
                    "On: a tap records today's copy. Off: the form opens first so you can check it.",
                    saveNow
                ) { saveNow = it }
            }
            Hairline()
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                if (shown.isEmpty()) {
                    item(key = "qn") {
                        Text(
                            if (choices.isEmpty()) "No plain entries yet. Record one normally and it appears here."
                            else "No entry matches “$search”.",
                            color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 16.dp)
                        )
                    }
                }
                listItems(shown, key = { it.id }) { t ->
                    val on = t.id in picked
                    Row(
                        Modifier.fillMaxWidth().semantics { this.selected = on }.clickable {
                            if (on) picked.remove(t.id)
                            else if (picked.size < QUICK_TILE_LIMIT) picked.add(t.id)
                        }.padding(horizontal = 24.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeadTile(
                            t.category.ifBlank { "Other" }, 34.dp, emphasized = on,
                            kind = if (t.type == "INCOME") "INCOME" else "EXPENSE"
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(quickTitle(t), color = L.text, fontSize = 14.sp, maxLines = 1)
                            Text("${t.category} · ${typeLabel(t.type)} · ${fmtAmt(t.amount)}",
                                color = L.muted, fontSize = 12.sp, maxLines = 1)
                        }
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .then(if (on) Modifier.background(L.accent) else Modifier.border(1.dp, L.border, CircleShape)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (on) Icon(Icons.Rounded.Check, "Selected", tint = L.onAccent, modifier = Modifier.size(14.dp))
                        }
                    }
                    Hairline(Modifier.padding(start = 70.dp))
                }
            }
            // Frozen footer: Clear / Done never scroll away from the selection.
            Column(Modifier.fillMaxWidth().background(L.surface).padding(horizontal = 24.dp, vertical = 10.dp)) {
                Hairline()
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${picked.size} of $QUICK_TILE_LIMIT", color = L.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    if (picked.isNotEmpty()) {
                        Box(
                            Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                .tactile { picked.clear() }.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) { Text("Clear", color = L.muted, fontSize = 13.sp) }
                        Spacer(Modifier.width(6.dp))
                    }
                    MonoButton("Done", { onSave(picked.toList(), saveNow) }, Modifier.width(120.dp))
                }
            }
        }
    }
}

/** Small label used in the picker rows. */
private fun typeLabel(type: String): String = when (type) {
    "INCOME" -> "Income"
    "EXPENSE" -> "Expense"
    else -> "Transfer"
}

@Composable
fun NewHeadDialog(defaultKind: String, onCreate: (String, String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(defaultKind) }
    var icon by remember { mutableStateOf("") }
    val key = icon.ifEmpty { guessIconKey(name) }
    val shape = RoundedCornerShape(12.dp)
    AppSheet(onDismiss = onDismiss, heightFraction = 0.62f) {
        SheetHeader("New head", "A small label for a kind of spending", onDismiss)
        if (name.isBlank()) Text("Add a name to create this head.", color = L.red, fontSize = 12.sp)
        SheetSection("Identity", "Name and direction.") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeadTile(name.ifBlank { "Preview" }, 52.dp, stored = key)
                Spacer(Modifier.width(14.dp))
                Field("Name", name, { name = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Expense", kind == "EXPENSE") { kind = "EXPENSE" }
                Chip("Income", kind == "INCOME") { kind = "INCOME" }
            }
        }
        SheetSection("Icon", "The icon follows the name until you pick one.") {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                HEAD_ICON_KEYS.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (k, v) ->
                            Box(
                                Modifier.size(44.dp).clip(shape)
                                    .border(if (k == key) 2.dp else 1.dp, if (k == key) L.text else L.border, shape)
                                    .semantics { this.selected = k == key }
                                    .tactile { icon = k },
                                contentAlignment = Alignment.Center
                            ) { Icon(v, null, tint = L.text, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton("Cancel", onDismiss, Modifier.weight(1f), filled = false)
            // Pass the chosen icon, not the guessed preview, so an untouched head keeps
            // following its name later instead of freezing the suggestion.
            MonoButton("Add head", { if (name.isNotBlank()) onCreate(name.trim(), kind, icon) },
                Modifier.weight(1f), enabled = name.isNotBlank())
        }
    }
}
