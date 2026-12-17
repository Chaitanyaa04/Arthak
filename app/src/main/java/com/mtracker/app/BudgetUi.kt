package com.mtracker.app

import kotlin.math.max

/**
 * Every visible label for the Budget screen, the head editor and the Day tab lives here so one
 * unit test can lint the wording. Banned words: pool, allocation, exceeding, commitment.
 */
object BudgetCopy {
    const val DAY = "Day"
    const val MONTH = "Month"

    const val MONTHLY_BUDGET = "Monthly budget"
    const val SAFE_TODAY = "Safe today"
    const val BILLS = "Bills"
    const val LIMITS = "Limits"
    const val EVERYTHING_ELSE = "Everything else"

    const val NOT_SET_YET = "Not set yet"
    const val NO_BUDGET_HELP = "Every head stays in Everything else until you set a Bill or Limit."
    const val SET_MONTHLY_BUDGET = "Set your monthly budget"
    const val REVIEW_MONTHLY_BUDGET = "Review your monthly budget"
    const val NO_LIMITS_YET = "No limits yet"
    const val NO_LIMITS_HELP = "Set a limit for heads you can predict. The rest stays in Everything else."
    const val EVERYTHING_ELSE_DETAIL = "What is left after Bills and Limits"
    const val EVERYTHING_ELSE_NO_BUDGET = "Set a monthly budget to see what's left"
    const val EVERYTHING_ELSE_WARNING = "Everything else is above 15% of what is left."
    const val EVERYTHING_ELSE_WARNING_HELP = "A limit for the heads you use most keeps the rest of the month calm."
    const val SUGGESTED_LIMITS = "Suggested limits"
    const val BASED_ON_LAST_MONTH = "Based on last month"
    const val ADD_OR_CHANGE_HEAD = "+ Add or change a head"

    const val HEADS = "Heads"
    const val HEADS_HELP = "Tap one to set it as a Bill, Limit or Everything else."
    const val NO_HEADS = "Add an expense head first."
    const val EXCLUDED = "Excluded"

    const val ONE_NUMBER = "One number for the whole month"
    const val BUDGET_HELP = "Bills and Limits come out of this. The rest is Everything else."
    const val AMOUNT_LABEL = "Amount (INR)"
    const val LIMIT_AMOUNT_LABEL = "Limit for the month (INR)"
    const val DUE_DAY_LABEL = "Due day (optional)"
    const val DUE_DAY_OPTIONAL = "Due day (optional)"

    const val AMOUNT = "Amount"
    const val ROLE = "Role"
    const val HEAD = "Head"
    const val BILL_OR_LIMIT_HELP = "Choose a Bill for an exact payment, or a Limit for a monthly ceiling."
    const val ROLE_HELP = "Choose a Bill for an exact payment, or a Limit for a monthly ceiling."
    const val BILL_CHOICE = "Bill: I pay this exact amount (rent, EMI)"
    const val LIMIT_CHOICE = "Limit: I want to stay under this (food, travel)"
    const val EVERYTHING_ELSE_CHOICE = "Everything else: no set amount"
    const val PICK_ROLE_FOR_AMOUNT = "This head is in Everything else. Pick a Bill or Limit to set an amount."
    const val BUDGET = "Budget"
    const val BUDGET_EXCLUDED = "Excluded heads stay in the ledger but never touch this budget."
    const val EXCLUDE_FROM_BUDGET = "Exclude from budget"
    const val CLEAR = "Clear"
    const val SAVE = "Save"
    const val CLEAR_HELPS = "Clear moves this head to Everything else."

    const val COUNT_IN_SAFE_TODAY = "Count in Safe today"
    const val COUNT_HELP = "Turn on for heads you spend on most days. Turn off for things you buy now and then."

    const val OVER_BUDGET_PREFIX = "You've planned "
    const val OVER_BUDGET_SUFFIX = " more than your budget."
    const val RAISE_BUDGET_PREFIX = "Raise budget to "
    const val LOWER_A_LIMIT = "Lower a limit"

    const val TODAY_COUNTED_HEADS = "Today · Counted heads"
    const val NOT_COUNTED = "Not counted"
    const val NO_COUNTED_HEADS = "Turn on Count in Safe today for a Limit."
    const val NO_DAILY_CAP_HINT = "Tap to set a daily cap"
    const val LIMIT_USED = "This limit is used."
    const val MOST_LIMIT_USED = "Most of this limit is used."
    const val GOT_IT = "Got it"
    const val DAILY_CAP = "Daily cap"
    const val DAILY_CAP_HELP = "A steady ceiling just for this head. It does not change the monthly limit."
    const val AMOUNT_PER_DAY_LABEL = "Amount per day (INR)"
    const val TAP_DAILY_CAP_HINT = "Tap a head to set or clear its daily cap."
    const val TODAY_SUFFIX = " today"

