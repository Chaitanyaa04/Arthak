package com.mtracker.app

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.max

/**
 * The Committed / Planned / Open model, as pure maths.
 *
 * One monthly budget B is split three ways:
 *  - Committed: a known amount for the month, optionally due on a day.
 *  - Planned: a cap the user sets for a head.
 *  - Open: everything left (B - committed - planned - planned overflow).
 *
 * Only real spending counts: expenses, on their purchase date, minus refunds. Income,
 * transfers, people rows and card repayments never move these numbers.
 */

private val MONTH_KEY = DateTimeFormatter.ofPattern("yyyy-MM")

fun monthKey(d: LocalDate = LocalDate.now()): String = MONTH_KEY.format(d)

fun monthKeyOf(dateMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    MONTH_KEY.format(java.time.Instant.ofEpochMilli(dateMs).atZone(zone).toLocalDate())

fun monthLabel(key: String): String = runCatching {
    val ym = YearMonth.parse(key)
    ym.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) + " " + ym.year
}.getOrDefault(key)

enum class CommitmentStatus { PENDING, PARTLY_SETTLED, SETTLED }

data class MonthHead(
    val name: String,
    val role: String = BudgetRole.OPEN,
    /** The planned cap or the committed amount carried by this head. */
    val amount: Double = 0.0,
    val dueDay: Int = 0,
    val excluded: Boolean = false,
    val icon: String = ""
)

data class MonthCommitment(
    val id: Long,
    val name: String,
    val month: String,
    val amount: Double,
    val dueDay: Int = 0
)

data class HeadMonth(
    val head: MonthHead,
    /** Net spend in this head this month: expenses minus refunds. */
    val spent: Double = 0.0,
    val commitment: MonthCommitment? = null,
    /** Expenses that settle this month's commitment, net of refunds. */
    val paid: Double = 0.0,
    val status: CommitmentStatus = CommitmentStatus.PENDING,
    val unpaid: Double = 0.0
) {
    val cap: Double get() = head.amount
    val over: Boolean get() = head.role == BudgetRole.PLANNED && cap > 0.0 && spent > cap
    val fraction: Double get() = if (cap > 0.0) (spent / cap).coerceAtLeast(0.0) else 0.0
}

data class MonthlyBudget(
    val month: String,
    val budget: Double,
    val totalSpent: Double,
    val committedTotal: Double,
    val plannedTotal: Double,
    val plannedOverflow: Double,
    val openPool: Double,
    val unpaidCommitted: Double,
    val remaining: Double,
    val yoursToSpend: Double,
    val daysInMonth: Int,
    val daysLeft: Int,
    val dayOfMonth: Int,
    val adjustedSafe: Double,
    val evenSafe: Double,
    val committedRows: List<HeadMonth>,
    val plannedRows: List<HeadMonth>,
    val openRows: List<HeadMonth>
) {
    val hasBudget: Boolean get() = budget > 0.0
    val setAside: Double get() = unpaidCommitted
    val openSpent: Double get() = openRows.sumOf { it.spent }
}

fun commitmentStatus(amount: Double, paid: Double): CommitmentStatus = when {
    paid >= amount - 0.004 -> CommitmentStatus.SETTLED
    paid > 0.004 -> CommitmentStatus.PARTLY_SETTLED
    else -> CommitmentStatus.PENDING
}

/**
 * @param budget the one monthly budget B; 0 means "not set yet".
 * @param heads every expense head with its role and amount.
 * @param commitments this month's commitment rows, keyed by head name.
 * @param spentByHead net spend for the month; refunds already subtract.
 * @param settledByHead net spend linked to its commitment; "Not this commitment" rows are absent.
 */
