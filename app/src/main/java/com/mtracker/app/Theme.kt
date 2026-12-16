package com.mtracker.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

@Immutable
data class LedgerColors(
    val bg: Color, val surface: Color, val raised: Color, val border: Color,
    val text: Color, val muted: Color,
    val accent: Color, val onAccent: Color,
    val green: Color, val red: Color,
    /** Soft overspend tint: a nudge, never an alarm. */
    val warn: Color,
    /** Grouped day cards: OLED stays black with a hairline, the other themes use a filled card. */
    val dayCardFill: Color,
    val dayCardBorder: Color,
    val dark: Boolean = true
)

/**
 * OLED keeps a true black background, but cards and dialogs sit on stepped greys with a
 * visible outline. Pure black on near-black made controls hard to tell apart.
 */
val OledColors = LedgerColors(
    bg = Color(0xFF000000), surface = Color(0xFF141414), raised = Color(0xFF202020), border = Color(0xFF3A3A3A),
    text = Color(0xFFF7F7F7), muted = Color(0xFF9C9C9C),
    accent = Color(0xFFFFFFFF), onAccent = Color(0xFF000000),
    green = Color(0xFF4ADE80), red = Color(0xFFF87171), warn = Color(0xFFE0A07A),
    dayCardFill = Color.Transparent, dayCardBorder = Color.White.copy(alpha = 0.14f)
)
val PaperColors = LedgerColors(
    bg = Color(0xFFFAFAFA), surface = Color(0xFFFFFFFF), raised = Color(0xFFF2F2F2), border = Color(0xFFDCDCDC),
    text = Color(0xFF111111), muted = Color(0xFF5F5F5F),
    accent = Color(0xFF000000), onAccent = Color(0xFFFFFFFF),
    green = Color(0xFF2E7D32), red = Color(0xFFB91C1C), warn = Color(0xFFA8532B),
    dayCardFill = Color(0xFFFFFFFF), dayCardBorder = Color.Transparent, dark = false
)
val SoftDarkColors = LedgerColors(
    bg = Color(0xFF111214), surface = Color(0xFF1B1D21), raised = Color(0xFF282C33), border = Color(0xFF42464F),
    text = Color(0xFFECECEC), muted = Color(0xFFA5A5A5),
    accent = Color(0xFFE8E8E8), onAccent = Color(0xFF111214),
    green = Color(0xFF6EE7A0), red = Color(0xFFF87171), warn = Color(0xFFE0A07A),
    dayCardFill = Color(0xFF282C33), dayCardBorder = Color.Transparent
)

val LocalLedger = staticCompositionLocalOf { OledColors }
val LocalHaptics = compositionLocalOf { true }
val L: LedgerColors @Composable @ReadOnlyComposable get() = LocalLedger.current

@Composable
fun LedgerTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) { "OLED" -> true; "PAPER" -> false; "SOFT_DARK" -> true; else -> isSystemInDarkTheme() }
    val c = when {
        mode == "OLED" -> OledColors
        mode == "SOFT_DARK" -> SoftDarkColors
        dark -> SoftDarkColors   // System dark uses the gentler charcoal palette.
        else -> PaperColors
    }
    val scheme = if (dark) darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, surfaceVariant = c.surface, onSurfaceVariant = c.muted,
        outline = c.border, surfaceTint = Color.Transparent,
        surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised
    ) else lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.text,
        surface = c.surface, onSurface = c.text, surfaceVariant = c.surface, onSurfaceVariant = c.muted,
        outline = c.border, surfaceTint = Color.Transparent,
        surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised
    )
    val r = RoundedCornerShape(6.dp)
    CompositionLocalProvider(LocalLedger provides c) {
        MaterialTheme(
            colorScheme = scheme, typography = LedgerTypography,
            shapes = Shapes(extraSmall = r, small = r, medium = r, large = r, extraLarge = r),
            content = content
        )
    }
}

val LocalNegParen = androidx.compose.runtime.staticCompositionLocalOf { false }

// ---------- formatting ----------
fun fmtMoney(v: Double, parenNeg: Boolean = false): String {
    val f = NumberFormat.getNumberInstance(Locale("en", "IN"))
    f.minimumFractionDigits = 2; f.maximumFractionDigits = 2
    val absStr = "₹" + f.format(abs(v))
    return when {
        v >= -0.004 -> absStr
        parenNeg -> "($absStr)"
        else -> "−$absStr"
    }
}
fun inr(v: Double): String = fmtMoney(abs(v))
@Composable
fun inrS(v: Double): String = fmtMoney(v, LocalNegParen.current)

