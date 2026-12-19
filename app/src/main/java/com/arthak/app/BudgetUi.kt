package com.arthak.app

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

    const val TODAY_COUNTED_HEADS = "Heads in Safe today"
    const val DAY_HEADS_HELP = "Tap to include or turn off a head. Touch and hold for a daily target."
    const val NOT_COUNTED = "Not counted"
    const val INCLUDED = "Included"
    const val OFF = "Off"
    const val NO_COUNTED_HEADS = "Turn on a Limit head for Safe today, or set a Limit in the Month tab."
    const val NOTHING_LEFT_IN_HEADS = "Nothing left in counted heads"
    const val SAFE_TODAY_INFO = "Only Limit heads turned on for Safe today are included. Bills, Everything else and excluded heads never count."
    const val SAFE_TODAY_PLANNED_INFO = "Planned: each counted head's Limit is divided by the days in the month."
    const val SAFE_TODAY_ADJUSTED_INFO = "Adjusted: each counted head's balance left is divided by the days left in the month."
    const val SAFE_TODAY_REFER_INFO = "See Safe today under Budgets → Day for each head's balance and to turn heads on or off."
    const val SAFE_TODAY_TARGETS_INFO = "A daily target can only lower a head's share of Safe today, never raise it. It stays for later months until you clear it."
    const val DAILY_TARGET = "Daily target"
    const val DAILY_TARGET_LABEL = "Daily target (INR)"
    const val DAILY_TARGET_HELP = "Set a daily amount for this head. It can only lower this head's share of Safe today, never raise it."
    const val DAILY_TARGET_STAYS = "It stays for later months until you clear it."
    const val DAILY_TARGET_SHARE_PREFIX = "This head's share is "
    const val DAILY_TARGET_SHARE_SUFFIX = "/day"
    const val DAILY_TARGET_ABOVE_SHARE = "Above this head's share, so Safe today stays the same."
    const val DAILY_TARGET_LOWER_SHARE = "This lowers this head's share of Safe today."
    const val DAILY_TARGET_SAME_SHARE = "Same as this head's share."
    const val DAILY_TARGET_ROW_PREFIX = "Daily target "
    const val DAILY_TARGET_LOWERS_SUFFIX = " · lowers share"
    const val DAILY_TARGET_NO_CHANGE_SUFFIX = " · no change"
    const val DAILY_TARGET_EMPTY_ERROR = "Enter an amount above zero."
    const val DAILY_TARGET_TOO_LARGE = "That amount is too large."
    const val LIMITS_AFTER_TARGETS = "Limits after daily targets"
    const val BALANCE_AFTER_TARGETS = "Balance left after daily targets"
    const val LIMIT_USED = "This limit is used."
    const val MOST_LIMIT_USED = "Most of this limit is used."
    const val GOT_IT = "Got it"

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
        TODAY_COUNTED_HEADS, DAY_HEADS_HELP, NOT_COUNTED, INCLUDED, OFF, NO_COUNTED_HEADS, NOTHING_LEFT_IN_HEADS,
        SAFE_TODAY_INFO, SAFE_TODAY_PLANNED_INFO, SAFE_TODAY_ADJUSTED_INFO, SAFE_TODAY_REFER_INFO,
        SAFE_TODAY_TARGETS_INFO, DAILY_TARGET, DAILY_TARGET_LABEL, DAILY_TARGET_HELP, DAILY_TARGET_STAYS,
        DAILY_TARGET_SHARE_PREFIX, DAILY_TARGET_SHARE_SUFFIX, DAILY_TARGET_ABOVE_SHARE,
        DAILY_TARGET_LOWER_SHARE, DAILY_TARGET_SAME_SHARE, DAILY_TARGET_ROW_PREFIX,
        DAILY_TARGET_LOWERS_SUFFIX, DAILY_TARGET_NO_CHANGE_SUFFIX, DAILY_TARGET_EMPTY_ERROR,
        DAILY_TARGET_TOO_LARGE, LIMITS_AFTER_TARGETS, BALANCE_AFTER_TARGETS,
        LIMIT_USED, MOST_LIMIT_USED, GOT_IT,
        THIS_MONTH, SPENT, EVERYTHING_ELSE_THIS_MONTH, NO_ENTRIES_PREFIX, EDIT_HEAD,
        LAST_MONTH_PREFIX, USE_PREFIX, PAID, TO_GO, SPENT_SUFFIX, LEFT_SUFFIX, OVER_SUFFIX,
        BILL, LIMIT
    )

    val dayTabStrings: List<String> = listOf(
        SAFE_TODAY, TODAY_COUNTED_HEADS, DAY_HEADS_HELP, NOT_COUNTED, INCLUDED, OFF, NO_COUNTED_HEADS,
        NOTHING_LEFT_IN_HEADS, SAFE_TODAY_INFO, SAFE_TODAY_PLANNED_INFO,
        SAFE_TODAY_ADJUSTED_INFO, SAFE_TODAY_REFER_INFO, SAFE_TODAY_TARGETS_INFO,
        DAILY_TARGET, DAILY_TARGET_LABEL, DAILY_TARGET_HELP, DAILY_TARGET_STAYS,
        DAILY_TARGET_SHARE_PREFIX, DAILY_TARGET_SHARE_SUFFIX, DAILY_TARGET_ABOVE_SHARE,
        DAILY_TARGET_LOWER_SHARE, DAILY_TARGET_SAME_SHARE, DAILY_TARGET_ROW_PREFIX,
        DAILY_TARGET_LOWERS_SUFFIX, DAILY_TARGET_NO_CHANGE_SUFFIX, DAILY_TARGET_EMPTY_ERROR,
        DAILY_TARGET_TOO_LARGE, LIMITS_AFTER_TARGETS, BALANCE_AFTER_TARGETS,
        CLEAR, SAVE, COUNT_IN_SAFE_TODAY, COUNT_HELP
    )

    val safeTodayInfoPoints: List<String> = listOf(
        SAFE_TODAY_PLANNED_INFO, SAFE_TODAY_ADJUSTED_INFO, SAFE_TODAY_TARGETS_INFO, SAFE_TODAY_REFER_INFO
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

data class DayHeadRow(
    val name: String,
    val counted: Boolean,
    val limitPaise: Long,
    val remainingPaise: Long,
    val todayPaise: Long,
    /** Limit minus spend before today; the base Adjusted divides over days left. */
    val remainingBeforeTodayPaise: Long = remainingPaise + todayPaise,
    /** Standing manual daily target for this head, or 0 when none is set. */
    val dailyTargetPaise: Long = 0L
)

/** Every Limit head that can count in Safe today, so the Day tab can toggle it directly. */
fun selectableSafeHeads(heads: List<MonthHead>): List<MonthHead> =
    heads.asSequence()
        .filter { it.role == BudgetRole.PLANNED && !it.excluded && it.amount > 0.0 }
        .sortedBy { it.name.lowercase() }
        .toList()

/** Rows for the Day tab: each selectable head with its balance and whether it counts. */
fun daySafeHeadRows(
    heads: List<MonthHead>,
    monthlyOnly: Set<String>,
    beforeByHead: Map<String, Double>,
    todayByHead: Map<String, Double>,
    dailyLimits: Map<String, Double> = emptyMap()
): List<DayHeadRow> {
    val counted = countedSafeHeads(heads, monthlyOnly).map { it.name }.toSet()
    return selectableSafeHeads(heads).map { h ->
        val limit = toPaise(h.amount)
        val before = toPaise(beforeByHead[h.name] ?: 0.0)
        val today = toPaise(todayByHead[h.name] ?: 0.0)
        val target = dailyLimits[h.name]
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { toPaise(it) } ?: 0L
        DayHeadRow(
            name = h.name,
            counted = h.name in counted,
            limitPaise = limit,
            remainingPaise = limit - before - today,
            todayPaise = today,
            remainingBeforeTodayPaise = limit - before,
            dailyTargetPaise = target
        )
    }
}

/** Limits the user chose not to count in Safe today. */
fun notCountedHeadNames(heads: List<MonthHead>, monthlyOnly: Set<String>): List<String> =
    selectableSafeHeads(heads)
        .filter { it.name in monthlyOnly }
        .map { it.name }

fun roleDisplayName(role: String): String = when (role) {
    BudgetRole.COMMITTED -> BudgetCopy.BILLS
    BudgetRole.PLANNED -> BudgetCopy.LIMITS
    else -> BudgetCopy.EVERYTHING_ELSE
}