    const val THIS_MONTH = "This month"
    const val SPENT = "Spent"
    const val EVERYTHING_ELSE_THIS_MONTH = "Everything else this month"
    const val NO_ENTRIES_PREFIX = "No entries in this head for "
    const val EDIT_HEAD = "Edit head"

    const val LAST_MONTH_PREFIX = "Last month "
    const val USE_PREFIX = "Use "
    const val PAID = "paid"
    const val TO_GO = "to go"
    const val SPENT_SUFFIX = " spent"
    const val LEFT_SUFFIX = " left"
    const val OVER_SUFFIX = " over"
    const val BILL = "Bill"
    const val LIMIT = "Limit"

    val monthTabStrings: List<String> = listOf(
        MONTHLY_BUDGET, SAFE_TODAY, BILLS, LIMITS, EVERYTHING_ELSE,
        NOT_SET_YET, NO_BUDGET_HELP, SET_MONTHLY_BUDGET, REVIEW_MONTHLY_BUDGET,
        NO_LIMITS_YET, NO_LIMITS_HELP, EVERYTHING_ELSE_DETAIL, EVERYTHING_ELSE_NO_BUDGET,
        EVERYTHING_ELSE_WARNING, EVERYTHING_ELSE_WARNING_HELP,
        SUGGESTED_LIMITS, BASED_ON_LAST_MONTH, ADD_OR_CHANGE_HEAD,
        HEADS, HEADS_HELP, NO_HEADS, EXCLUDED,
        ONE_NUMBER, BUDGET_HELP, AMOUNT, AMOUNT_LABEL, LIMIT_AMOUNT_LABEL, DUE_DAY_LABEL, DUE_DAY_OPTIONAL,
        ROLE, ROLE_HELP, BILL_CHOICE, LIMIT_CHOICE, EVERYTHING_ELSE_CHOICE, PICK_ROLE_FOR_AMOUNT, HEAD,
        BUDGET, BUDGET_EXCLUDED, EXCLUDE_FROM_BUDGET, CLEAR, SAVE, CLEAR_HELPS,
        COUNT_IN_SAFE_TODAY, COUNT_HELP,
        OVER_BUDGET_PREFIX, OVER_BUDGET_SUFFIX, RAISE_BUDGET_PREFIX, LOWER_A_LIMIT,
        TODAY_COUNTED_HEADS, NOT_COUNTED, NO_COUNTED_HEADS, NO_DAILY_CAP_HINT,
        LIMIT_USED, MOST_LIMIT_USED, GOT_IT, DAILY_CAP, DAILY_CAP_HELP,
        THIS_MONTH, SPENT, EVERYTHING_ELSE_THIS_MONTH, NO_ENTRIES_PREFIX, EDIT_HEAD,
        LAST_MONTH_PREFIX, USE_PREFIX, PAID, TO_GO, SPENT_SUFFIX, LEFT_SUFFIX, OVER_SUFFIX,
        BILL, LIMIT
    )

    val dayTabStrings: List<String> = listOf(
        SAFE_TODAY, TODAY_COUNTED_HEADS, NOT_COUNTED, NO_COUNTED_HEADS, NO_DAILY_CAP_HINT,
        DAILY_CAP, DAILY_CAP_HELP, AMOUNT_PER_DAY_LABEL, TAP_DAILY_CAP_HINT, TODAY_SUFFIX,
        CLEAR, SAVE, COUNT_IN_SAFE_TODAY, COUNT_HELP
    )

    val allStrings: List<String> = (monthTabStrings + dayTabStrings).distinct()
}

enum class SplitPart { BILLS, LIMITS, EVERYTHING_ELSE }

data class MonthSplitLine(
    val part: SplitPart,
    val label: String,
    val amountText: String,
    val fraction: Float
)

data class MonthSplit(
    val billsPaise: Long,
    val limitsPaise: Long,
    val everythingElsePaise: Long,
    val overplannedPaise: Long,
    val lines: List<MonthSplitLine>
) {
    val over: Boolean get() = overplannedPaise > 0L

    val warningText: String?
        get() = if (over) {
            BudgetCopy.OVER_BUDGET_PREFIX + rupeesPaise(overplannedPaise) + BudgetCopy.OVER_BUDGET_SUFFIX
        } else null

    /** Bills + Limits rounded up to the next 500 rupees. */
    val raiseToRupees: Double
        get() = roundUpTo500((billsPaise + limitsPaise) / 100.0)

    val raiseLabel: String?
        get() = if (over) BudgetCopy.RAISE_BUDGET_PREFIX + rupees(raiseToRupees) else null

    fun fraction(part: SplitPart): Float = lines.first { it.part == part }.fraction
    fun amountText(part: SplitPart): String = lines.first { it.part == part }.amountText
}

/**
 * The live Bills / Limits / Everything else split. Over-planning never blocks saving: the bar
 * turns amber, Everything else shows ₹0, and the card offers Raise budget or Lower a limit.
 */