// ---------- primitives ----------
/** Understated uppercase tracked label. */
@Composable
fun Cap(t: String, modifier: Modifier = Modifier, color: Color = L.muted) =
    Text(t.uppercase(), modifier, color = color,
        style = TextStyle(fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"))

/** Any number/amount: tabular figures. */
@Composable
fun Num(t: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, color: Color = L.text, weight: FontWeight = FontWeight.Normal) =
    Text(t, modifier, color = color, style = TextStyle(fontSize = size, fontWeight = weight, fontFeatureSettings = "tnum"))

/** Small info button: keeps headings clean and reveals the detail only when asked. */
@Composable
fun InfoTip(text: String, points: List<String> = emptyList(), modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(
        modifier.size(22.dp).clip(CircleShape).tactile { open = true },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Outlined.Info, contentDescription = "Info",
            tint = L.muted.copy(alpha = 0.72f), modifier = Modifier.size(17.dp)
        )
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false }, containerColor = L.surface, shape = RoundedCornerShape(14.dp),
        title = { Cap("Info", color = L.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(text, color = L.muted, fontSize = 13.sp, lineHeight = 19.sp)
                points.forEach { point ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("•", color = L.muted, fontSize = 13.sp, lineHeight = 19.sp)
                        Text(point, color = L.muted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("OK") } }
    )
}

/** Heading plus an optional info button, one compact line. */
@Composable
fun CapInfo(
    label: String, info: String?, modifier: Modifier = Modifier,
    color: Color = L.text, required: Boolean = false
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Cap(label, color = color)
        if (required) Text("*", color = L.red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (info != null) InfoTip(info)
    }
}

/** The approved A / rupee mark, tinted for every theme instead of a plain ₹ glyph. */
@Composable
fun BrandMark(size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_brand_mark), contentDescription = "Arthak",
        tint = L.text, modifier = modifier.size(size)
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(1.dp).background(L.border))

/** Stronger than a row hairline so a day boundary never disappears into the background. */
@Composable
fun DayDivider(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(1.dp).background(L.muted.copy(alpha = 0.45f)))

/**
 * The right-hand day total. A fixed width and the tiny caption keep every day's figure in the
 * same column, so it can never be mistaken for another transaction amount in the list below.
 */
@Composable
fun DayNetColumn(net: Double, paren: Boolean, caption: String = "Day net") {
    Column(Modifier.width(92.dp), horizontalAlignment = Alignment.End) {
        Text(
            caption.uppercase(), color = L.muted.copy(alpha = 0.8f), fontSize = 9.sp,
            fontWeight = FontWeight.Medium, letterSpacing = 1.0.sp
        )
        Spacer(Modifier.height(2.dp))
        Num(balanceText(net, paren), size = 13.sp, color = balanceColor(net), weight = FontWeight.Medium)
    }
}

/**
 * The one day heading used above every transaction list in the app. A soft rounded card keeps it
 * in the same family as the ledger panels, while the fixed "Day net" column makes it clear that
 * the figure is the sum of the day, not one more entry.
 */
@Composable
fun DayHeaderRow(
    dateMs: Long, net: Double = 0.0, paren: Boolean = false,
    pad: androidx.compose.ui.unit.Dp = 24.dp, modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.fillMaxWidth().padding(start = pad, end = pad, top = 4.dp, bottom = 10.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(L.surface, lerp(L.surface, L.bg, 0.42f))))
            .border(1.dp, L.border.copy(alpha = 0.75f), shape)
            .padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp))
                .background(L.accent.copy(alpha = 0.9f))
        )
        Spacer(Modifier.width(10.dp))
        Text(
            dayHeading(dateMs), color = L.text, fontSize = 12.sp,
            fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp
        )
        Spacer(Modifier.weight(1f))
        DayNetColumn(net, paren)
    }
}

/** Springy press feedback, so every tap feels physical. */
@Composable
fun Modifier.tactile(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 600f), label = "press")
    return this.graphicsLayer { scaleX = sc; scaleY = sc }.clickable(interactionSource = src, indication = null, onClick = onClick)
}

