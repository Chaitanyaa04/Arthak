package com.mtracker.app

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Pure credit-card statement engine.
 *
 * Statements are never stored: they are derived from the card's opening balance, its
 * transactions, and the versioned cycle settings. Payments are Transfers into the card and
 * are pooled oldest-first (opening balance, then each closed statement, then the open cycle).
 * The signed outstanding figure deliberately comes from [LedgerMath], so it can never drift
 * from the running balance shown everywhere else.
 */
object CardCycleMath {
    const val DAY_OF_MONTH = "DAY_OF_MONTH"
    const val DAYS_AFTER = "DAYS_AFTER"

    private const val EPS = 0.005
    private const val MAX_CYCLES = 480

    enum class Status { UNPAID, PARTLY_PAID, PAID }

    /** One payment portion applied to a statement, used by the statement sheet. */
    data class PaymentPart(
        val txnId: Long,
        val date: Long,
        val amount: Double,
        val fromAccountId: Long
    )

    data class Statement(
        val periodStart: Long,
        val periodEnd: Long,
        val dueDate: Long?,
        val billed: Double,
        val paid: Double,
        val remaining: Double,
        val status: Status,
        val paidOn: Long?,
        val minimumDue: Double?,
        val opening: Boolean,
        val label: String,
        val repayments: List<PaymentPart>,
        val notifyEnabled: Boolean,
        val notifyDaysBefore: Int
    )

    data class Bill(
        val accountId: Long,
        val hasCycle: Boolean,
        /** Oldest first: the opening balance (if any), then closed statements. */
        val statements: List<Statement>,
        /** Latest closed statement that actually billed something. */
        val previous: Statement?,
        /** Oldest still-unpaid closed statement, i.e. the most urgent due date. */
        val nextDue: Statement?,
        /** Purchases net of refunds in the cycle that has not closed yet, starting at zero. */
        val cycleSpend: Double,
        /** Current open cycle after pooled payments; can be negative when the card is in credit. */
        val unbilled: Double,
        /** Positive = you owe; negative = the card is in credit. */
        val outstanding: Double,
        val credit: Double,
        val paidTotal: Double,
        /** Sum of unpaid closed statements (the "Full bill" chip). */
        val closedRemaining: Double,
        val dueInDays: Long?
    )

    private fun r2(v: Double): Double = Math.round(v * 100.0) / 100.0

    private fun money(v: Double): String {
        val f = NumberFormat.getNumberInstance(Locale("en", "IN"))
        f.minimumFractionDigits = if (abs(v % 1.0) < 1e-9) 0 else 2
        f.maximumFractionDigits = 2
        return "₹" + f.format(abs(v))
    }

