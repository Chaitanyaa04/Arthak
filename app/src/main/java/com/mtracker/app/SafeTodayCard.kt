package com.mtracker.app

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToLong

/**
 * The Safe today card for the Budget Day tab. Home draws its own compact Safe today head
 * inside the single Balance card.
 *
 * Card motion is deliberately small: the daily number counts over 400 ms ease-out and the
 * mode details crossfade over 150 ms. Nothing else moves.
 */
@Composable
fun SafeTodayCard(
    safe: SafeToday,
    adjusted: Boolean,
    onModeChange: (Boolean) -> Unit,
    onSetBudget: () -> Unit,
    onPickHeads: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state = remember(safe, adjusted) { safeTodayCardState(safe, adjusted) }
    var showHow by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val animatedPaise by animateFloatAsState(
        targetValue = safe.perDayPaise(adjusted).toFloat(),
        animationSpec = tween(400, easing = LinearOutSlowInEasing),
        label = "safeTodayAmount"
    )

    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(L.dayCardFill)
            .then(if (L.dayCardBorder.alpha > 0f) Modifier.border(1.dp, L.dayCardBorder, shape) else Modifier)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = safeCardCompact(maxWidth.value, LocalDensity.current.fontScale)
            if (state.kind == SafeTodayCardKind.READY && compact) {
                Column(Modifier.fillMaxWidth()) {
                    Cap("Safe today", color = L.muted)
                    Spacer(Modifier.height(2.dp))
                    ModeSwitch(adjusted, onModeChange, compact = true)
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Cap("Safe today", color = L.muted)
                    if (state.kind == SafeTodayCardKind.READY) {
                        Spacer(Modifier.weight(1f))
                        ModeSwitch(adjusted, onModeChange, compact = true)
                    }
                }
            }
        }

        when (state.kind) {
            SafeTodayCardKind.NO_BUDGET -> {
                Spacer(Modifier.height(10.dp))
                CardCta("Set your monthly budget", onSetBudget)
                Text("One number for the month.", color = L.muted, fontSize = 12.sp)
            }
            SafeTodayCardKind.NO_HEADS -> {
                Spacer(Modifier.height(10.dp))
                CardCta("Pick the heads you spend on daily", onPickHeads)
                Text(
                    "Turn on Count in Safe today for the heads you use most days.",
                    color = L.muted, fontSize = 12.sp
                )
            }
            SafeTodayCardKind.READY -> {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val compact = safeCardCompact(maxWidth.value, LocalDensity.current.fontScale)
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                            Text(
                                rupeesPaise(animatedPaise.roundToLong()),
                                color = if (state.over) L.warn else L.text,
                                fontSize = safeCardAmountSizeSp(compact).sp,
                                fontWeight = FontWeight.Light,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "/day",
                                color = L.muted,
                                fontSize = 14.sp,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(bottom = if (compact) 4.dp else 6.dp)
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Crossfade(
                            targetState = adjusted,
                            animationSpec = tween(150),
                            label = "safeTodayDetails"
                        ) { mode ->
                            val detail = safeTodayCardState(safe, mode)
                            Column(Modifier.fillMaxWidth()) {
                                if (compact) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(
                                            detail.leftText,
                                            color = if (detail.over) L.warn else L.muted,
                                            fontSize = 12.sp,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                        FormulaLink(detail.formulaMath, onHow = { showHow = true })
                                    }
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            detail.leftText,
                                            color = if (detail.over) L.warn else L.muted,
                                            fontSize = 12.sp,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                        Spacer(Modifier.weight(1f))
                                        FormulaLink(detail.formulaMath, onHow = { showHow = true })
                                    }
                                }
                                if (detail.everydayZero) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "Nothing left after Bills",
                                        color = L.muted, fontSize = 11.sp, maxLines = 2
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                ThinProgress(
                                    value = detail.barFraction.toDouble(),
                                    max = 1.0,
                                    height = 5.dp,
                                    fill = if (detail.over) L.warn else L.accent,
                                    track = L.border.copy(alpha = 0.45f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showHow) {
        SafeTodayHowSheet(
            safe = safe,
            onDismiss = { showHow = false },
            onChangeHeads = onPickHeads
        )
    }
}

@Composable
private fun CardCta(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(label, color = L.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FormulaLink(formulaMath: String, onHow: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clickable(onClick = onHow),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            buildAnnotatedString {
                append(formulaMath)
                withStyle(SpanStyle(color = L.accent, fontWeight = FontWeight.Medium)) {
                    append(" · How?")
                }
            },
            color = L.muted,
            fontSize = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SafeTodayHowSheet(
    safe: SafeToday,
    onDismiss: () -> Unit,
    onChangeHeads: () -> Unit
) {
    val how = remember(safe) { safeTodayHow(safe) }
    val restLabel = daysLeftText(safe.daysLeft - 1)
    AppSheet(onDismiss = onDismiss, heightFraction = 0.88f) {
        SheetHeader(
            "How Safe today works",
            "Planned spreads the monthly budget. Adjusted spreads what is left after Bills and spending.",
            onDismiss
        )
        SheetSection("Monthly budget") {
            HowRow("Monthly budget", how.budgetText)
            HowRow("Minus Bills", how.billsText)
            HowRow("After Bills", how.afterBillsText, strong = true)
        }
        SheetSection("Planned · monthly budget over the month") {
            HowRow("Planned division", "${how.plannedDivisionText} = ${how.plannedPerDayText}/day")
            HowRow("Spent today", how.plannedSpentTodayText)
            HowRow("Left today", how.plannedLeftText, strong = true)
        }
        SheetSection("Adjusted · what is left over days left") {
            HowRow("After Bills", how.afterBillsText)
            HowRow("Spent before today", how.spentBeforeText)
            HowRow(restLabel, how.leftForRestText, strong = true)
            HowRow("Adjusted division", "${how.adjustedDivisionText} = ${how.adjustedPerDayText}/day")
            HowRow("Spent today", how.adjustedSpentTodayText)
            HowRow("Left today", how.adjustedLeftText, strong = true)
        }
        SheetSection("Counted heads") {
            Text(how.countedHeadsText, color = L.text, fontSize = 13.sp, maxLines = 3)
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                    onDismiss()
                    onChangeHeads()
                },
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    "Change counted heads",
                    color = L.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium
                )
            }
            Text(
                "Only counted heads reduce Adjusted. Bills come out first.",
                color = L.muted, fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun HowRow(label: String, value: String, strong: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = L.muted, fontSize = 13.sp, modifier = Modifier.weight(0.46f))
        Spacer(Modifier.width(10.dp))
        Text(
            value,
            color = if (strong) L.text else L.text.copy(alpha = 0.9f),
            fontSize = if (strong) 14.sp else 13.sp,
            fontWeight = if (strong) FontWeight.Medium else FontWeight.Normal,
            style = TextStyle(fontFeatureSettings = "tnum"),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.54f)
        )
    }
}