/** A soft rounded surface. Used to group rows instead of drawing lines everywhere. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(L.surface, lerp(L.surface, L.bg, 0.45f))))
            .border(1.dp, L.border, shape),
        content = content
    )
}

@Composable
fun MonoButton(
    t: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true,
    enabled: Boolean = true, danger: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)
    val base = if (danger) L.red else L.accent
    Box(
        modifier.tactile(if (enabled) onClick else ({})).clip(shape)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(if (filled) Modifier.background(base) else Modifier.border(1.dp, if (danger) L.red else L.border, shape).background(L.surface))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(t.uppercase(), color = if (filled) L.onAccent else if (danger) L.red else L.text,
            style = TextStyle(fontSize = 12.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium))
    }
}

/**
 * One chip shape everywhere: fixed 34 dp height, 10 dp corners, a soft accent tint when
 * selected. An optional long-press is used by the quick strip; every other call site keeps
 * the plain tap it had before.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Chip(
    t: String, selected: Boolean, onLongClick: (() -> Unit)? = null, tall: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val haptic = LocalHapticFeedback.current
    val allowHaptic = LocalHaptics.current
    val gesture = if (onLongClick != null) {
        Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = {
                if (allowHaptic) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onLongClick()
            }
        )
    } else Modifier.tactile(onClick)
    Box(
        Modifier.height(if (tall) 48.dp else 34.dp).clip(shape)
            .then(
                if (selected) Modifier
                    .background(L.accent.copy(alpha = 0.14f))
                    .border(1.dp, L.accent.copy(alpha = 0.35f), shape)
                else Modifier.border(1.dp, L.border.copy(alpha = 0.8f), shape).background(L.surface)
            )
            .then(gesture)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            t, color = if (selected) L.accent else L.text, fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal, maxLines = 1
        )
    }
}

/** Shared bottom-sheet shell: same drag handle, depth and scroll behaviour as the + entry sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(
    onDismiss: () -> Unit, heightFraction: Float = 0.78f,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = L.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(L.border)) }
    ) {
        Column(
            Modifier.fillMaxHeight(heightFraction).verticalScroll(rememberScrollState()).imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
fun SheetHeader(
    title: String, subtitle: String? = null, onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = L.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Cap(subtitle, color = L.muted)
        }
        if (trailing != null) {
            trailing()
            Spacer(Modifier.width(6.dp))
        }
        if (onDelete != null) IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = L.red)
        }
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(L.bg).border(1.dp, L.border, CircleShape)
                .clickable(onClick = onDismiss), contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Close, "Close", tint = L.text, modifier = Modifier.size(18.dp)) }
    }
}

/** A grouped surface inside a sheet so related controls read as one block, like the + sheet. */
@Composable
fun SheetSection(label: String, info: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(L.raised)
            .border(1.dp, L.border, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = {
            CapInfo(label, info, color = L.text)
            content()
        }
    )
}

