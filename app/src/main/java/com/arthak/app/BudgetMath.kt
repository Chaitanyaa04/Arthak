package com.arthak.app

import kotlin.math.roundToLong

/** Money is kept in paise so a daily share never drifts by a rounding error. */
fun toPaise(v: Double): Long = (v * 100.0).roundToLong()

fun fromPaise(p: Long): Double = p / 100.0

/** Planned heads that count in Safe today: no monthly-only heads, no Bills, no excluded heads. */
fun countedSafeHeads(heads: List<MonthHead>, monthlyOnly: Set<String>): List<MonthHead> =
    heads.filter {
        it.role == BudgetRole.PLANNED && !it.excluded && it.amount > 0.0 && it.name !in monthlyOnly
    }

/** One counted head's balance and spend, used by the Safe today card and the Day tab. */
data class SafeTodayHead(
    val name: String,
    val limitPaise: Long,
    val spentBeforeTodayPaise: Long,
    val spentTodayPaise: Long,
    /** Limit minus spend before today; negative when this head is already over its Limit. */
    val remainingPaise: Long
) {
    /** Limit minus all spend in this head this month, including today. */
    fun remainingTodayPaise(): Long = remainingPaise - spentTodayPaise
}

/**
 * The honest "safe to spend today" number, built only from the Limit heads selected for it.
 *
 * Planned spreads the selected heads' full Limits across the days in the month. Adjusted adds
 * up what is left in those heads after earlier spending and spreads that over the days still to
 * come. Bills, Everything else, uncounted heads and the rest of the monthly budget never change
 * the number.
 *
 * Spending only counts for counted heads, so a big one-off purchase in an Open head cannot
 * silently eat the allowance. Refunds reduce that spend; commitment-settling rows never do.
 */
data class SafeToday(
    val budgetPaise: Long,
    /** Sum of the selected heads' Limits. */
    val limitPaise: Long,
    /** Sum of what is left in the selected heads before today, never below zero. */
    val remainingBeforeTodayPaise: Long,
    val spentBeforeTodayPaise: Long,
    val spentTodayPaise: Long,
    val daysInMonth: Int,
    val daysLeft: Int,
    val plannedPaise: Long,
    val adjustedPaise: Long,
    val heads: List<SafeTodayHead>
) {
    val hasBudget: Boolean get() = budgetPaise > 0L
    val hasCountedHeads: Boolean get() = heads.isNotEmpty()
    val countedHeads: List<String> get() = heads.map { it.name }
    val nothingLeftInHeads: Boolean get() = remainingBeforeTodayPaise == 0L

    fun perDayPaise(adjusted: Boolean): Long = if (adjusted) adjustedPaise else plannedPaise

    /** The amount divided by the day count, shown beside the number and in the "How?" sheet. */
    fun basisPaise(adjusted: Boolean): Long =
        if (adjusted) remainingBeforeTodayPaise else limitPaise

    fun divisor(adjusted: Boolean): Int = if (adjusted) daysLeft else daysInMonth

    /** What is left today after spending logged today. */
    fun leftPaise(adjusted: Boolean): Long = perDayPaise(adjusted) - spentTodayPaise
}

/**
 * @param spentBeforeTodayByHead net spend this month before today, counted heads only.
 * @param spentTodayByHead net spend today, counted heads only.
 */
fun safeToday(
    budget: Double,
    heads: List<MonthHead>,
    monthlyOnly: Set<String>,
    spentBeforeTodayByHead: Map<String, Double>,
    spentTodayByHead: Map<String, Double>,
    daysInMonth: Int,
    dayOfMonth: Int
): SafeToday {
    val counted = countedSafeHeads(heads, monthlyOnly)

    val days = daysInMonth.coerceAtLeast(1)
    val day = if (dayOfMonth <= 0) 1 else dayOfMonth.coerceAtMost(days)
    val daysLeft = (days - day + 1).coerceAtLeast(1)

    // Each selected head keeps its own balance and spend. The total divided by days is the sum
    // of those balances, never the whole monthly budget or money outside the selected heads.
    val rows = counted.map { head ->
        val limit = toPaise(head.amount)
        val before = toPaise(spentBeforeTodayByHead[head.name] ?: 0.0)
        val today = toPaise(spentTodayByHead[head.name] ?: 0.0)
        SafeTodayHead(
            name = head.name,
            limitPaise = limit,
            spentBeforeTodayPaise = before,
            spentTodayPaise = today,
            remainingPaise = limit - before
        )
    }
    val limitTotal = rows.sumOf { it.limitPaise }
    val spentBefore = rows.sumOf { it.spentBeforeTodayPaise }
    val spentToday = rows.sumOf { it.spentTodayPaise }
    val remainingTotal = rows.sumOf { it.remainingPaise }.coerceAtLeast(0L)

    val budgetPaise = toPaise(budget).coerceAtLeast(0L)
    val planned = limitTotal / days
    val adjusted = remainingTotal / daysLeft

    return SafeToday(
        budgetPaise = budgetPaise,
        limitPaise = limitTotal,
        remainingBeforeTodayPaise = remainingTotal,
        spentBeforeTodayPaise = spentBefore,
        spentTodayPaise = spentToday,
        daysInMonth = days,
        daysLeft = daysLeft,
        plannedPaise = planned,
        adjustedPaise = adjusted,
        heads = rows
    )
}

/**
 * Net spend per counted head for [from, to). Refunds subtract; rows that settle a commitment
 * are skipped because Bills are handled separately.
 */
fun safeTodaySpendByHead(
    txns: List<Txn>, from: Long, to: Long, heads: List<MonthHead>, monthlyOnly: Set<String>
): Map<String, Double> {
    val names = countedSafeHeads(heads, monthlyOnly).map { it.name }.toSet()
    return txns.asSequence()
        .filter {
            it.type == "EXPENSE" && !it.excludeFromBudget && it.date in from until to &&
                it.category in names && !(it.commitmentId != 0L && !it.commitmentOptOut)
        }
        .groupBy { it.category }
        .mapValues { row -> row.value.sumOf { if (it.isRefund) -it.myAmount else it.myAmount } }
}
