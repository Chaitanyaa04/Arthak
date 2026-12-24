package com.arthak.app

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
    val unpaid: Double = 0.0,
    /** Standing ceiling for a bill head (its monthly maximum); 0 for non-bill rows. */
    val ceiling: Double = 0.0,
    /** Unused part of the ceiling returned to Flexible balance once this month's bill settled. */
    val released: Double = 0.0,
    /** Amount paid above the ceiling, covered from Flexible balance once this month's bill settled. */
    val overage: Double = 0.0
) {
    val cap: Double get() = head.amount
    val over: Boolean get() = head.role == BudgetRole.PLANNED && cap > 0.0 && spent > cap
    val fraction: Double get() = if (cap > 0.0) (spent / cap).coerceAtLeast(0.0) else 0.0
    /** A settled bill month that paid below its standing ceiling, so part of the ceiling was freed. */
    val settledBelowCeiling: Boolean get() = status == CommitmentStatus.SETTLED && released > 0.004
    /** True when this month was explicitly settled below its ceiling and can be put back to pending. */
    val canReopen: Boolean
        get() = commitment != null && ceiling > 0.004 && commitment.amount < ceiling - 0.004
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
    val daysInMonth: Int,
    val daysLeft: Int,
    val dayOfMonth: Int,
    val committedRows: List<HeadMonth>,
    val plannedRows: List<HeadMonth>,
    val openRows: List<HeadMonth>
) {
    val hasBudget: Boolean get() = budget > 0.0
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
        val ceiling = round2(head.amount)
        // Each month's row starts at the standing ceiling. Settling full & final below it lowers
        // only that month's row to the actual paid amount, so the unused part returns to Flexible
        // balance while the standing ceiling stays put for next month.
        val scheduled = round2(c?.amount ?: ceiling)
        val paid = settledByHead[head.name] ?: 0.0
        val baseStatus = commitmentStatus(scheduled, paid)
        val lowered = scheduled < ceiling - 0.004
        val status: CommitmentStatus
        val effective: Double
        if (baseStatus == CommitmentStatus.SETTLED) {
            status = CommitmentStatus.SETTLED
            // A settled month counts what was actually paid: anything above the ceiling is
            // covered from Flexible balance, anything below frees the rest of the ceiling.
            effective = max(scheduled, paid)
        } else if (lowered) {
            // A month settled below its ceiling that later fell back (for example after a
            // refund) reserves the full ceiling again until it is settled once more.
            status = commitmentStatus(ceiling, paid)
            effective = ceiling
        } else {
            status = baseStatus
            effective = scheduled
        }
        val released = if (status == CommitmentStatus.SETTLED) max(0.0, ceiling - paid) else 0.0
        val overage = if (status == CommitmentStatus.SETTLED) max(0.0, paid - ceiling) else 0.0
        HeadMonth(
            head = head.copy(amount = round2(effective)), spent = paid, commitment = c, paid = paid,
            status = status, unpaid = if (status == CommitmentStatus.SETTLED) 0.0 else max(0.0, effective - paid),
            ceiling = ceiling, released = round2(released), overage = round2(overage)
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
        daysInMonth = daysInMonth,
        daysLeft = daysLeft,
        dayOfMonth = dayOfMonth,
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

fun roundUpTo100(v: Double): Double = if (v <= 0.0) 0.0 else ceil(v / 100.0) * 100.0

/**
 * The save rule for the monthly budget: only the number itself is validated. Bills & dues and
 * Spending caps may already add up to more than this; the Budget screen shows that calmly and
 * never blocks. Returns null when the budget is cleared (zero).
 */
fun cleanOverallBudget(amount: Double): Double? {
    require(amount.isFinite() && amount >= 0.0) { "Enter a valid budget." }
    val clean = Math.round(amount.coerceAtMost(1_000_000_000.0) * 100.0) / 100.0
    return if (clean <= 0.0) null else clean
}

// Budgets never block saving on Bills & dues + Spending caps above B. monthSplit() reports that
// calmly as an over-budget bar and a recovery card instead.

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

/**
 * The one rule for rows that make up a budget head's Spent: an expense inside [from, to)
 * whose head is not excluded. Income, transfers, people rows and excluded-from-budget rows
 * never count. Refunds are expenses too and subtract in [signedSpend].
 */
fun countsTowardBudget(t: Txn, from: Long, to: Long, excludedHeads: Set<String>): Boolean =
    t.type == "EXPENSE" && !t.excludeFromBudget && t.date in from until to && t.category !in excludedHeads

private fun signedSpend(t: Txn): Double = if (t.isRefund) -t.myAmount else t.myAmount

/** Net spend per head for [from, to): expenses minus refunds. Excluded heads never count. */
fun budgetSpentByHead(
    txns: List<Txn>, from: Long, to: Long, heads: List<MonthHead>
): Map<String, Double> {
    val excluded = heads.asSequence().filter { it.excluded }.map { it.name }.toSet()
    return txns.asSequence()
        .filter { countsTowardBudget(it, from, to, excluded) }
        .groupBy { it.category }
        .mapValues { row -> row.value.sumOf { signedSpend(it) } }
}

/** Hidden correction: "Not part of this bill" rows are left out, so only real payments settle. */
fun budgetSettledByHead(
    txns: List<Txn>, from: Long, to: Long, heads: List<MonthHead>
): Map<String, Double> {
    val excluded = heads.asSequence().filter { it.excluded }.map { it.name }.toSet()
    val committed = heads.asSequence().filter { it.role == BudgetRole.COMMITTED && !it.excluded }
        .map { it.name }.toSet()
    return txns.asSequence()
        .filter {
            countsTowardBudget(it, from, to, excluded) &&
                it.category in committed && !it.commitmentOptOut
        }
        .groupBy { it.category }
        .mapValues { row -> row.value.sumOf { signedSpend(it) } }
}

/**
 * Entries that make up one head's Spent for [from, to). Pass [head] as "" (or null) for the
 * Open group, which includes only expense rows from Open, non-excluded heads.
 */
fun budgetHeadEntries(
    txns: List<Txn>, head: String?, from: Long, to: Long, heads: List<MonthHead>
): List<Txn> {
    val excluded = heads.asSequence().filter { it.excluded }.map { it.name }.toSet()
    val isOpenGroup = head.isNullOrEmpty()
    val openNames = heads.asSequence()
        .filter { it.role == BudgetRole.OPEN && !it.excluded }
        .map { it.name }.toSet()
    return txns.filter { t ->
        countsTowardBudget(t, from, to, excluded) &&
            if (isOpenGroup) t.category in openNames else t.category == head
    }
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

/**
 * Today's Safe today number, built from the same heads and monthly-only choice as Budgets so
 * Home and the Day tab can never disagree.
 */
fun safeTodaySummary(
    budget: Double,
    heads: List<MonthHead>,
    monthlyOnly: Set<String>,
    txns: List<Txn>,
    now: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    dailyLimits: List<DailyLimit> = emptyList()
): SafeToday {
    val monthStart = now.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val todayStart = now.atStartOfDay(zone).toInstant().toEpochMilli()
    val tomorrowStart = now.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return safeToday(
        budget = budget,
        heads = heads,
        monthlyOnly = monthlyOnly,
        spentBeforeTodayByHead = safeTodaySpendByHead(txns, monthStart, todayStart, heads, monthlyOnly),
        spentTodayByHead = safeTodaySpendByHead(txns, todayStart, tomorrowStart, heads, monthlyOnly),
        daysInMonth = now.lengthOfMonth(),
        dayOfMonth = now.dayOfMonth,
        dailyLimits = dailyLimitsForMonth(dailyLimits, monthKey(now))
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