/** One shared segmented control: a calm track with a pill that glides between options. */
@Composable
fun SegmentedChoice(
    labels: List<String>, selected: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, compact: Boolean = false, fill: Boolean = false
) {
    val shape = RoundedCornerShape(13.dp)
    val inner = RoundedCornerShape(10.dp)
    val density = LocalDensity.current
    val widths = remember(labels) {
        mutableStateListOf<Int>().apply { repeat(labels.size) { add(0) } }
    }
    val targetOffset = if (selected in labels.indices) widths.take(selected).sum() else 0
    val targetWidth = widths.getOrNull(selected) ?: 0
    val offsetPx by animateIntAsState(
        targetOffset, tween(240, easing = FastOutSlowInEasing), label = "segmentOffset"
    )
    val widthPx by animateIntAsState(
        targetWidth, tween(240, easing = FastOutSlowInEasing), label = "segmentWidth"
    )
    Box(
        modifier.clip(shape).height(36.dp).background(L.bg)
            .border(1.dp, L.border.copy(alpha = 0.85f), shape).padding(3.dp)
    ) {
        // Sits behind the labels and glides to the active segment.
        Box(Modifier.matchParentSize()) {
            if (widthPx > 0) {
                Box(
                    Modifier.offset(x = with(density) { offsetPx.toDp() })
                        .width(with(density) { widthPx.toDp() })
                        .fillMaxHeight().clip(inner).background(L.accent)
                )
            }
        }
        Row(Modifier.fillMaxHeight().then(if (fill) Modifier.fillMaxWidth() else Modifier)) {
            labels.forEachIndexed { i, label ->
                val active = i == selected
                val tint by animateColorAsState(
                    if (active) L.onAccent else L.muted, tween(200), label = "segmentTint"
                )
                Box(
                    Modifier.then(if (fill) Modifier.weight(1f) else Modifier)
                        .fillMaxHeight()
                        .clip(inner)
                        .onSizeChanged { widths[i] = it.width }
                        .tactile { onSelect(i) }
                        .padding(horizontal = if (compact) 9.dp else 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label, color = tint,
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * The underline switch used for view changes (Day / Week / Month, Plan / Actual): equal-width
 * segments, one quiet underline, no filled pill.
 */
@Composable
fun UnderlineTabs(
    labels: List<String>, selected: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (labels.isEmpty()) return
    val count = labels.size
    val active = selected.coerceIn(0, count - 1)
    val haptic = LocalHapticFeedback.current
    val allowHaptic = LocalHaptics.current
    val density = LocalDensity.current
    var widthPx by remember { mutableIntStateOf(0) }
    val segPx = widthPx / count.toFloat()
    val xPx by animateFloatAsState(
        active * segPx, tween(240, easing = FastOutSlowInEasing), label = "tabX"
    )
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(36.dp).selectableGroup()) {
            labels.forEachIndexed { i, label ->
                val on = i == active
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .selectable(selected = on, role = Role.Tab) {
                            if (!on) {
                                if (allowHaptic) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(i)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label, color = if (on) L.text else L.muted, fontSize = 12.sp,
                        fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, maxLines = 1
                    )
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(2.dp)
                .onSizeChanged { widthPx = it.width }
                .background(L.border.copy(alpha = 0.6f))
        ) {
            if (widthPx > 0) {
                Box(
                    Modifier.offset { IntOffset(xPx.toInt(), 0) }
                        .width(with(density) { segPx.toDp() })
                        .fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(L.text)
                )
            }
        }
    }
}

/**
 * A main section head: a short accent tick, an uppercase tracked kicker on plain background and
 * a hairline. It separates the page without a tint that blends into the cards below.
 */
@Composable
fun SectionBand(
    label: String, detail: String? = null, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(
                start = 24.dp, end = 24.dp, top = 18.dp,
                bottom = if (detail == null) 10.dp else 9.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.width(2.dp).height(14.dp)
                    .clip(RoundedCornerShape(1.dp)).background(L.accent)
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    label.uppercase(), color = L.text, fontSize = 11.sp,
                    fontWeight = FontWeight.Medium, letterSpacing = 1.3.sp
                )
                if (detail != null) {
                    Spacer(Modifier.height(1.dp))
                    Text(detail, color = L.muted, fontSize = 11.sp, maxLines = 1)
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        Hairline()
    }
}

/** A subtle progress track; always guards against NaN and zero/negative caps. */
@Composable
fun ThinProgress(
    value: Double, max: Double, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 6.dp,
    track: Color = L.border, fill: Color = L.accent
) {
    val frac = if (max > 0.0) (value / max).toFloat().coerceIn(0f, 1f) else 0f
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(height / 2)).background(fill))
    }
}

/** Plan gives the same cap each day; Actual re-spreads unspent budget over the days left. */
@Composable
fun DailyModeToggle(adjusted: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    ModeSwitch(adjusted, onChange, modifier)

/**
 * The daily-allowance card. Same shell as the monthly card: icon, title, one hero amount,
 * one progress line. The hero is what is left across the remaining days; today's own share
 * sits beside the bar so the card answers both questions without repeating itself.
 */
@Composable
fun AllowanceCard(
    label: String, limit: TodayLimit, adjusted: Boolean, onModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val daysOver = limit.leftForDays < -0.004
    val overToday = limit.left < -0.004
    val accent = if (daysOver) L.red else L.accent
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(L.surface, lerp(L.surface, L.bg, 0.38f))))
            .border(1.dp, if (daysOver) L.red.copy(alpha = 0.45f) else L.border.copy(alpha = 0.8f), shape)
            .padding(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (daysOver) Icons.Rounded.Warning else Icons.Rounded.Savings, null,
                    tint = accent, modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = L.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(2.dp))
                    InfoTip(
                        "What is left for the days still to come, using Plan or Actual. " +
                            "Actual carries unspent days forward."
                    )
                }
                Text(
                    "${if (adjusted) "Actual" else "Plan"} ${inr(limit.allowance)} a day",
                    color = L.muted, fontSize = 11.sp, maxLines = 1
                )
            }
            Spacer(Modifier.width(8.dp))
            ModeSwitch(adjusted, onModeChange, compact = true)
        }
        Spacer(Modifier.height(14.dp))
        if (!limit.hasCap) {
            Text(
                "No daily cap", color = L.muted, fontSize = 30.sp,
                fontWeight = FontWeight.Light, maxLines = 1
            )
            Spacer(Modifier.height(11.dp))
            ThinProgress(
                0.0, 1.0, height = 6.dp,
                fill = accent, track = L.border.copy(alpha = 0.45f)
            )
            Spacer(Modifier.height(8.dp))
            Text("Add a head cap in Budgets to start", color = L.muted, fontSize = 11.sp)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    (if (daysOver) "-" else "") + inr(kotlin.math.abs(limit.leftForDays)),
                    color = if (daysOver) L.red else L.text,
                    fontSize = 30.sp, fontWeight = FontWeight.Light, maxLines = 1
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    if (daysOver) "over for the rest" else "left for the rest",
                    color = L.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(11.dp))
            ThinProgress(
                limit.spentToday, limit.allowance.coerceAtLeast(0.0001), height = 6.dp,
                fill = if (overToday) L.red else accent, track = L.border.copy(alpha = 0.45f)
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (overToday) "Over by ${inr(kotlin.math.abs(limit.left))} today"
                    else "${inr(limit.spentToday)} spent today",
                    color = if (overToday) L.red else L.muted, fontSize = 11.sp, maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${limit.daysLeft} day${if (limit.daysLeft == 1) "" else "s"} left",
                    color = L.muted, fontSize = 11.sp, maxLines = 1
                )
            }
        }
    }
}

