package com.arthak.app

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** type: BANK | CASH | CARD | WALLET | UPI (legacy wallet) or a custom label. Cards carry a negative balance when money is owed. */
@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val openingBalance: Double = 0.0,
    val color: Int = 0,
    val archived: Boolean = false,
    val isDefault: Boolean = false
)

/** type: EXPENSE | INCOME | TRANSFER. Amount is always positive. date = local start-of-day millis. */
@Entity(tableName = "transactions")
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val amount: Double,
    val merchant: String = "",
    val note: String = "",
    val date: Long,
    val category: String = "Other",
    val accountId: Long,
    val toAccountId: Long? = null,
    val tag: String = "",
    val excludeFromBudget: Boolean = false,
    val createdAt: Long = 0,
    val personId: Long = 0,
    val owed: Double = 0.0,
    val routeFrom: String = "",
    val routeTo: String = "",
    val items: String = "",
    @ColumnInfo(defaultValue = "0") val tripId: Long = 0,
    /** The month's commitment this expense settles; 0 means "decide automatically". */
    @ColumnInfo(defaultValue = "0") val commitmentId: Long = 0,
    /** Set from "Not this commitment": never auto-link this row to its head's commitment. */
    @ColumnInfo(defaultValue = "0") val commitmentOptOut: Boolean = false,
    /** Money coming back in an expense head: it reduces that head's spend instead of adding. */
    @ColumnInfo(defaultValue = "0") val isRefund: Boolean = false
)

/** Budget roles are stored on the expense head, not on the amount. */
object BudgetRole {
    const val COMMITTED = "COMMITTED"
    const val PLANNED = "PLANNED"
    const val OPEN = "OPEN"
}

/** name = category name, or "__overall__" for the overall monthly budget. */
@Entity(tableName = "budgets")
data class Budget(
    @PrimaryKey val name: String,
    val amount: Double
)

/** A payment prompt that has not been logged yet. Survives until you log or dismiss it. */
@Entity(tableName = "pending")
data class Pending(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val pkg: String,
    val label: String,
    val accountId: Long,
    val amount: Double? = null,
    val merchant: String? = null
)

/** freq: DAILY | WEEKLY | MONTHLY | YEARLY. nextDue = local start-of-day millis. */
@Entity(tableName = "recurring")
data class Recurring(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val amount: Double,
    val merchant: String = "",
    val note: String = "",
    val category: String = "Other",
    val accountId: Long,
    val toAccountId: Long? = null,
    val tag: String = "",
    val excludeFromBudget: Boolean = false,
    val freq: String,
    val nextDue: Long,
    /** Inclusive pause end as local start-of-day millis; 0 means active. */
    val pausedUntil: Long = 0L
)

/** kind: EXPENSE | INCOME */
@Entity(tableName = "categories", primaryKeys = ["name", "kind"])
data class Category(
    val name: String, val kind: String, val icon: String = "",
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /** COMMITTED | PLANNED | OPEN; only expense heads use it. */
    @ColumnInfo(defaultValue = "'OPEN'") val budgetRole: String = BudgetRole.OPEN,
    /** Optional day of month this commitment is due; 0 means no day. */
    @ColumnInfo(defaultValue = "0") val dueDay: Int = 0,
    /** Keep this head's spending out of the monthly budget without hiding it. */
    @ColumnInfo(defaultValue = "0") val budgetExcluded: Boolean = false
)

/**
 * One month of a committed head: the amount set aside for that month, plus the day it is due.
 * Rows are created lazily for the month they are needed in, so history starts when you start.
 */
@Entity(tableName = "commitments", indices = [Index(value = ["name", "month"], unique = true)])
data class Commitment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** yyyy-MM in the device's time zone. */
    val month: String,
    val amount: Double,
    @ColumnInfo(defaultValue = "0") val dueDay: Int = 0,
    val createdAt: Long = 0
)

/**
 * A manual daily target for one expense head. A row stands from its month onward until the
 * head's rows are cleared, and only lowers that head's derived Safe today share.
 */
@Entity(tableName = "daily_limits", primaryKeys = ["head", "month"])
data class DailyLimit(
    val head: String,
    /** yyyy-MM in the device's time zone, when the target was last set. */
    val month: String,
    val amount: Double
)

/** A day you confirmed "no spending", so it still counts toward your streak. */
@Entity(tableName = "daymarks")
data class DayMark(@PrimaryKey val date: Long)

/** Someone you split with, lend to, or buy things for. photoUri is only an app-private file name. */
@Entity(tableName = "persons")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val relation: String = "",
    val phone: String = "",
    val note: String = "",
    @ColumnInfo(defaultValue = "''") val photoUri: String = ""
)

