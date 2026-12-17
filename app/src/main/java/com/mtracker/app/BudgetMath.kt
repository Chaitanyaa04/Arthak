package com.mtracker.app

import kotlin.math.roundToLong

/** Money is kept in paise so a daily share never drifts by a rounding error. */
fun toPaise(v: Double): Long = (v * 100.0).roundToLong()

fun fromPaise(p: Long): Double = p / 100.0

/** Planned heads that count in Safe today: no monthly-only heads, no Bills, no excluded heads. */
fun countedSafeHeads(heads: List<MonthHead>, monthlyOnly: Set<String>): List<MonthHead> =
    heads.filter {
        it.role == BudgetRole.PLANNED && !it.excluded && it.amount > 0.0 && it.name !in monthlyOnly
    }

/**
 * The honest "safe to spend today" number.
 *
 * Planned is simply the monthly budget spread evenly across the month. Adjusted reserves the
 * month's Bills first and spreads what is left after earlier spending across the days still to
 * come. No per-head daily cap or limit is subtracted.
 *
 * Spending only counts for counted heads, so a big one-off purchase in an Open head cannot
 * silently eat the allowance. Refunds reduce that spend; commitment-settling rows never do.
 */
data class SafeToday(
    val budgetPaise: Long,
    val committedPaise: Long,
    /** Monthly budget minus Bills; the base that earlier spending reduces in Adjusted. */
    val everydayPaise: Long,
    val spentBeforeTodayPaise: Long,
    val spentTodayPaise: Long,
    val daysInMonth: Int,
    val daysLeft: Int,
    val plannedPaise: Long,
    val adjustedPaise: Long,
    val countedHeads: List<String>
) {
    val hasBudget: Boolean get() = budgetPaise > 0L
    val hasCountedHeads: Boolean get() = countedHeads.isNotEmpty()

    fun perDayPaise(adjusted: Boolean): Long = if (adjusted) adjustedPaise else plannedPaise

    /** The amount divided by the day count, shown beside the number and in the "How?" sheet. */
    fun basisPaise(adjusted: Boolean): Long =
        if (adjusted) maxOf(0L, everydayPaise - spentBeforeTodayPaise) else budgetPaise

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
    val countedNames = counted.map { it.name }
    val countedSet = countedNames.toSet()

    val committed = heads.asSequence()
        .filter { it.role == BudgetRole.COMMITTED && !it.excluded }
        .sumOf { toPaise(it.amount) }

    val budgetPaise = toPaise(budget).coerceAtLeast(0L)
    val afterBills = (budgetPaise - committed).coerceAtLeast(0L)
    val spentBefore = countedSet.sumOf { toPaise(spentBeforeTodayByHead[it] ?: 0.0) }
    val spentToday = countedSet.sumOf { toPaise(spentTodayByHead[it] ?: 0.0) }

    val days = daysInMonth.coerceAtLeast(1)
    val day = if (dayOfMonth <= 0) 1 else dayOfMonth.coerceAtMost(days)
    val daysLeft = (days - day + 1).coerceAtLeast(1)

    // Planned comes straight from the monthly budget; Adjusted spends what is left for the
    // remaining days after Bills and earlier spending.
    val planned = budgetPaise / days
    val adjusted = maxOf(0L, afterBills - spentBefore) / daysLeft

    return SafeToday(
        budgetPaise = budgetPaise,
        committedPaise = committed,
        everydayPaise = afterBills,
        spentBeforeTodayPaise = spentBefore,
        spentTodayPaise = spentToday,
        daysInMonth = days,
        daysLeft = daysLeft,
        plannedPaise = planned,
        adjustedPaise = adjusted,
        countedHeads = countedNames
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