// ---------- home TODAY card ----------

/**
 * Two quiet words instead of a pill: the active word carries a short underline that
 * slides between them. The touch target stays 48 dp tall while the visual stays small.
 */
@Composable
fun ModeSwitch(
    adjusted: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val words = listOf("Plan", "Actual")
    val selected = if (adjusted) 1 else 0
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val allowHaptic = LocalHaptics.current

    var firstWidth by remember { mutableIntStateOf(0) }
    var secondWidth by remember { mutableIntStateOf(0) }
    var textHeight by remember { mutableIntStateOf(0) }
    val widths = listOf(firstWidth, secondWidth)
    val rowDp = if (compact) 26.dp else 48.dp
    val textSize = if (compact) 11.sp else 13.sp
    val gap = with(density) { (if (compact) 12.dp else 16.dp).roundToPx() }

    val xPx by animateIntAsState(
        if (selected == 0) 0 else widths[0] + gap,
        tween(220, easing = FastOutSlowInEasing), label = "modeUnderlineX"
    )
    val widthPx by animateIntAsState(
        widths.getOrElse(selected) { 0 },
        tween(220, easing = FastOutSlowInEasing), label = "modeUnderlineW"
    )
    val rowHeight = with(density) { rowDp.roundToPx() }
    val underlineTop = (rowHeight - textHeight) / 2 + textHeight +
        with(density) { (if (compact) 2.dp else 3.dp).roundToPx() }

    Box(modifier.height(rowDp).selectableGroup()) {
        Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp)) {
            words.forEachIndexed { index, word ->
                val active = index == selected
                val source = remember { MutableInteractionSource() }
                val pressed by source.collectIsPressedAsState()
                Box(
                    Modifier
                        .onSizeChanged {
                            if (index == 0) firstWidth = it.width else secondWidth = it.width
                        }
                        .height(rowDp)
                        .selectable(
                            selected = active, interactionSource = source, indication = null,
                            role = Role.RadioButton
                        ) {
                            if (!active) {
                                if (allowHaptic) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onChange(index == 1)
                            }
                        }
                        .semantics {
                            stateDescription =
                                if (active) "selected, ${index + 1} of 2"
                                else "not selected, ${index + 1} of 2"
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        word,
                        color = (if (active) L.text else L.muted)
                            .copy(alpha = if (pressed) 0.7f else 1f),
                        fontSize = textSize,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        onTextLayout = { textHeight = it.size.height }
                    )
                }
            }
        }
        Box(
            Modifier.offset { IntOffset(xPx, underlineTop) }
                .width(with(density) { widthPx.toDp() })
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(L.text)
        )
    }
}

