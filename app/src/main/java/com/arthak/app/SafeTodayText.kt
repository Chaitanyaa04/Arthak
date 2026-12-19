package com.arthak.app

import kotlin.math.abs

/** Card layouts below this content width, or above 1.3x font scale, use the compact layout. */
const val SAFE_CARD_WIDTH_BREAKPOINT_DP = 240f
const val SAFE_CARD_FONT_SCALE_LIMIT = 1.3f
const val SAFE_CARD_AMOUNT_SP = 36f
const val SAFE_CARD_AMOUNT_COMPACT_SP = 32f

fun safeCardCompact(availableWidthDp: Float, fontScale: Float): Boolean =
    availableWidthDp < SAFE_CARD_WIDTH_BREAKPOINT_DP || fontScale > SAFE_CARD_FONT_SCALE_LIMIT

fun safeCardAmountSizeSp(compact: Boolean): Float =
    if (compact) SAFE_CARD_AMOUNT_COMPACT_SP else SAFE_CARD_AMOUNT_SP

/**
 * Whole rupees in Indian grouping; paise appear only when the amount actually has them.
 * Shared by Budget, Safe today and the Home card; the rest of the app keeps its own formats.
 */
fun rupeesNumberPaise(paise: Long): String {
    val p = abs(paise)
    val whole = groupIndian(p / 100L)
    val rem = p % 100L
    return if (rem == 0L) whole else "$whole.${rem.toString().padStart(2, '0')}"
}

fun groupIndian(n: Long): String {
    val digits = n.toString()
    if (digits.length <= 3) return digits
    val last3 = digits.takeLast(3)
    val rest = digits.dropLast(3).reversed().chunked(2).map { it.reversed() }.reversed().joinToString(",")
    return "$rest,$last3"
}

fun rupeesPaise(paise: Long): String = "₹" + rupeesNumberPaise(paise)

fun rupeesNumber(v: Double): String = rupeesNumberPaise(toPaise(v))

fun rupees(v: Double): String = rupeesPaise(toPaise(v))

/** "spent/total" with the rupee sign once, on the first number. */
fun spentOfTotalPaise(spentPaise: Long, totalPaise: Long): String =
    "${rupeesPaise(spentPaise)}/${rupeesNumberPaise(totalPaise)}"

fun spentOfTotal(spent: Double, total: Double): String =
    spentOfTotalPaise(toPaise(spent), toPaise(total))

/** Signed with a true minus (U+2212); zero stays unsigned. */
fun signedRupeesPaise(paise: Long): String = when {
    paise < 0L -> "−" + rupeesPaise(paise)
    paise > 0L -> "+" + rupeesPaise(paise)
    else -> "₹0"
}

fun signedRupees(v: Double): String = signedRupeesPaise(toPaise(v))

/** "₹373 left" or "₹80 over" from a signed left amount in paise. */
fun leftTodayText(paise: Long): String =
    if (paise < 0L) "${rupeesPaise(-paise)} over" else "${rupeesPaise(paise)} left"

data class LeftOfTotalText(val leftText: String, val totalText: String)

/** Hero pair: "₹18,400 left" beside a muted "/30,000"; the rupee sign appears once. */
fun leftOfTotalPaise(leftPaise: Long, totalPaise: Long): LeftOfTotalText =
    LeftOfTotalText(leftTodayText(leftPaise), "/" + rupeesNumberPaise(totalPaise))

fun leftOfTotal(left: Double, total: Double): LeftOfTotalText =
    leftOfTotalPaise(toPaise(left), toPaise(total))

/** "11d left" for days still to come after today; the final day reads "Last day". */
fun daysLeftText(daysAfterToday: Int): String =
    if (daysAfterToday <= 0) "Last day" else "${daysAfterToday}d left"

/** "Last month ₹1,200", or null when there is no last-month spend to show. */
fun lastMonthHint(lastMonthPaise: Long): String? =
    if (lastMonthPaise <= 0L) null else "Last month ${rupeesPaise(lastMonthPaise)}"

fun roundUpTo100Paise(paise: Long): Long =
    if (paise <= 0L) 0L else ((paise + 9_999L) / 10_000L) * 10_000L

/** "Use ₹1,300" for a limit seeded from last month, rounded up to the next 100 rupees. */
fun useLastMonthLabel(lastMonthPaise: Long): String? =
    if (lastMonthPaise <= 0L) null else "Use ${rupeesPaise(roundUpTo100Paise(lastMonthPaise))}"

/** The "Count in Safe today" switch is the inverse of the stored monthly-only set. */
fun countsInSafeToday(monthlyOnly: Set<String>, head: String): Boolean = head !in monthlyOnly

/** Value written to monthlyOnlyHeads when "Count in Safe today" is toggled. */
fun monthlyOnlyValueFor(countInSafeToday: Boolean): Boolean = !countInSafeToday

/** One head's per-day share before any manual daily target is applied. */
fun safeTodayHeadRawSharePaise(
    limitPaise: Long, remainingBeforeTodayPaise: Long,
    adjusted: Boolean, daysInMonth: Int, daysLeft: Int
): Long {
    val divisor = (if (adjusted) daysLeft else daysInMonth).coerceAtLeast(1).toLong()
    val base = if (adjusted) remainingBeforeTodayPaise else limitPaise
    return (base / divisor).coerceAtLeast(0L)
}