    private fun dateOf(ms: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    private fun millis(d: LocalDate, zone: ZoneId): Long =
        d.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun labelFor(close: LocalDate, today: LocalDate): String {
        val pattern = if (close.year == today.year) "MMM" else "MMM yyyy"
        return close.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)) + " statement"
    }

    private fun closeFor(month: YearMonth, setting: CardCycleSetting): LocalDate {
        val day = setting.statementDay.coerceIn(1, 31).coerceAtMost(month.lengthOfMonth())
        return month.atDay(day)
    }

    /**
     * The first saved setting also describes history that existed before it was entered.
     * A later change is forward-only for statements that had already closed: if the old rule
     * had already passed its close when the change was saved, that boundary stays. But when
     * the old close was still in the future, a new statement day that has already passed can
     * still own this month, so changing to the 13th on the 15th closes on the 13th.
     */
    private fun settingForMonth(
        settings: List<CardCycleSetting>,
        month: YearMonth,
        zone: ZoneId
    ): CardCycleSetting? {
        if (settings.isEmpty()) return null
        val sorted = settings.sortedBy { it.effectiveFrom }
        val monthEnd = millis(month.atEndOfMonth(), zone)
        var index = sorted.indexOfLast { it.effectiveFrom <= monthEnd }.let { if (it < 0) 0 else it }
        while (index > 0) {
            val chosen = sorted[index]
            if (millis(closeFor(month, chosen), zone) >= chosen.effectiveFrom) break
            val prev = sorted[index - 1]
            // No bill had closed under the previous rule before this change was saved,
            // so the new close may own the month even though its date has passed.
            if (millis(closeFor(month, prev), zone) >= chosen.effectiveFrom) break
            index--
        }
        return sorted[index]
    }

    private fun dueFor(close: LocalDate, setting: CardCycleSetting): LocalDate =
        if (setting.dueRule == DAY_OF_MONTH) {
            val day = setting.dueValue.coerceIn(1, 31)
            var next = close.withDayOfMonth(min(day, close.lengthOfMonth()))
            if (!next.isAfter(close)) {
                val after = close.plusMonths(1)
                next = after.withDayOfMonth(min(day, after.lengthOfMonth()))
            }
            next
        } else {
            close.plusDays(setting.dueValue.coerceIn(0, 400).toLong())
        }

    /** Net effect on the bill, excluding payments (which are transfers into the card). */
    private fun flow(t: Txn, accountId: Long): Double? = when {
        t.accountId == accountId -> when (t.type) {
            "EXPENSE", "PERSON_OUT", "TRANSFER" -> -t.amount
            "INCOME", "PERSON_IN" -> t.amount
            else -> 0.0
        }
        t.toAccountId == accountId && t.type == "TRANSFER" -> 0.0
        else -> null
    }

    private data class Bucket(
        val periodStart: Long,
        val periodEnd: Long,
        val dueDate: Long?,
        val billed: Double,
        val minimumDue: Double?,
        val opening: Boolean,
        val label: String,
        val notifyEnabled: Boolean,
        val notifyDaysBefore: Int,
        var paid: Double = 0.0,
        var paidOn: Long? = null,
        val parts: MutableList<PaymentPart> = mutableListOf()
    )

    fun calculate(
        account: Account,
        txns: List<Txn>,
        settings: List<CardCycleSetting>,
        metas: List<StatementMeta>,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): Bill {
        val own = settings.filter { it.accountId == account.id }.sortedBy { it.effectiveFrom }
        val ownMetas = metas.filter { it.accountId == account.id }
        val outstanding = r2(
            -(LedgerMath.balances(txns, listOf(account))[account.id] ?: account.openingBalance)
        )
        if (own.isEmpty()) {
            return Bill(account.id, false, emptyList(), null, null, 0.0, 0.0,
                outstanding, if (outstanding < 0) -outstanding else 0.0, 0.0, 0.0, null)
        }

        // Compare local dates, not timestamps: a purchase on the statement day at 2 pm still
        // belongs to that statement, not to the next open cycle.
        val flows = txns.mapNotNull { t -> flow(t, account.id)?.let { t to it } }
            .filter { abs(it.second) > EPS }
            .map { Triple(it.first, it.second, dateOf(it.first.date, zone)) }
        val payments = txns
            .filter { it.type == "TRANSFER" && it.toAccountId == account.id }
            .sortedWith(compareBy({ it.date }, { it.id }))

        val buckets = mutableListOf<Bucket>()
        val openingDebt = r2(-account.openingBalance)
        if (abs(openingDebt) > EPS) {
            buckets += Bucket(
                0L, 0L, null, openingDebt, null, true, "Opening balance",
                false, 0
            )
        }

        val earliest = flows.minOfOrNull { it.first.date }
        var previousCloseDate: LocalDate? = null
        if (earliest != null) {
            var month = YearMonth.from(dateOf(earliest, zone))
            val lastMonth = YearMonth.from(today)
            var generated = 0
            while (!month.isAfter(lastMonth) && generated++ < MAX_CYCLES) {
                val setting = settingForMonth(own, month, zone)
                if (setting != null) {
                    val close = closeFor(month, setting)
                    if (close.isAfter(today)) break
                    val prev = previousCloseDate
                    val net = r2(-flows.filter { (prev == null || it.third.isAfter(prev)) && !it.third.isAfter(close) }
                        .sumOf { it.second })
                    if (abs(net) > EPS) {
                        val due = dueFor(close, setting)
                        buckets += Bucket(
                            prev?.plusDays(1)?.let { millis(it, zone) } ?: 0L,
                            millis(close, zone),
                            millis(due, zone),
                            net,
                            ownMetas.firstOrNull { it.periodEnd == millis(close, zone) }?.minimumDue,
                            false,
                            labelFor(close, today),
                            setting.notifyEnabled,
                            setting.notifyDaysBefore.coerceIn(0, 60)
                        )
                    }
                    previousCloseDate = close
                }
                month = month.plusMonths(1)
            }
        }

        val lastClose = previousCloseDate
        val unbilledNet = r2(-flows.filter { lastClose == null || it.third.isAfter(lastClose) }
            .sumOf { it.second })

        // Pooled payments, oldest bucket first. The cursor carries across buckets so one
        // payment can clear several statements and the last one records its date.
        var pi = 0
        var used = 0.0
        for (b in buckets) {
            if (b.billed <= EPS) continue
            var need = b.billed
            while (need > EPS && pi < payments.size) {
                val p = payments[pi]
                val available = r2(p.amount - used)
                if (available <= EPS) {
                    pi++
                    used = 0.0
                    continue
                }
                val take = r2(minOf(need, available))
                b.paid = r2(b.paid + take)
                b.parts += PaymentPart(p.id, p.date, take, p.accountId)
                need = r2(need - take)
                used = r2(used + take)
                if (need <= EPS) {
                    b.paidOn = p.date
                    break
                }
                if (used >= p.amount - EPS) {
                    pi++
                    used = 0.0
                }
            }
        }

        val totalPaid = r2(payments.sumOf { it.amount })
        val allocated = r2(buckets.sumOf { it.paid })
        val leftover = r2((totalPaid - allocated).coerceAtLeast(0.0))
        // A refund-heavy closed cycle is a credit, not a payable bill. Carry it forward so
        // "unpaid bills + this cycle" still matches the running balance exactly.
        val closedCredit = r2(buckets.sumOf { if (it.billed < -EPS) -it.billed else 0.0 })
        val unbilled = r2(unbilledNet - leftover - closedCredit)

        val statements = buckets.map { b ->
            val remaining = r2(b.billed - b.paid)
            val status = when {
                b.billed <= EPS -> Status.PAID
                b.paid >= b.billed - EPS -> Status.PAID
                b.paid > EPS -> Status.PARTLY_PAID
                else -> Status.UNPAID
            }
            Statement(
                periodStart = b.periodStart,
                periodEnd = b.periodEnd,
                dueDate = b.dueDate,
                billed = b.billed,
                paid = b.paid,
                remaining = remaining,
                status = status,
                paidOn = if (status == Status.PAID) b.paidOn else null,
                minimumDue = b.minimumDue,
                opening = b.opening,
                label = b.label,
                repayments = b.parts.toList(),
                notifyEnabled = b.notifyEnabled,
                notifyDaysBefore = b.notifyDaysBefore
            )
        }

        val previous = statements.lastOrNull { !it.opening && it.billed > EPS }
        val nextDue = statements
            .filter { !it.opening && it.remaining > EPS && it.dueDate != null }
            .minByOrNull { it.dueDate ?: Long.MAX_VALUE }
        val dueInDays = nextDue?.dueDate?.let { ChronoUnit.DAYS.between(today, dateOf(it, zone)) }
        val closedRemaining = r2(statements.filter { it.remaining > EPS }.sumOf { it.remaining })

        return Bill(
            accountId = account.id,
            hasCycle = true,
            statements = statements,
            previous = previous,
            nextDue = nextDue,
            cycleSpend = if (unbilledNet > EPS) unbilledNet else 0.0,
            unbilled = unbilled,
            outstanding = outstanding,
            credit = if (outstanding < 0) r2(-outstanding) else 0.0,
            paidTotal = totalPaid,
            closedRemaining = closedRemaining,
            dueInDays = dueInDays
        )
    }

    /** One calm line for the Transfer sheet; amount is the currently typed payment. */
    fun previewPayment(bill: Bill, amount: Double): String {
        if (amount <= EPS) return "Enter an amount"
        if (bill.outstanding <= EPS) return "Adds ${money(amount)} credit"
        if (amount >= bill.outstanding - EPS) {
            val extra = r2(amount - bill.outstanding)
            return if (extra > EPS) "Clears all bills · ${money(extra)} credit" else "Clears all bills"
        }
        val buckets = mutableListOf<Pair<String, Double>>()
        bill.statements.filter { it.remaining > EPS }.forEach { buckets += it.label to it.remaining }
        if (bill.unbilled > EPS) buckets += "this cycle" to bill.unbilled
        if (buckets.isEmpty()) return "Adds ${money(amount)} credit"
        var left = amount
        var cleared: String? = null
        for ((label, remaining) in buckets) {
            if (left >= remaining - EPS) {
                left = r2(left - remaining)
                cleared = label
            } else {
                val still = r2(remaining - left)
                return if (cleared == null) "Partly pays $label · ${money(still)} remaining"
                else "Clears $cleared · ${money(still)} left on $label"
            }
        }
        return if (cleared != null) "Clears $cleared" else "Enter an amount"
    }

    /** The statement close currently open, useful when scheduling the next reminder. */
    fun nextUnpaid(bill: Bill): Statement? = bill.nextDue
}