/**
 * Home TODAY: one card instead of two banners. Balance is the top line and Safe today is
 * the supporting block. Without a cap (or with the daily card off) Balance takes over.
 */
@Composable
fun TodayHeroCard(
    limit: TodayLimit, net: Double, moneyIn: Double, moneyOut: Double, parens: Boolean,
    adjusted: Boolean, showSafe: Boolean, showCapLink: Boolean,
    onModeChange: (Boolean) -> Unit, onOpenBudgets: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(L.surface)
            .border(1.dp, L.border.copy(alpha = 0.8f), shape).padding(16.dp)
    ) {
        BalanceBlock(net, moneyIn, moneyOut, parens)
        if (showSafe) {
            Spacer(Modifier.height(12.dp))
            Hairline()
            Spacer(Modifier.height(12.dp))
            SafeTodayBlock(limit, adjusted, onModeChange)
        }
        if (showCapLink) {
            Spacer(Modifier.height(14.dp))
            Hairline()
            Box(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(onClick = onOpenBudgets),
                contentAlignment = Alignment.CenterStart
            ) {
                Text("Set a daily cap in Budgets ›", color = L.muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SafeTodayBlock(
    limit: TodayLimit, adjusted: Boolean, onModeChange: (Boolean) -> Unit
) {
    // At large font scales the words drop below the label instead of fighting for the row.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sideBySide = maxWidth >= 240.dp && LocalDensity.current.fontScale <= 1.35f
        if (sideBySide) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cap("Safe today", color = L.text)
                    InfoTip(
                        "Only heads that have a cap count here.",
                        points = listOf(
                            "Plan spreads each cap evenly across the month.",
                            "Actual re-spreads what is left over the days remaining.",
                            "Uncapped heads never reduce this number."
                        )
                    )
                }
                Spacer(Modifier.weight(1f))
                ModeSwitch(adjusted, onModeChange, compact = true)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cap("Safe today", color = L.text)
                    InfoTip(
                        "Only heads that have a cap count here.",
                        points = listOf(
                            "Plan spreads each cap evenly across the month.",
                            "Actual re-spreads what is left over the days remaining.",
                            "Uncapped heads never reduce this number."
                        )
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ModeSwitch(adjusted, onModeChange, compact = true)
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    val over = limit.left < -0.004
    val days = limit.daysLeft
    val dayWord = if (days == 1) "day" else "days"
    val modeName = if (adjusted) "Actual" else "Plan"
    val heroText = if (over) "−" + magnitudeAmount(-limit.left) else magnitudeAmount(limit.left)
    val settle = with(LocalDensity.current) { 4.dp.roundToPx() }
    val tone = if (over) L.red else L.green
    val spoken = if (over) {
        "Over by ${inr(-limit.left)} today, $days $dayWord left"
    } else {
        "Safe today, ${inr(limit.left)}, $modeName mode, ${inr(limit.leftForDays)} left for $days $dayWord"
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = spoken
        liveRegion = LiveRegionMode.Polite
    }) {
        AnimatedContent(
            targetState = heroText,
            transitionSpec = {
                (fadeIn(tween(220)) + slideInVertically(tween(220)) { settle })
                    .togetherWith(fadeOut(tween(140)))
            },
            label = "safeHero"
        ) { text -> Num(text, size = 22.sp, color = tone) }
        Spacer(Modifier.height(4.dp))
        if (over) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Warning, contentDescription = null,
                    tint = L.red, modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = L.red)) {
                            append("Over by ${inr(-limit.left)} today")
                        }
                        append(" · ")
                        append("$days $dayWord left")
                    },
                    color = L.muted, fontSize = 12.sp,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        } else {
            Text(
                "${magnitudeAmount(limit.leftForDays)} · $days $dayWord left",
                color = L.muted, fontSize = 12.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Spacer(Modifier.height(8.dp))
        ThinProgress(
            limit.spentToday, limit.allowance.coerceAtLeast(0.0001), height = 4.dp,
            fill = if (over) L.red else L.accent, track = L.border.copy(alpha = 0.45f)
        )
    }
}

/**
 * Home TODAY with the Committed / Planned / Open budget: the balance stays the top line and
 * Safe today follows. Both numbers glide on a 400 ms ease-out when a commitment is settled;
 * nothing else on the screen animates.
 */
@Composable
fun HomeBudgetCard(
    summary: MonthlyBudget,
    net: Double, moneyIn: Double, moneyOut: Double, parens: Boolean,
    adjusted: Boolean, showBudget: Boolean,
    onModeChange: (Boolean) -> Unit, onOpenBudgets: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(20.dp)
    val safeTarget = if (adjusted) summary.adjustedSafe else summary.evenSafe
    val safe by animateFloatAsState(
        targetValue = safeTarget.toFloat(),
        animationSpec = tween(400, easing = LinearOutSlowInEasing),
        label = "safeToday"
    )
    val yours by animateFloatAsState(
        targetValue = summary.yoursToSpend.toFloat(),
        animationSpec = tween(400, easing = LinearOutSlowInEasing),
        label = "yoursToSpend"
    )
    val aside by animateFloatAsState(
        targetValue = summary.setAside.toFloat(),
        animationSpec = tween(400, easing = LinearOutSlowInEasing),
        label = "setAside"
    )
    Column(
        modifier.fillMaxWidth().clip(shape).background(L.surface)
            .border(1.dp, L.border.copy(alpha = 0.8f), shape).padding(16.dp)
    ) {
        BalanceBlock(net, moneyIn, moneyOut, parens)
        if (!showBudget) return@Column
        Spacer(Modifier.height(12.dp))
        Hairline()
        Spacer(Modifier.height(12.dp))
        if (!summary.hasBudget) {
            Text(
                "Set your monthly budget",
                color = L.text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenBudgets)
                    .padding(vertical = 6.dp)
            )
            Text(
                "One number for the month. Every head stays Open until you plan it.",
                color = L.muted, fontSize = 12.sp
            )
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sideBySide = maxWidth >= 240.dp && LocalDensity.current.fontScale <= 1.35f
            if (sideBySide) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cap("Safe today", color = L.text)
                        InfoTip(
                            "What is yours to spend, spread over the days left.",
                            points = listOf(
                                "Yours to spend is what remains after unpaid commitments.",
                                "Actual spreads that number over the days left.",
                                "Even keeps the same share for every day of the month."
                            )
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    ModeSwitch(adjusted, onModeChange, compact = true)
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cap("Safe today", color = L.text)
                        InfoTip(
                            "What is yours to spend, spread over the days left.",
                            points = listOf(
                                "Yours to spend is what remains after unpaid commitments.",
                                "Actual spreads that number over the days left.",
                                "Even keeps the same share for every day of the month."
                            )
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ModeSwitch(adjusted, onModeChange, compact = true)
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        val safeValue = safe.toDouble()
        Text(
            if (safeValue < -0.004) "−" + magnitudeAmount(-safeValue) else magnitudeAmount(safeValue),
            color = if (safeValue < -0.004) L.red else L.green,
            fontSize = 24.sp, fontWeight = FontWeight.Light,
            style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Yours to spend ${magnitudeAmount(yours.toDouble())}",
            color = L.muted, fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 2
        )
        Spacer(Modifier.height(2.dp))
        val days = summary.daysLeft
        val dayWord = if (days == 1) "day" else "days"
        val setAside = aside.toDouble()
        Text(
            buildAnnotatedString {
                append("$days $dayWord left")
                if (setAside > 0.5) {
                    append(" · ")
                    append("${magnitudeAmount(setAside)} set aside for commitments")
                }
            },
            color = L.muted, fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 2
        )
        Spacer(Modifier.height(8.dp))
        ThinProgress(
            summary.totalSpent, summary.budget.coerceAtLeast(0.0001), height = 4.dp,
            fill = if (summary.remaining < -0.004) L.red else L.accent,
            track = L.border.copy(alpha = 0.45f)
        )
    }
}

@Composable
private fun BalanceBlock(
    net: Double, moneyIn: Double, moneyOut: Double, parens: Boolean
) {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = "Balance, ${spokenMoney(net)}, ${inr(moneyIn)} in, ${inr(moneyOut)} out"
    }) {
        Cap("Balance", color = L.text)
        Spacer(Modifier.height(5.dp))
        HeroAmount(heroMoney(net, parens), balanceColor(net), cap = 30f)
        Spacer(Modifier.height(5.dp))
        Text(
            "+${inr(moneyIn)} in  ·  −${inr(moneyOut)} out",
            color = L.muted, fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun HeroAmount(text: String, color: Color, cap: Float = 40f) {
    val fontScale = LocalDensity.current.fontScale
    val base = when {
        text.length <= 11 -> cap
        text.length <= 14 -> cap * 0.85f
        else -> cap * 0.7f
    }
    // 200% font scale still tops out around 56 sp on screen.
    val size = minOf(base, 56f / fontScale).sp
    Text(
        text, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontSize = size, fontWeight = FontWeight.Light,
            letterSpacing = (size.value * -0.02f).sp, fontFeatureSettings = "tnum"
        )
    )
}

/** ₹ amount compacted at one crore, so a huge number never pushes the card wide. */
private fun magnitudeAmount(v: Double): String {
    if (v < 10_000_000.0) return inr(v)
    val scaled = String.format(Locale.ENGLISH, "%.1f", v / 10_000_000.0).removeSuffix(".0")
    return "₹$scaled Cr"
}

private fun heroMoney(v: Double, parens: Boolean): String = when {
    v < -0.004 && parens -> "(${magnitudeAmount(-v)})"
    v < -0.004 -> "−${magnitudeAmount(-v)}"
    else -> magnitudeAmount(v)
}

private fun spokenMoney(v: Double): String =
    if (v < -0.004) "minus ${inr(-v)}" else inr(v)

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = L.text, fontSize = 14.sp)
        Switch(checked, onChange, colors = appSwitchColors())
    }
}