fun monthlyBudget(
    month: String,
    budget: Double,
    heads: List<MonthHead>,
    commitments: Map<String, MonthCommitment>,
    spentByHead: Map<String, Double>,
    settledByHead: Map<String, Double> = spentByHead,
    today: LocalDate = LocalDate.now()
): MonthlyBudget {
    val tracked = heads.filterNot { it.excluded }
    val committedHeads = tracked.filter { it.role == BudgetRole.COMMITTED }
    val plannedHeads = tracked.filter { it.role == BudgetRole.PLANNED }
    val openHeads = tracked.filter { it.role == BudgetRole.OPEN }

    val committedRows = committedHeads.map { head ->
        val c = commitments[head.name]
        val amount = c?.amount ?: head.amount
        val paid = settledByHead[head.name] ?: 0.0
        HeadMonth(
            head = head.copy(amount = amount), spent = paid, commitment = c, paid = paid,
            status = commitmentStatus(amount, paid), unpaid = max(0.0, amount - paid)
        )
    }.sortedWith(compareBy<HeadMonth> { it.status == CommitmentStatus.SETTLED }
        .thenBy { if (it.head.dueDay in 1..31) it.head.dueDay else 32 }
        .thenByDescending { it.unpaid })

    val plannedRows = plannedHeads.map { head ->
        HeadMonth(head = head, spent = spentByHead[head.name] ?: 0.0)
    }.sortedByDescending { it.spent }

    val openRows = openHeads.map { head ->
        HeadMonth(head = head, spent = spentByHead[head.name] ?: 0.0)
    }.filter { it.spent != 0.0 }.sortedByDescending { it.spent }

    val committedTotal = committedRows.sumOf { it.head.amount }
    val plannedTotal = plannedRows.sumOf { it.head.amount }
    val plannedOverflow = plannedRows.sumOf { max(0.0, it.spent - it.head.amount) }
    val openPool = budget - committedTotal - plannedTotal - plannedOverflow
    val unpaidCommitted = committedRows.sumOf { it.unpaid }
    val totalSpent = spentByHead.values.sum()
    val remaining = budget - totalSpent
    val yoursToSpend = remaining - unpaidCommitted

    val daysInMonth = YearMonth.from(today).lengthOfMonth()
    val dayOfMonth = today.dayOfMonth.coerceIn(1, daysInMonth)
    val daysLeft = (daysInMonth - dayOfMonth + 1).coerceAtLeast(1)

    return MonthlyBudget(
        month = month,
        budget = budget,
        totalSpent = totalSpent,
        committedTotal = committedTotal,
        plannedTotal = plannedTotal,
        plannedOverflow = plannedOverflow,
        openPool = openPool,
        unpaidCommitted = unpaidCommitted,
        remaining = remaining,
        yoursToSpend = yoursToSpend,
        daysInMonth = daysInMonth,
        daysLeft = daysLeft,
        dayOfMonth = dayOfMonth,
        adjustedSafe = if (daysLeft > 0) yoursToSpend / daysLeft else 0.0,
        evenSafe = if (daysInMonth > 0) (budget - committedTotal) / daysInMonth else 0.0,
        committedRows = committedRows,
        plannedRows = plannedRows,
        openRows = openRows
    )
}

/**
 * The one-time seed for B on upgrade. An explicit overall value wins; otherwise the planned
 * caps plus last month's real Open-head spending, rounded up to a calm 500.
 */
fun seedMonthlyBudget(overall: Double?, monthlyCapSum: Double, openSpendLastMonth: Double): Double {
    if (overall != null && overall > 0.0) return overall
    return roundUpTo500(max(0.0, monthlyCapSum) + max(0.0, openSpendLastMonth))
}

fun roundUpTo500(v: Double): Double = if (v <= 0.0) 0.0 else ceil(v / 500.0) * 500.0

/** Can these allocations fit inside B? Saving is blocked when they cannot. */
fun allocationsFit(budget: Double, committed: Double, planned: Double): Boolean =
    budget <= 0.0 || committed + planned <= budget + 0.004

/** A commitment is due on [dueDay]; remind [daysBefore] days ahead. */
fun dueSoon(dueDay: Int, today: LocalDate, daysBefore: Int = 2): Boolean {
    if (dueDay !in 1..31) return false
    val last = today.lengthOfMonth()
    val due = today.withDayOfMonth(dueDay.coerceAtMost(last))
    return java.time.temporal.ChronoUnit.DAYS.between(today, due) == daysBefore.toLong()
}

/** Which nudge a planned head has crossed: 80, 100, or none. */
fun nudgeThreshold(spent: Double, cap: Double): Int? = when {
    cap <= 0.0 -> null
    spent >= cap - 0.004 -> 100
    spent >= cap * 0.8 -> 80
    else -> null
}

