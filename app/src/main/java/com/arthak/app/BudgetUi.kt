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
    const val BILLS = "Bills & dues"
    const val LIMITS = "Spending caps"
    const val EVERYTHING_ELSE = "Flexible balance"

    const val NOT_SET_YET = "Not set yet"
    const val NO_BUDGET_HELP = "Every head stays in Flexible balance until you set a bill or a spending cap."
    const val SET_MONTHLY_BUDGET = "Set your monthly budget"
    const val REVIEW_MONTHLY_BUDGET = "Review your monthly budget"
    const val NO_LIMITS_YET = "No spending caps yet"
    const val NO_LIMITS_HELP = "Set a spending cap for heads you can predict. The rest stays in Flexible balance."
    const val EVERYTHING_ELSE_DETAIL = "What is left after Bills & dues and Spending caps"
    const val EVERYTHING_ELSE_NO_BUDGET = "Set a monthly budget to see what's left"
    const val EVERYTHING_ELSE_WARNING = "Flexible balance spending is above 15% of what is left."
    const val EVERYTHING_ELSE_WARNING_HELP = "A spending cap for the heads you use most keeps the rest of the month calm."
    const val SUGGESTED_LIMITS = "Suggested spending caps"
    const val BASED_ON_LAST_MONTH = "Based on last month"
    const val ADD_OR_CHANGE_HEAD = "+ Add or change a head"

    const val HEADS = "Heads"
    const val HEADS_HELP = "Tap one to set it as a bill, a spending cap or Flexible balance."
    const val NO_HEADS = "Add an expense head first."
    const val EXCLUDED = "Excluded"

    const val ONE_NUMBER = "One number for the whole month"
    const val BUDGET_HELP = "Bills & dues and Spending caps come out of this. The rest is Flexible balance."
    const val AMOUNT_LABEL = "Amount (INR)"
    const val BILL_AMOUNT_LABEL = "Bill ceiling (INR)"
    const val LIMIT_AMOUNT_LABEL = "Spending cap for the month (INR)"
    const val DUE_DAY_LABEL = "Due day (optional)"
    const val DUE_DAY_OPTIONAL = "Due day (optional)"

    const val AMOUNT = "Amount"
    const val ROLE = "Budget style"
    const val HEAD = "Head"
    const val BILL_OR_LIMIT_HELP = "Choose a bill for a regular payment, exact or up to a ceiling; choose a spending cap for a monthly ceiling."
    const val ROLE_HELP = "Choose a bill for a regular payment, exact or up to a ceiling; choose a spending cap for a monthly ceiling."
    const val BILL_CHOICE = "Bill & due: a regular payment, exact or up to a ceiling (rent, EMI)"
    const val LIMIT_CHOICE = "Spending cap: I want to stay under this (food, travel)"
    const val EVERYTHING_ELSE_CHOICE = "Flexible balance: no set amount"
    const val PICK_ROLE_FOR_AMOUNT = "This head is in Flexible balance. Pick a bill or a spending cap to set an amount."
    const val BUDGET = "Budget"
    const val BUDGET_EXCLUDED = "Excluded heads stay in the ledger but never touch this budget."
    const val EXCLUDE_FROM_BUDGET = "Exclude from budget"
    const val CLEAR = "Clear"
    const val SAVE = "Save"
    const val CLEAR_HELPS = "Clear moves this head to Flexible balance."

    const val COUNT_IN_SAFE_TODAY = "Count in Safe today"
    const val COUNT_HELP = "Turn on for heads you spend on most days. Turn off for things you buy now and then."

    const val OVER_BUDGET_PREFIX = "You've planned "
    const val OVER_BUDGET_SUFFIX = " more than your budget."
    const val RAISE_BUDGET_PREFIX = "Raise budget to "
    const val LOWER_A_LIMIT = "Lower a cap"

    const val TODAY_COUNTED_HEADS = "Heads in Safe today"
    const val DAY_HEADS_HELP = "Tap to include or turn off a head. Touch and hold for a daily target."
    const val NOT_COUNTED = "Not counted"
    const val INCLUDED = "Included"
    const val OFF = "Off"
    const val NO_COUNTED_HEADS = "Turn on a spending cap for Safe today, or set one in the Month tab."
    const val NOTHING_LEFT_IN_HEADS = "Nothing left in counted heads"
    const val SAFE_TODAY_INFO = "Only Spending caps turned on for Safe today are included. Bills & dues, Flexible balance and excluded heads never count."
    const val SAFE_TODAY_PLANNED_INFO = "Planned: each counted head's spending cap is divided by the days in the month."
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
    const val LIMITS_AFTER_TARGETS = "Spending caps after daily targets"
    const val BALANCE_AFTER_TARGETS = "Balance left after daily targets"
    const val LIMIT_USED = "This spending cap is used."
    const val MOST_LIMIT_USED = "Most of this spending cap is used."
    const val GOT_IT = "Got it"

    const val THIS_MONTH = "This month"
    const val SPENT = "Spent"
    const val EVERYTHING_ELSE_THIS_MONTH = "Flexible balance this month"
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
    const val LIMIT = "Spending cap"

    /** Full & final settlement copy for Bills & dues rows. */
    const val BILL_SETTLE_FULL_FINAL = "Full & final"
    const val BILL_SETTLED = "Settled"
    const val BILL_REOPEN = "Reopen"
    const val BILL_TERM_PAID_PREFIX = "Paid "
    const val BILL_TERM_CEILING_PREFIX = "Ceiling "
    const val BILL_TERM_UNUSED_PREFIX = ""
    const val BILL_TERM_UNUSED_SUFFIX = " unused → Flexible balance"
    const val BILL_TERM_OVER_PREFIX = ""
    const val BILL_TERM_OVER_SUFFIX = " over, covered by Flexible balance"
    const val BILL_SETTLE_HINT = "Log the payment as an expense in this head, then mark it full & final here."
    const val BILL_SETTLE_KEEPS_CEILING = "The bill ceiling stays for next month."
    const val BILL_CAN_REOPEN_HELP = "Reopen to reserve the full ceiling again."
    const val BILL_SETTLE_ACTION = "Settle"
    const val BILL_SETTLE_SAVE = "Mark settled"
    const val BILL_SETTLE_CANCEL = "Cancel"
    const val BILL_SETTLE_CEILING_LABEL = "Bill ceiling"
    const val BILL_SETTLE_LOGGED_LABEL = "Already logged"
    const val BILL_SETTLE_ACTUAL_LABEL = "Actual paid (INR)"
    const val BILL_SETTLE_ACTUAL_HELP = "Enter what you actually paid this month. Expenses already logged in this head count toward it."
    const val BILL_SETTLE_EXTRA_PREFIX = "Adds "
    const val BILL_SETTLE_EXTRA_SUFFIX = " as an expense in this head."
    const val BILL_SETTLE_MATCHES = "Matches the expenses already logged in this head."
    const val BILL_SETTLE_ERROR_EMPTY = "Enter the amount you paid."
    const val BILL_SETTLE_ERROR_TOO_LARGE = "That amount is too large."
    const val BILL_SETTLE_ERROR_LOWER = "Enter at least what is already logged, or edit those entries first."
    const val BILL_SETTLE_ERROR_ACCOUNT = "Choose an account for the extra amount."
    const val BILL_SETTLE_PAY_FROM = "Pay from account"
    const val BILL_SETTLE_PAY_FROM_HELP = "The extra amount is logged as an expense in this head."
    const val BILL_SETTLE_CHOOSE_ACCOUNT = "Choose account"
    const val BILL_SETTLE_NO_ACCOUNTS = "Add an account in the Accounts tab first."
    const val BILL_SETTLE_ACCOUNT_PICKER_TITLE = "Pay from account"
    const val BILL_SETTLE_ACCOUNT_SELECTED = "Selected"
    const val BILL_SETTLE_ACCOUNT = "Account"
    const val BILL_SETTLE_CHANGE = "Change"

    const val SAFE_TODAY_HOW_TITLE = "How Safe today works"
    const val SAFE_TODAY_HOW_HELP = "Only spending caps turned on for Safe today count. Each head's share is divided by days, lowered by any daily target."
    const val SAFE_TODAY_COUNTED_HEADS = "Counted heads"
    const val SAFE_TODAY_TURN_HEADS = "Turn heads on or off in the Day tab below."
    const val SAFE_TODAY_PLANNED_SECTION = "Planned · Spending caps over the month"
    const val SAFE_TODAY_ADJUSTED_SECTION = "Adjusted · balances over days left"
    const val SAFE_TODAY_COUNTED_CAPS = "Counted spending caps"
    const val SAFE_TODAY_PLANNED_DIVISION = "Planned division"
    const val SAFE_TODAY_SPENT_TODAY = "Spent today"
    const val SAFE_TODAY_LEFT_TODAY = "Left today"
    const val SAFE_TODAY_SPENT_BEFORE = "Spent before today"
    const val SAFE_TODAY_BALANCE_LEFT = "Balance left"
    const val SAFE_TODAY_ADJUSTED_DIVISION = "Adjusted division"
    const val SAFE_TODAY_PER_DAY_SUFFIX = "/day"
    const val SAFE_TODAY_OPEN_DAY = "Open Budgets → Day to turn spending caps on or off."
    const val SAFE_TODAY_CAPS_DIVISION_SUFFIX = " spending caps ÷ "
    const val SAFE_TODAY_LEFT_HEADS_DIVISION_SUFFIX = " left in heads ÷ "
    const val SAFE_TODAY_DAYS_SUFFIX = " days"

    val monthTabStrings: List<String> = listOf(
        MONTHLY_BUDGET, SAFE_TODAY, BILLS, LIMITS, EVERYTHING_ELSE,
        NOT_SET_YET, NO_BUDGET_HELP, SET_MONTHLY_BUDGET, REVIEW_MONTHLY_BUDGET,
        NO_LIMITS_YET, NO_LIMITS_HELP, EVERYTHING_ELSE_DETAIL, EVERYTHING_ELSE_NO_BUDGET,
        EVERYTHING_ELSE_WARNING, EVERYTHING_ELSE_WARNING_HELP,
        SUGGESTED_LIMITS, BASED_ON_LAST_MONTH, ADD_OR_CHANGE_HEAD,
        HEADS, HEADS_HELP, NO_HEADS, EXCLUDED,
        ONE_NUMBER, BUDGET_HELP, AMOUNT, AMOUNT_LABEL, BILL_AMOUNT_LABEL, LIMIT_AMOUNT_LABEL, DUE_DAY_LABEL, DUE_DAY_OPTIONAL,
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
        BILL, LIMIT,
        BILL_SETTLE_FULL_FINAL, BILL_SETTLED, BILL_REOPEN, BILL_TERM_PAID_PREFIX,
        BILL_TERM_CEILING_PREFIX, BILL_TERM_UNUSED_SUFFIX, BILL_TERM_OVER_SUFFIX,
        BILL_SETTLE_HINT, BILL_SETTLE_KEEPS_CEILING, BILL_CAN_REOPEN_HELP,
        BILL_SETTLE_ACTION, BILL_SETTLE_SAVE, BILL_SETTLE_CANCEL, BILL_SETTLE_CEILING_LABEL,
        BILL_SETTLE_LOGGED_LABEL, BILL_SETTLE_ACTUAL_LABEL, BILL_SETTLE_ACTUAL_HELP,
        BILL_SETTLE_EXTRA_PREFIX, BILL_SETTLE_EXTRA_SUFFIX, BILL_SETTLE_MATCHES,
        BILL_SETTLE_ERROR_EMPTY, BILL_SETTLE_ERROR_TOO_LARGE, BILL_SETTLE_ERROR_LOWER,
        BILL_SETTLE_ERROR_ACCOUNT, BILL_SETTLE_PAY_FROM, BILL_SETTLE_PAY_FROM_HELP,
        BILL_SETTLE_CHOOSE_ACCOUNT, BILL_SETTLE_NO_ACCOUNTS, BILL_SETTLE_ACCOUNT_PICKER_TITLE,
        BILL_SETTLE_ACCOUNT_SELECTED, BILL_SETTLE_ACCOUNT, BILL_SETTLE_CHANGE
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
        CLEAR, SAVE, COUNT_IN_SAFE_TODAY, COUNT_HELP,
        SAFE_TODAY_HOW_TITLE, SAFE_TODAY_HOW_HELP, SAFE_TODAY_COUNTED_HEADS, SAFE_TODAY_TURN_HEADS,
        SAFE_TODAY_PLANNED_SECTION, SAFE_TODAY_ADJUSTED_SECTION, SAFE_TODAY_COUNTED_CAPS,
        SAFE_TODAY_PLANNED_DIVISION, SAFE_TODAY_SPENT_TODAY, SAFE_TODAY_LEFT_TODAY,
        SAFE_TODAY_SPENT_BEFORE, SAFE_TODAY_BALANCE_LEFT, SAFE_TODAY_ADJUSTED_DIVISION,
        SAFE_TODAY_PER_DAY_SUFFIX, SAFE_TODAY_OPEN_DAY, SAFE_TODAY_CAPS_DIVISION_SUFFIX,
        SAFE_TODAY_LEFT_HEADS_DIVISION_SUFFIX, SAFE_TODAY_DAYS_SUFFIX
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

/** One calm line for a settled bill: unused ceiling returned or over-ceiling amount covered. */
fun billStatusLine(row: HeadMonth): String = when {
    row.status != CommitmentStatus.SETTLED -> ""
    row.released > 0.004 ->
        "${BudgetCopy.BILL_SETTLED} · ${rupees(row.released)}${BudgetCopy.BILL_TERM_UNUSED_SUFFIX}"
    row.overage > 0.004 ->
        "${BudgetCopy.BILL_SETTLED} · ${rupees(row.overage)}${BudgetCopy.BILL_TERM_OVER_SUFFIX}"
    else -> BudgetCopy.BILL_SETTLED
}