/** A deleted transaction kept locally so it can be recovered from the Recycle Bin. */
@Entity(tableName = "deleted_txns")
data class DeletedTxn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val amount: Double,
    val merchant: String = "",
    val note: String = "",
    val date: Long,
    val category: String = "Other",
    val accountId: Long,
    val toAccountId: Long? = null,
    val tag: String = "",
    val excludeFromBudget: Boolean = false,
    val createdAt: Long = 0,
    val personId: Long = 0,
    val owed: Double = 0.0,
    val routeFrom: String = "",
    val routeTo: String = "",
    val items: String = "",
    val deletedAt: Long,
    @ColumnInfo(defaultValue = "0") val tripId: Long = 0,
    @ColumnInfo(defaultValue = "0") val commitmentId: Long = 0,
    @ColumnInfo(defaultValue = "0") val commitmentOptOut: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isRefund: Boolean = false
)

/** A rare occasion (trip, dinner, party) whose bill is split between selected people. */
@Entity(tableName = "occasion_groups")
data class OccasionGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val note: String = "",
    val createdAt: Long
)

/** Join table: which people belong to an occasion group. */
@Entity(tableName = "group_members", primaryKeys = ["groupId", "personId"])
data class GroupMember(val groupId: Long, val personId: Long)

/** One direction of an occasion debt. personId 0 means you; settled debts stay hidden from totals. */
@Entity(tableName = "group_debts")
data class GroupDebt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val fromPersonId: Long,
    val toPersonId: Long,
    val amount: Double,
    @ColumnInfo(defaultValue = "0") val settled: Boolean = false
)

/** An offline trip with its own budget, dates and people. Archived trips stay recoverable. */
@Entity(tableName = "trips")
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val place: String = "",
    val startDate: Long,
    val endDate: Long,
    val budget: Double = 0.0,
    val note: String = "",
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val spent: Double = 0.0
)

/** Trip participant. personId 0 means you, so you do not need a Person row. */
@Entity(tableName = "trip_members", primaryKeys = ["tripId", "personId"])
data class TripMember(val tripId: Long, val personId: Long)

/** One direction of a trip debt; settled rows stay visible in the trip audit. */
@Entity(tableName = "trip_debts")
data class TripDebt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val fromPersonId: Long,
    val toPersonId: Long,
    val amount: Double,
    @ColumnInfo(defaultValue = "0") val settled: Boolean = false,
    val note: String = "",
    val createdAt: Long = 0
)

/** Small local audit trail: what changed, when, and the previous value as JSON. */
@Entity(tableName = "change_history")
data class ChangeHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entity: String,
    val entityId: Long,
    val action: String,
    val payload: String,
    val changedAt: Long
)

/**
 * Billing-cycle rules for one credit card, versioned by `effectiveFrom` (local start-of-day).
 * The latest saved rule owns every statement cutoff, so a change recalculates recent and open cycles.
 */
@Entity(tableName = "card_cycle_settings", primaryKeys = ["accountId", "effectiveFrom"])
data class CardCycleSetting(
    val accountId: Long,
    val effectiveFrom: Long,
    /** 1–31; short months clamp to the last day. */
    val statementDay: Int,
    /** DAY_OF_MONTH | DAYS_AFTER */
    val dueRule: String = "DAYS_AFTER",
    val dueValue: Int = 20,
    val notifyEnabled: Boolean = false,
    val notifyDaysBefore: Int = 3
)

/** Optional details the user enters for one closed statement. Nothing is derived from this. */
@Entity(tableName = "statement_meta", primaryKeys = ["accountId", "periodEnd"])
data class StatementMeta(
    val accountId: Long,
    /** Local start-of-day of the statement close; 0 is never used here. */
    val periodEnd: Long,
    val minimumDue: Double? = null
)

/**
 * What you actually spent: your share only. One consolidated expense keeps the full bill in
 * `amount` and the other shares in metadata; older splits used a row per person with `owed`.
 */
val Txn.myAmount: Double get() = if (type != "EXPENSE") amount else {
    val sp = parseSplit(items)
    if (sp?.oneRow == true && personId == 0L) amount - sp.shares.values.sum() else amount - owed
}

/** Effect on the money in your accounts (transfers net to zero overall). */
fun Txn.accountDelta(): Double = when (type) {
    "INCOME", "PERSON_IN" -> amount
    "EXPENSE", "PERSON_OUT" -> -amount
    else -> 0.0
}