// ---------- shared UI inputs ----------

/** Every expense head with the amount its role carries. */
fun budgetHeads(categories: List<Category>, budgets: List<Budget>): List<MonthHead> {
    val amounts = budgets.associate { it.name to it.amount }
    return categories.filter { it.kind == "EXPENSE" }.map { c ->
        val amount = amounts[c.name] ?: 0.0
        // A cap or commitment with no amount is simply Open.
        val role = if (c.budgetRole != BudgetRole.OPEN && amount <= 0.0) BudgetRole.OPEN else c.budgetRole
        MonthHead(
            name = c.name, role = role, amount = amount,
            dueDay = c.dueDay, excluded = c.budgetExcluded, icon = c.icon
        )
    }
}

/** Net spend per head for [from, to): expenses minus refunds. Excluded heads never count. */
fun budgetSpentByHead(
    txns: List<Txn>, from: Long, to: Long, heads: List<MonthHead>
): Map<String, Double> {
    val excluded = heads.asSequence().filter { it.excluded }.map { it.name }.toSet()
    return txns.asSequence()
        .filter { it.type == "EXPENSE" && !it.excludeFromBudget && it.date in from until to && it.category !in excluded }
        .groupBy { it.category }
        .mapValues { row -> row.value.sumOf { if (it.isRefund) -it.myAmount else it.myAmount } }
}

/** Only entries that still settle their commitment; "Not this commitment" rows are left out. */
fun budgetSettledByHead(
    txns: List<Txn>, from: Long, to: Long, heads: List<MonthHead>
): Map<String, Double> {
    val committed = heads.asSequence().filter { it.role == BudgetRole.COMMITTED && !it.excluded }
        .map { it.name }.toSet()
    return txns.asSequence()
        .filter {
            it.type == "EXPENSE" && !it.excludeFromBudget && !it.commitmentOptOut &&
                it.date in from until to && it.category in committed
        }
        .groupBy { it.category }
        .mapValues { row -> row.value.sumOf { if (it.isRefund) -it.myAmount else it.myAmount } }
}

fun budgetCommitments(commitments: List<Commitment>, month: String): Map<String, MonthCommitment> =
    commitments.filter { it.month == month }
        .associate { it.name to MonthCommitment(it.id, it.name, it.month, it.amount, it.dueDay) }

/** The one call both Home and Budgets use, so the two can never disagree. */
fun budgetSummary(
    budget: Double,
    heads: List<MonthHead>,
    commitments: List<Commitment>,
    txns: List<Txn>,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): MonthlyBudget {
    val month = monthKey(now)
    val from = now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val to = now.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return monthlyBudget(
        month = month,
        budget = budget,
        heads = heads,
        commitments = budgetCommitments(commitments, month),
        spentByHead = budgetSpentByHead(txns, from, to, heads),
        settledByHead = budgetSettledByHead(txns, from, to, heads),
        today = now
    )
}

/** Last full month's spend per head, used only for calm suggestions. */
fun previousMonthSpendByHead(
    txns: List<Txn>, heads: List<MonthHead>, now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): Map<String, Double> {
    val start = now.withDayOfMonth(1).minusMonths(1)
    val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return budgetSpentByHead(txns, from, to, heads)
}

fun statusLabel(status: CommitmentStatus): String = when (status) {
    CommitmentStatus.PENDING -> "Pending"
    CommitmentStatus.PARTLY_SETTLED -> "Partly settled"
    CommitmentStatus.SETTLED -> "Settled"
}

/** "Due in 2 days" / "Due today" / "Overdue" for this month's due day. */
fun dueLabel(dueDay: Int, now: LocalDate = LocalDate.now()): String? {
    if (dueDay !in 1..31) return null
    val due = now.withDayOfMonth(dueDay.coerceAtMost(now.lengthOfMonth()))
    val days = java.time.temporal.ChronoUnit.DAYS.between(now, due)
    return when {
        days < 0L -> "Overdue"
        days == 0L -> "Due today"
        days == 1L -> "Due tomorrow"
        else -> "Due in $days days"
    }
}