/** Same switch, with a compact info button beside the label. */
@Composable
fun SwitchInfoRow(label: String, info: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = L.text, fontSize = 14.sp)
            InfoTip(info)
        }
        Switch(checked, onChange, colors = appSwitchColors())
    }
}

@Composable
private fun appSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = L.accent, checkedThumbColor = L.onAccent, checkedBorderColor = Color.Transparent,
    uncheckedTrackColor = L.border, uncheckedThumbColor = L.muted, uncheckedBorderColor = Color.Transparent
)

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    kb: KeyboardType = KeyboardType.Text, size: TextUnit = 16.sp, secret: Boolean = false,
    focus: FocusRequester? = null, imeAction: ImeAction = ImeAction.Done,
    autoFocus: Boolean = false, capitalization: KeyboardCapitalization = KeyboardCapitalization.None
) {
    val ownFocus = remember { FocusRequester() }
    val target = focus ?: ownFocus
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus, target) {
        if (autoFocus) {
            runCatching { target.requestFocus() }
            keyboard?.show()
        }
    }
    Column(modifier) {
        Cap(label)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = L.text, fontSize = size, fontFeatureSettings = "tnum"),
            cursorBrush = SolidColor(L.text),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (secret) KeyboardType.Password else kb,
                imeAction = imeAction,
                capitalization = capitalization
            ),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp)
                .focusRequester(target)
        )
        Hairline()
    }
}