fun monthSplit(budget: Double, committed: Double, planned: Double): MonthSplit {
    val budgetP = toPaise(budget).coerceAtLeast(0L)
    val billsP = toPaise(committed).coerceAtLeast(0L)
    val limitsP = toPaise(planned).coerceAtLeast(0L)
    val allocatedP = billsP + limitsP
    val overP = if (budgetP > 0L) max(0L, allocatedP - budgetP) else 0L
    val everythingP = if (budgetP > 0L) max(0L, budgetP - allocatedP) else 0L

    val billsF: Float
    val limitsF: Float
    val everythingF: Float
    if (budgetP > 0L) {
        if (overP > 0L && allocatedP > 0L) {
            // Over budget: Bills and Limits fill the bar together; Everything else is zero.
            billsF = billsP.toFloat() / allocatedP.toFloat()
            limitsF = limitsP.toFloat() / allocatedP.toFloat()
            everythingF = 0f
        } else {
            billsF = billsP.toFloat() / budgetP.toFloat()
            limitsF = limitsP.toFloat() / budgetP.toFloat()
            everythingF = everythingP.toFloat() / budgetP.toFloat()
        }
    } else {
        billsF = 0f
        limitsF = 0f
        everythingF = 0f
    }

    return MonthSplit(
        billsPaise = billsP,
        limitsPaise = limitsP,
        everythingElsePaise = everythingP,
        overplannedPaise = overP,
        lines = listOf(
            MonthSplitLine(SplitPart.BILLS, BudgetCopy.BILLS, rupeesPaise(billsP), billsF),
            MonthSplitLine(SplitPart.LIMITS, BudgetCopy.LIMITS, rupeesPaise(limitsP), limitsF),
            MonthSplitLine(
                SplitPart.EVERYTHING_ELSE, BudgetCopy.EVERYTHING_ELSE,
                rupeesPaise(everythingP), everythingF
            )
        )
    )
}

data class DayCountedRow(
    val name: String,
    val todayPaise: Long,
    val capPaise: Long?
) {
    val hasCap: Boolean get() = capPaise != null && capPaise > 0L
    val over: Boolean get() = hasCap && todayPaise > (capPaise ?: 0L)
    val spentOfCapText: String get() = if (hasCap) spentOfTotalPaise(todayPaise, capPaise!!) else ""
    val barFraction: Float
        get() = if (hasCap && capPaise!! > 0L) {
            (todayPaise.toDouble() / capPaise.toDouble()).coerceIn(0.0, 1.0).toFloat()
        } else 0f
}

/** Today's spend for counted heads, with any D| daily cap, ordered by today's spend. */
fun dayCountedRows(
    heads: List<MonthHead>,
    monthlyOnly: Set<String>,
    todayByHead: Map<String, Double>,
    dailyCaps: Map<String, Double>
): List<DayCountedRow> {
    val counted = countedSafeHeads(heads, monthlyOnly).map { it.name }.toSet()
    return heads.asSequence()
        .filter { it.name in counted }
        .map { h ->
            DayCountedRow(
                name = h.name,
                todayPaise = toPaise(todayByHead[h.name] ?: 0.0),
                capPaise = dailyCaps[h.name]?.let { toPaise(it) }?.takeIf { it > 0L }
            )
        }
        .sortedWith(compareByDescending<DayCountedRow> { it.todayPaise }.thenBy { it.name.lowercase() })
        .toList()
}

/** Limits the user chose not to count in Safe today, shown as the quiet "Not counted" link. */
fun notCountedHeadNames(heads: List<MonthHead>, monthlyOnly: Set<String>): List<String> =
    heads.asSequence()
        .filter {
            it.role == BudgetRole.PLANNED && !it.excluded && it.amount > 0.0 &&
                it.name in monthlyOnly
        }
        .map { it.name }
        .sortedBy { it.lowercase() }
        .toList()

fun dailyCapBudgetName(head: String): String = DAY_PREFIX + head

fun dailyCapsByHead(budgets: List<Budget>): Map<String, Double> =
    budgets.asSequence()
        .filter {
            it.name.startsWith(DAY_PREFIX) && it.name != DAY_PREFIX + OVERALL &&
                it.amount > 0.0
        }
        .associate { it.name.removePrefix(DAY_PREFIX) to it.amount }

fun withDailyCap(budgets: List<Budget>, head: String, amount: Double): List<Budget> {
    val key = dailyCapBudgetName(head)
    val rest = budgets.filterNot { it.name == key }
    val clean = round2(amount.coerceAtLeast(0.0))
    return if (clean <= 0.0) rest else rest + Budget(key, clean)
}

fun roleDisplayName(role: String): String = when (role) {
    BudgetRole.COMMITTED -> BudgetCopy.BILLS
    BudgetRole.PLANNED -> BudgetCopy.LIMITS
    else -> BudgetCopy.EVERYTHING_ELSE
}