/** One head's per-day share after its manual daily target only lowers it, never raises it. */
fun safeTodayHeadSharePaise(
    limitPaise: Long, remainingBeforeTodayPaise: Long, dailyTargetPaise: Long,
    adjusted: Boolean, daysInMonth: Int, daysLeft: Int
): Long {
    val divisor = (if (adjusted) daysLeft else daysInMonth).coerceAtLeast(1).toLong()
    val base = if (adjusted) remainingBeforeTodayPaise else limitPaise
    return (cappedDailyBasePaise(base, divisor, dailyTargetPaise) / divisor).coerceAtLeast(0L)
}

/** The effect a manual daily target has against a head's own share, for calm sheet feedback. */
fun dailyTargetEffectText(targetPaise: Long, sharePerDayPaise: Long): String = when {
    targetPaise < sharePerDayPaise -> BudgetCopy.DAILY_TARGET_LOWER_SHARE
    targetPaise > sharePerDayPaise -> BudgetCopy.DAILY_TARGET_ABOVE_SHARE
    else -> BudgetCopy.DAILY_TARGET_SAME_SHARE
}

/** Compact row note showing a head's standing daily target and whether it lowers the share. */
fun dailyTargetRowText(targetPaise: Long, sharePerDayPaise: Long): String =
    BudgetCopy.DAILY_TARGET_ROW_PREFIX + rupeesPaise(targetPaise) + BudgetCopy.DAILY_TARGET_SHARE_SUFFIX +
        if (targetPaise < sharePerDayPaise) BudgetCopy.DAILY_TARGET_LOWERS_SUFFIX
        else BudgetCopy.DAILY_TARGET_NO_CHANGE_SUFFIX

enum class SafeTodayCardKind { NO_BUDGET, NO_HEADS, READY }

data class SafeTodayCardState(
    val kind: SafeTodayCardKind,
    val amountText: String = "",
    val leftText: String = "",
    val over: Boolean = false,
    val formulaMath: String = "",
    val barFraction: Float = 0f,
    val headsZero: Boolean = false
) {
    val formulaLabel: String get() = if (formulaMath.isEmpty()) "" else "$formulaMath · How?"
}

/**
 * The one derivation both the card and the "How?" sheet read, so their numbers can never differ.
 */
fun safeTodayCardState(safe: SafeToday, adjusted: Boolean): SafeTodayCardState = when {
    !safe.hasBudget -> SafeTodayCardState(SafeTodayCardKind.NO_BUDGET)
    !safe.hasCountedHeads -> SafeTodayCardState(SafeTodayCardKind.NO_HEADS)
    else -> {
        val perDay = safe.perDayPaise(adjusted)
        val left = safe.leftPaise(adjusted)
        val over = left < 0L
        val fraction = when {
            over -> 1f
            perDay > 0L && safe.spentTodayPaise > 0L ->
                (safe.spentTodayPaise.toDouble() / perDay.toDouble()).coerceIn(0.0, 1.0).toFloat()
            else -> 0f
        }
        SafeTodayCardState(
            kind = SafeTodayCardKind.READY,
            amountText = rupeesPaise(perDay),
            leftText = leftTodayText(left),
            over = over,
            formulaMath = "${rupeesPaise(safe.basisPaise(adjusted))} ÷ ${safe.divisor(adjusted)}d",
            barFraction = fraction,
            headsZero = safe.nothingLeftInHeads
        )
    }
}

data class SafeTodayHow(
    val limitText: String,
    val remainingText: String,
    val plannedDivisionText: String,
    val plannedPerDayText: String,
    val plannedSpentTodayText: String,
    val plannedLeftText: String,
    val spentBeforeText: String,
    val adjustedDivisionText: String,
    val adjustedPerDayText: String,
    val adjustedSpentTodayText: String,
    val adjustedLeftText: String,
    val countedHeadsText: String
)

fun safeTodayHow(safe: SafeToday): SafeTodayHow {
    val plannedLeft = safe.leftPaise(false)
    val adjustedLeft = safe.leftPaise(true)
    val remaining = safe.basisPaise(true)
    val days = safe.divisor(false)
    val daysLeft = safe.divisor(true)
    return SafeTodayHow(
        limitText = rupeesPaise(safe.basisPaise(false)),
        remainingText = rupeesPaise(remaining),
        plannedDivisionText = "${rupeesPaise(safe.basisPaise(false))} ÷ ${days}d",
        plannedPerDayText = rupeesPaise(safe.perDayPaise(false)),
        plannedSpentTodayText = signedRupeesPaise(-safe.spentTodayPaise),
        plannedLeftText = leftTodayText(plannedLeft),
        spentBeforeText = signedRupeesPaise(-safe.spentBeforeTodayPaise),
        adjustedDivisionText = "${rupeesPaise(remaining)} ÷ ${daysLeft}d",
        adjustedPerDayText = rupeesPaise(safe.perDayPaise(true)),
        adjustedSpentTodayText = signedRupeesPaise(-safe.spentTodayPaise),
        adjustedLeftText = leftTodayText(adjustedLeft),
        countedHeadsText = if (safe.countedHeads.isEmpty()) "None" else safe.countedHeads.joinToString(", ")
    )
}