/**
 * A search that costs nothing until it is wanted: one quiet magnifier, then a normal field
 * with a close button. Lists stay the hero instead of a permanent search bar above them.
 */
@Composable
fun CompactSearch(
    query: String, onQuery: (String) -> Unit, placeholder: String,
    expanded: Boolean, onExpanded: (Boolean) -> Unit,
    modifier: Modifier = Modifier, autoFocus: Boolean = true
) {
    if (!expanded) {
        Box(
            modifier.size(34.dp).clip(CircleShape).clickable { onExpanded(true) },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Search, contentDescription = "Search", tint = L.muted, modifier = Modifier.size(19.dp)) }
    } else {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Field(placeholder, query, onQuery, autoFocus = autoFocus) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(L.bg).border(1.dp, L.border, CircleShape)
                    .clickable { onQuery(""); onExpanded(false) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, "Close search", tint = L.muted, modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
fun <T> Picker(label: String, value: String, options: List<Pair<String, T>>, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.clickable { expanded = true }) {
            if (label.isNotEmpty()) Cap(label)
            Text(value, color = L.text, fontSize = 16.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            Hairline()
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (n, v) ->
                DropdownMenuItem(text = { Text(n, color = L.text) }, onClick = { onPick(v); expanded = false })
            }
        }
    }
}

/** The real launcher icon of an installed app. */
@Composable
fun AppIcon(pkg: String, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bmp = remember(pkg) {
        runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(L.border), contentAlignment = Alignment.Center) {
        if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.fillMaxSize())
        else BrandMark(size = size * 0.55f)
    }
}
