package com.arthak.app

import android.content.ContentResolver
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.floor

/**
 * Newest audit rows kept on device. Change history is append-only during normal use, so it
 * needs a hard cap: an unbounded table eventually produces a backup that this app refuses
 * to restore. 20k rows is years of editing for a single ledger.
 */
const val HISTORY_KEEP = 20_000

/** A saved entry plus the prompt ids it closed, so callers can clear those notifications. */
data class SaveOutcome(val id: Long, val closedPrompts: List<Long> = emptyList())

class Repository(private val db: AppDatabase) {
    private val d = db.dao()
    val txns = d.transactions()
    val accounts = d.accounts()
    val budgets = d.budgets()
    val commitments = d.commitments()
    val dailyLimits = d.dailyLimits()
    val pending = d.pending()
    val recurring = d.recurring()
    val categories = d.categories()
    val dayMarks = d.dayMarks()
    val persons = d.persons()
    val deletedTxns = d.deletedTxns()
    val changeHistory = d.changeHistory()
    val groups = d.groups()
    val groupMembers = d.allGroupMembersFlow()
    val groupDebts = d.groupDebts()
    val trips = d.trips()
    val tripMembers = d.tripMembers()
    val tripDebts = d.tripDebts()
    val cardCycleSettings = d.cardCycleSettings()
    val statementMetas = d.statementMetas()

    private fun Txn.asJson() = JSONObject()
        .put("id", id).put("type", type).put("amount", amount).put("merchant", merchant)
        .put("note", note).put("date", date).put("category", category).put("account", accountId)
        .put("to", toAccountId ?: JSONObject.NULL).put("tag", tag).put("exclude", excludeFromBudget)
        .put("created", createdAt).put("person", personId).put("owed", owed)
        .put("from", routeFrom).put("toPlace", routeTo).put("items", items).put("trip", tripId)
        .put("commitment", commitmentId).put("refund", isRefund)

    private fun Txn.asDeleted() = DeletedTxn(
        id = id, type = type, amount = amount, merchant = merchant, note = note, date = date,
        category = category, accountId = accountId, toAccountId = toAccountId, tag = tag,
        excludeFromBudget = excludeFromBudget, createdAt = createdAt, personId = personId,
        owed = owed, routeFrom = routeFrom, routeTo = routeTo, items = items, tripId = tripId,
        deletedAt = System.currentTimeMillis(),
        commitmentId = commitmentId, commitmentOptOut = commitmentOptOut, isRefund = isRefund
    )

    private fun DeletedTxn.asTxn() = Txn(
        id = id, type = type, amount = amount, merchant = merchant, note = note, date = date,
        category = category, accountId = accountId, toAccountId = toAccountId, tag = tag,
        excludeFromBudget = excludeFromBudget, createdAt = createdAt, personId = personId,
        owed = owed, routeFrom = routeFrom, routeTo = routeTo, items = items, tripId = tripId,
        commitmentId = commitmentId, commitmentOptOut = commitmentOptOut, isRefund = isRefund
    )

    private suspend fun record(entity: String, id: Long, action: String, payload: String) {
        d.insertChange(ChangeHistory(entity = entity, entityId = id, action = action, payload = payload, changedAt = System.currentTimeMillis()))
    }

    /** Restoring a recycled txn must never leave it pointing at a missing or hidden account. */
    private suspend fun ensureAccount(id: Long) {
        if (id == 0L) return
        if (d.allAccounts().none { it.id == id }) {
            d.insertAccount(Account(id = id, name = "Restored account", type = "BANK"))
        } else {
            d.unarchiveAccount(id)
        }
    }

    /** A recycled row restored after its person was removed must not create a balance no tile can settle. */
    private suspend fun Txn.withoutMissingPerson(): Txn =
        if (personId != 0L && d.personById(personId) == null) copy(personId = 0L) else this

    /** Only split-generated expense rows are baked into Trip.spent; keep that counter in sync. */
    private suspend fun adjustTripSpent(t: Txn, delta: Double) {
        if (t.tripId == 0L || t.type != "EXPENSE" || t.tag != "trip") return
        val trip = d.tripById(t.tripId) ?: return
        val next = round2(trip.spent + delta)
        if (next >= 0.0 && next <= 1_000_000_000.0) d.updateTrip(trip.copy(spent = next))
    }

    /**
     * A committed expense settles that month's commitment. The commitment row is created lazily
     * from the head's current amount, so a backdated entry in a month with no row still links.
     * Income, transfers and people rows never carry a commitment.
     */
    private suspend fun linked(t: Txn): Txn {
        if (t.type != "EXPENSE") return t.copy(commitmentId = 0, commitmentOptOut = false, isRefund = false)
        if (t.commitmentOptOut || t.excludeFromBudget || t.isRefund) return t.copy(commitmentId = 0)
        val head = d.categoryByName(t.category, "EXPENSE")
        if (head == null || head.budgetExcluded || head.budgetRole != BudgetRole.COMMITTED) {
            return t.copy(commitmentId = 0)
        }
        val month = monthKeyOf(t.date)
        val existing = d.commitmentFor(t.category, month)
        if (existing != null) return t.copy(commitmentId = existing.id)
        val amount = d.allBudgets().firstOrNull { it.name == t.category }?.amount ?: 0.0
        val id = d.insertCommitment(
            Commitment(
                name = t.category, month = month, amount = round2(amount),
                dueDay = head.dueDay, createdAt = System.currentTimeMillis()
            )
        )
        return t.copy(commitmentId = id)
    }

    suspend fun save(t: Txn): Long = db.withTransaction {
        LedgerRules.requireValid(t)
        val row = linked(t)
        if (row.id == 0L) {
            val stamped = if (row.createdAt == 0L) row.copy(createdAt = System.currentTimeMillis()) else row
            val id = d.insert(stamped)
            adjustTripSpent(stamped, stamped.amount)
            id
        } else {
            val old = d.txnById(row.id)
            if (old != null && old != row) record("TXN", row.id, "EDIT", old.asJson().toString())
            val keepCreated = if (row.createdAt == 0L) old?.createdAt ?: System.currentTimeMillis() else row.createdAt
            val next = row.copy(createdAt = keepCreated)
            if (old != null) adjustTripSpent(old, -old.amount)
            d.update(next)
            adjustTripSpent(next, next.amount)
            next.id
        }
    }

    /** Restores one row idempotently; returns false if it was already restored from another path. */
    private suspend fun insertRestored(t: Txn, recycledId: Long): Boolean {
        val row = t.withoutMissingPerson()
        ensureAccount(row.accountId)
        row.toAccountId?.let { ensureAccount(it) }
        // Undo and Recycle Bin can both be actionable for the same row. Never insert twice.
        if (d.txnById(row.id) != null) {
            d.deleteDeletedTxn(recycledId)
            return false
        }
        d.insert(row)
        d.deleteDeletedTxn(recycledId)
        adjustTripSpent(row, row.amount)
        return true
    }

    /** Undo after a swipe-delete: put the row back and clear its Recycle Bin entry. */
    suspend fun restore(t: Txn) = db.withTransaction { insertRestored(t, t.id) }

    /** Returns true only when a live row was actually recycled, so stale UI callbacks cannot report a false deletion. */
    private suspend fun deleteOne(t: Txn): Boolean {
        // Settlement rows are the money trail behind settled debts; never recycle them.
        if (PeopleMath.isSettlement(t) || d.txnById(t.id) == null) return false
        d.deleteDeletedTxn(t.id)
        d.insertDeletedTxn(t.asDeleted())
        record("TXN", t.id, "DELETE", t.asJson().toString())
        d.delete(t)
        adjustTripSpent(t, -t.amount)
        return true
    }

    suspend fun delete(t: Txn): Boolean = db.withTransaction { deleteOne(t) }

    /** A split is one logical entry: deleting or undoing it must move every row together. */
    suspend fun groupRows(t: Txn): List<Txn> {
        val gid = splitGroupId(t.items)
        return if (gid == 0L) listOf(t) else d.allTxns().filter { splitGroupId(it.items) == gid }
    }

    suspend fun deleteGroup(t: Txn): List<Txn> = db.withTransaction {
        groupRows(t).filter { deleteOne(it) }
    }

    /** A group folded into a consolidated row must never come back from the bin as extra rows. */
    private suspend fun hasConsolidatedReplacement(gid: Long): Boolean = gid != 0L &&
        (d.allTxns().any { parseSplit(it.items)?.supersedes == gid } ||
            d.allDeletedTxns().any { parseSplit(it.items)?.supersedes == gid })

    /** Returns how many rows were really restored; superseded undo rows are skipped. */
    suspend fun restoreRows(rows: List<Txn>): Int = db.withTransaction {
        var restored = 0
        rows.forEach { t ->
            val gid = splitGroupId(t.items)
            if (gid == 0L || !hasConsolidatedReplacement(gid)) {
                if (insertRestored(t, t.id)) restored += 1
            }
        }
        restored
    }

    private suspend fun restoreDeletedOne(item: DeletedTxn): Boolean {
        val t = item.asTxn().withoutMissingPerson()
        return if (insertRestored(t, item.id)) {
            record("TXN", item.id, "RESTORE", t.asJson().toString())
            true
        } else false
    }

    /** Returns how many rows were really restored; 0 means the bin held only superseded duplicates. */
    suspend fun restoreDeleted(item: DeletedTxn): Int = db.withTransaction {
        val gid = splitGroupId(item.items)
        if (gid != 0L && hasConsolidatedReplacement(gid)) {
            // The logical bill already lives in one row. Clear the stale siblings and keep an audit trail.
            d.allDeletedTxns().filter { splitGroupId(it.items) == gid }.forEach { stale ->
                d.deleteDeletedTxn(stale.id)
                record("TXN", stale.id, "MERGED_CLEARED", "")
            }
            0
        } else if (gid == 0L) {
            if (restoreDeletedOne(item)) 1 else 0
        } else {
            var restored = 0
            d.allDeletedTxns().filter { splitGroupId(it.items) == gid }.forEach {
                if (restoreDeletedOne(it)) restored += 1
            }
            restored
        }
    }

    suspend fun deleteDeletedForever(id: Long) = db.withTransaction {
        val recycled = d.allDeletedTxns()
        val gid = recycled.firstOrNull { it.id == id }?.let { splitGroupId(it.items) } ?: 0L
        val ids = if (gid == 0L) listOf(id) else recycled.filter { splitGroupId(it.items) == gid }.map { it.id }
        ids.forEach { rid ->
            d.deleteDeletedTxn(rid)
            record("TXN", rid, "DELETE_FOREVER", "")
        }
    }

    /** Recycle-bin only: remove rows older than the retention window, including split siblings. */
    suspend fun pruneRecycleBin(): Int = db.withTransaction {
        val cutoff = RecycleMath.cutoff(System.currentTimeMillis())
        val recycled = d.allDeletedTxns()
        val old = recycled.filter { it.deletedAt < cutoff }
        if (old.isEmpty()) return@withTransaction 0
        val groups = old.map { splitGroupId(it.items) }.filter { it != 0L }.toSet()
        val ids = recycled.filter { it.deletedAt < cutoff || splitGroupId(it.items) in groups }.map { it.id }
        ids.forEach { rid ->
            d.deleteDeletedTxn(rid)
            record("TXN", rid, "RECYCLE_PRUNED", "")
        }
        ids.size
    }

    /** Caps the audit trail so a long-lived ledger can always produce a restorable backup. */
    suspend fun pruneHistory(): Int = db.withTransaction { d.pruneHistory(HISTORY_KEEP) }

    /** Manual empty-bin action after an explicit warning. Never touches live transactions. */
    suspend fun deleteAllDeletedForever(): Int = db.withTransaction {
        val ids = d.allDeletedTxns().map { it.id }
        ids.forEach { rid ->
            d.deleteDeletedTxn(rid)
            record("TXN", rid, "DELETE_FOREVER", "")
        }
        ids.size
    }

    suspend fun seedDefaultHeads() {
        DEFAULT_EXPENSE_CATEGORIES.forEachIndexed { i, it ->
            d.insertCategory(Category(it, "EXPENSE", defaultHeadIcon(it, "EXPENSE"), i))
        }
        DEFAULT_INCOME_CATEGORIES.forEachIndexed { i, it ->
            d.insertCategory(Category(it, "INCOME", defaultHeadIcon(it, "INCOME"), i))
        }
    }

    suspend fun saveAccount(a: Account) = db.withTransaction {
        if (a.isDefault) d.clearDefaultAccount()
        if (a.id == 0L) d.insertAccount(a) else d.updateAccount(a)
    }

    /**
     * Saves the account and its billing-cycle rule together. `null` cycle means "this card has
     * no statements". Nothing is versioned unless a rule field actually changed, so merely
     * opening and saving an account never creates a new boundary.
     */
    suspend fun saveAccountWithCycle(a: Account, cycle: CardCycleSetting?): Long = db.withTransaction {
        if (a.isDefault) d.clearDefaultAccount()
        val id = if (a.id == 0L) d.insertAccount(a) else { d.updateAccount(a); a.id }
        if (cycle == null) {
            d.clearCardCycleSettings(id)
            d.clearStatementMetas(id)
        } else {
            val next = cycle.copy(
                accountId = id,
                effectiveFrom = today(),
                statementDay = cycle.statementDay.coerceIn(1, 31),
                dueRule = if (cycle.dueRule == CardCycleMath.DAY_OF_MONTH) CardCycleMath.DAY_OF_MONTH else CardCycleMath.DAYS_AFTER,
                dueValue = if (cycle.dueRule == CardCycleMath.DAY_OF_MONTH)
                    cycle.dueValue.coerceIn(1, 31) else cycle.dueValue.coerceIn(0, 60),
                notifyDaysBefore = cycle.notifyDaysBefore.coerceIn(0, 60)
            )
            val latest = d.allCardCycleSettings().filter { it.accountId == id }.maxByOrNull { it.effectiveFrom }
            if (latest == null || latest.copy(effectiveFrom = 0L) != next.copy(effectiveFrom = 0L)) {
                d.upsertCardCycleSetting(next)
            }
        }
        id
    }

    /** Minimum due is optional and lives beside a closed statement; no statement is rewritten. */
    suspend fun setMinimumDue(accountId: Long, periodEnd: Long, value: Double?) = db.withTransaction {
        if (accountId == 0L || periodEnd <= 0L) return@withTransaction
        if (value == null || !value.isFinite() || value <= 0.005) {
            d.deleteStatementMeta(accountId, periodEnd)
        } else {
            d.upsertStatementMeta(StatementMeta(accountId, periodEnd, round2(value.coerceAtMost(1_000_000_000.0))))
        }
    }

    /** Archives an account and returns the pending prompt ids it removed. */
    suspend fun deleteAccount(id: Long): List<Long> = db.withTransaction {
        val pendingIds = d.allPending().filter { it.accountId == id }.map { it.id }
        // Archiving keeps transfer and settlement rows as audit history for balances and debts.
        d.allTxns().filter {
            (it.accountId == id || it.toAccountId == id) &&
                !PeopleMath.isSettlement(it) && it.type != "TRANSFER"
        }.forEach { t ->
            d.insertDeletedTxn(t.asDeleted())
            record("TXN", t.id, "DELETE", t.asJson().toString())
            adjustTripSpent(t, -t.amount)
        }
        d.deleteTxnsOfAccount(id)
        d.deleteRecurringOfAccount(id)
        d.deletePendingOfAccount(id)
        // Keep the account row so recycled transactions can still point at it.
        d.archiveAccount(id)
        record("ACCOUNT", id, "ARCHIVE", JSONObject().put("id", id).toString())
        pendingIds
    }

    /** Reconcile one account to a real-world balance with a dedicated Adjustment row. */
    suspend fun adjustBalance(accountId: Long, target: Double): Double = db.withTransaction {
        val a = d.allAccounts().firstOrNull { it.id == accountId }
            ?: error("Account not found.")
        val current = LedgerMath.balances(d.allTxns(), listOf(a))[accountId] ?: a.openingBalance
        val diff = round2(target - current)
        if (kotlin.math.abs(diff) < 0.005) return@withTransaction 0.0
        val txnId = insertAdjustment(accountId, diff, "Balance adjustment", "Adjusted to current balance")
        record("ACCOUNT", accountId, "BALANCE_ADJUST",
            JSONObject().put("from", current).put("to", target).put("txn", txnId)
                .put("sign", CardSignRepair.FIXED_SIGN).toString())
        diff
    }

    /** Appends one excluded-from-budget Adjustment row; the caller owns the transaction. */
    private suspend fun insertAdjustment(
        accountId: Long, diff: Double, merchant: String, note: String
    ): Long {
        val kind = if (diff > 0) "INCOME" else "EXPENSE"
        ensureAdjustmentHead(kind)
        return d.insert(Txn(
            type = kind, amount = round2(kotlin.math.abs(diff)), date = today(),
            merchant = merchant, note = note,
            category = "Adjustment", accountId = accountId, excludeFromBudget = true,
            createdAt = System.currentTimeMillis()
        ))
    }

    /**
     * Earlier card reconciles made while the form flipped a credit input to `-abs` left audit
     * rows that can be identified without guessing. Opening balances have no audit row and are
     * repaired by the fixed Edit account sheet instead.
     */
    suspend fun cardSignRepairCandidates(): List<CardSignRepair.Candidate> = db.withTransaction {
        CardSignRepair.candidates(d.allChangeHistory(), d.allAccounts())
    }

    /**
     * For each selected audit row, appends a compensating Adjustment and a BALANCE_REPAIR audit
     * entry. Original rows, backups and pending prompts are never edited or removed.
     */
    suspend fun repairCardSigns(historyIds: Set<Long>): Int = db.withTransaction {
        if (historyIds.isEmpty()) return@withTransaction 0
        val accounts = d.allAccounts()
        val chosen = CardSignRepair.candidates(d.allChangeHistory(), accounts)
            .filter { it.historyId in historyIds }
        var n = 0
        chosen.forEach { c ->
            val a = accounts.firstOrNull { it.id == c.accountId } ?: return@forEach
            val current = LedgerMath.balances(d.allTxns(), listOf(a))[c.accountId] ?: a.openingBalance
            if (kotlin.math.abs(round2(current + c.delta) - current) < 0.005) return@forEach
            insertAdjustment(
                c.accountId, c.delta,
                "Card credit correction", "Restored card credit after the old sign error"
            )
            record("ACCOUNT", c.accountId, CardSignRepair.ACTION_REPAIRED,
                JSONObject().put("from", current).put("to", round2(current + c.delta))
                    .put("repaired", c.historyId).put("recordedTo", c.to).toString())
            n++
        }
        n
    }

    private suspend fun ensureAdjustmentHead(kind: String) {
        if (d.categoryByName("Adjustment", kind) == null) {
            d.insertCategory(Category("Adjustment", kind,
                defaultHeadIcon("Adjustment", kind),
                d.allCategories().filter { it.kind == kind }.maxOfOrNull { it.sortOrder }?.plus(1) ?: 0))
        }
    }

    suspend fun oldSuspenseAdjustmentIds(): List<Long> = db.withTransaction {
        d.allTxns().filter { isOldSuspenseAdjustment(it) }.map { it.id }
    }

    suspend fun convertOldSuspenseAdjustments(ids: Set<Long>): Int = db.withTransaction {
        var n = 0
        d.allTxns().filter { it.id in ids && isOldSuspenseAdjustment(it) }.forEach { t ->
            ensureAdjustmentHead(t.type)
            save(t.copy(category = "Adjustment", excludeFromBudget = true, merchant = t.merchant.ifBlank { "Balance adjustment" }))
            n++
        }
        n
    }

    private fun isOldSuspenseAdjustment(t: Txn): Boolean {
        if (t.category != "Suspense" || !t.excludeFromBudget) return false
        val text = "${t.merchant} ${t.note}".lowercase()
        return "balance adjust" in text || "adjusted to current balance" in text
    }

    /**
     * One monthly budget B plus the three kinds of head. Past months are never rewritten, and a
     * head that leaves Bills keeps its history but loses the current month's row. Saving never
     * blocks because Bills + Limits exceed B; the Budget screen shows the over-plan calmly.
     */
    suspend fun setOverallBudget(amount: Double) = db.withTransaction {
        val clean = cleanOverallBudget(amount) ?: return@withTransaction d.deleteBudget(OVERALL)
        d.upsertBudget(Budget(OVERALL, clean))
    }

    /** Drops this month's commitment, releasing any expense that pointed at it. */
    private suspend fun dropCurrentCommitment(name: String, month: String = monthKey()) {
        val row = d.commitmentFor(name, month) ?: return
        d.allTxns().filter { it.commitmentId == row.id }
            .forEach { d.update(it.copy(commitmentId = 0, commitmentOptOut = true)) }
        d.deleteCommitment(row.id)
    }

    /**
     * Sets a head's role, amount (cap or commitment), optional due day and budget exclusion in one
     * write. Switching to Committed creates this month's row immediately; leaving Committed clears
     * only this month, so history stays honest.
     */
    suspend fun setHeadBudget(
        name: String, role: String, amount: Double, dueDay: Int, excluded: Boolean
    ) = db.withTransaction {
        val head = d.categoryByName(name, "EXPENSE") ?: throw IllegalArgumentException("Head not found.")
        val cleanRole = if (role == BudgetRole.COMMITTED || role == BudgetRole.PLANNED) role else BudgetRole.OPEN
        val cleanAmount = round2(amount.coerceIn(0.0, 1_000_000_000.0))
        require(cleanRole == BudgetRole.OPEN || cleanAmount > 0.0) { "Enter an amount for this head." }
        val cleanDue = if (cleanRole == BudgetRole.COMMITTED) dueDay.coerceIn(0, 31) else 0
        val standingBefore = d.allBudgets().firstOrNull { it.name == name }?.amount ?: 0.0
        when {
            cleanRole == BudgetRole.OPEN || cleanAmount <= 0.0 -> d.deleteBudget(name)
            else -> d.upsertBudget(Budget(name, cleanAmount))
        }
        if (cleanRole == BudgetRole.COMMITTED && !excluded && cleanAmount > 0.0) {
            val month = monthKey()
            val existing = d.commitmentFor(name, month)
            if (existing == null) {
                d.insertCommitment(
                    Commitment(
                        name = name, month = month, amount = cleanAmount, dueDay = cleanDue,
                        createdAt = System.currentTimeMillis()
                    )
                )
            } else {
                // A settled-below month carries a lowered row amount. Keep it while the bill's
                // standing ceiling is edited, so changing the due day or raising the ceiling
                // never clears this month's full & final marker.
                val settledBelow = standingBefore > 0.004 &&
                    existing.amount < round2(standingBefore) - 0.004
                d.updateCommitment(existing.id, if (settledBelow) existing.amount else cleanAmount, cleanDue)
            }
        } else if (cleanRole != BudgetRole.COMMITTED) {
            // Leaving Committed drops only this month's row, so history stays honest.
            dropCurrentCommitment(name)
        }
        d.setHeadBudget(name, cleanRole, cleanDue, excluded)
        record(
            "HEAD", 0L, "BUDGET",
            JSONObject().put("head", name).put("role", cleanRole).put("amount", cleanAmount)
                .put("dueDay", cleanDue).put("excluded", excluded).toString()
        )
    }

    /**
     * Saves or clears one head's standing daily target. A target only lowers that head's derived
     * Safe today share and stands from this month onward until cleared. Clearing removes every
     * saved month for the head so later months return to the plain monthly share.
     */
    suspend fun setDailyLimit(
        head: String, amount: Double?, month: String = monthKey()
    ) = db.withTransaction {
        val row = d.categoryByName(head, "EXPENSE") ?: throw IllegalArgumentException("Head not found.")
        if (amount == null || !amount.isFinite() || amount <= 0.0) {
            d.deleteDailyLimitsOfHead(row.name)
            record("HEAD", 0L, "DAILY_TARGET", JSONObject().put("head", row.name).put("cleared", true).toString())
            return@withTransaction
        }
        require(validDailyLimitMonth(month)) { "Invalid month." }
        val clean = round2(amount.coerceIn(0.0, 1_000_000_000.0))
        require(clean > 0.0) { "Enter a daily target above zero." }
        d.upsertDailyLimit(DailyLimit(head = row.name, month = month, amount = clean))
        record("HEAD", 0L, "DAILY_TARGET", JSONObject().put("head", row.name).put("month", month)
            .put("amount", clean).toString())
    }

    /** Keep a head's role and amount but stop counting it toward the budget. */
    suspend fun setHeadExcluded(name: String, excluded: Boolean) = db.withTransaction {
        val head = d.categoryByName(name, "EXPENSE") ?: return@withTransaction
        val amount = d.allBudgets().firstOrNull { it.name == name }?.amount ?: 0.0
        val role = if (head.budgetRole != BudgetRole.OPEN && amount <= 0.0) BudgetRole.OPEN else head.budgetRole
        setHeadBudget(name, role, amount, head.dueDay, excluded)
    }

    /** Creates any missing commitment rows for [month]; settled history is never touched. */
    suspend fun ensureMonthlyCommitments(month: String = monthKey()) = db.withTransaction {
        val amounts = d.allBudgets().associate { it.name to it.amount }
        d.allCategories().filter {
            it.kind == "EXPENSE" && it.budgetRole == BudgetRole.COMMITTED && !it.budgetExcluded
        }.forEach { head ->
            val amount = amounts[head.name] ?: 0.0
            if (amount <= 0.0) return@forEach
            val existing = d.commitmentFor(head.name, month)
            if (existing == null) {
                d.insertCommitment(
                    Commitment(
                        name = head.name, month = month, amount = round2(amount),
                        dueDay = head.dueDay, createdAt = System.currentTimeMillis()
                    )
                )
            } else if (existing.dueDay != head.dueDay) {
                d.updateCommitment(existing.id, existing.amount, head.dueDay)
            }
        }
    }

    /** "Not this commitment": unlink one expense and stop it from auto-linking again. */
    suspend fun unlinkCommitment(id: Long) = db.withTransaction {
        d.txnById(id)?.let { d.update(it.copy(commitmentId = 0, commitmentOptOut = true)) }
    }

    suspend fun relinkCommitment(id: Long) = db.withTransaction {
        val t = d.txnById(id) ?: return@withTransaction
        d.update(linked(t.copy(commitmentOptOut = false)))
    }

    /**
     * Marks a bill month full & final at [actualPaid]. Expenses already logged in that head and
     * month count toward it; any difference is added as a linked expense on [accountId]. The
     * standing ceiling is untouched: paying below it lowers only this month's row, so the unused
     * part returns to Flexible balance while next month reserves the full ceiling again. Paying
     * above it keeps the ceiling on the row and the extra is covered from Flexible balance.
     */
    suspend fun settleBill(
        name: String, actualPaid: Double, accountId: Long, month: String = monthKey()
    ) = db.withTransaction {
        require(validDailyLimitMonth(month)) { "Invalid month." }
        val head = d.categoryByName(name, "EXPENSE") ?: throw IllegalArgumentException("Head not found.")
        val standing = d.allBudgets().firstOrNull { it.name == name }?.amount ?: 0.0
        require(head.budgetRole == BudgetRole.COMMITTED && !head.budgetExcluded && standing > 0.0) {
            "Choose a bill with a ceiling first."
        }
        require(actualPaid.isFinite() && actualPaid > 0.0) { "Enter the amount you paid." }
        require(actualPaid <= 1_000_000_000.0) { "That amount is too large." }
        val clean = round2(actualPaid)
        require(clean > 0.0) { "Enter the amount you paid." }
        val ceiling = round2(standing)
        val zone = ZoneId.systemDefault()
        val ym = YearMonth.parse(month)
        val from = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        // Same net-paid rule as budgetSettledByHead: linked to this head, not opted out,
        // not excluded from the budget, refunds subtract.
        val logged = d.allTxns().asSequence()
            .filter {
                it.type == "EXPENSE" && !it.excludeFromBudget && it.date in from until to &&
                    it.category == name && !it.commitmentOptOut
            }
            .sumOf { if (it.isRefund) -it.myAmount else it.myAmount }
        require(clean >= logged - 0.004) {
            "Enter at least what is already logged, or edit those entries first."
        }
        val delta = round2(clean - logged)
        val existing = d.commitmentFor(name, month)
        val dueDay = existing?.dueDay ?: head.dueDay
        val rowId = existing?.id ?: d.insertCommitment(
            Commitment(
                name = name, month = month, amount = ceiling, dueDay = dueDay,
                createdAt = System.currentTimeMillis()
            )
        )
        if (delta > 0.004) {
            require(accountId != 0L && d.allAccounts().any { it.id == accountId }) {
                "Choose an account for the extra amount."
            }
            val now = LocalDate.now()
            val targetDate = if (ym == YearMonth.from(now)) now else ym.atDay(
                if (dueDay in 1..ym.lengthOfMonth()) dueDay else ym.lengthOfMonth()
            )
            d.insert(
                Txn(
                    type = "EXPENSE", amount = delta, merchant = name, note = "Full & final",
                    date = targetDate.atStartOfDay(zone).toInstant().toEpochMilli(),
                    category = name, accountId = accountId,
                    createdAt = System.currentTimeMillis(), commitmentId = rowId
                )
            )
        }
        val stored = if (clean < ceiling - 0.004) clean else ceiling
        d.updateCommitment(rowId, stored, dueDay)
        record(
            "HEAD", 0L, "SETTLE",
            JSONObject().put("head", name).put("month", month).put("amount", clean)
                .put("ceiling", ceiling).put("added", delta).put("stored", stored).toString()
        )
    }

    /** Puts this month's bill back to the standing ceiling so it reserves the full amount again. */
    suspend fun reopenBill(name: String, month: String = monthKey()) = db.withTransaction {
        require(validDailyLimitMonth(month)) { "Invalid month." }
        d.categoryByName(name, "EXPENSE") ?: throw IllegalArgumentException("Head not found.")
        val standing = round2(d.allBudgets().firstOrNull { it.name == name }?.amount ?: 0.0)
        require(standing > 0.0) { "Choose a bill with a ceiling first." }
        val existing = d.commitmentFor(name, month) ?: return@withTransaction
        if (kotlin.math.abs(existing.amount - standing) <= 0.004) return@withTransaction
        d.updateCommitment(existing.id, standing, existing.dueDay)
        record(
            "HEAD", 0L, "REOPEN",
            JSONObject().put("head", name).put("month", month).put("from", existing.amount)
                .put("amount", standing).put("ceiling", standing).toString()
        )
    }

    /** Kept for callers that only know a name; the role decides what the amount means. */
    suspend fun setBudget(name: String, amount: Double) = db.withTransaction {
        // Daily caps share the budgets table under D| and are independent of the monthly role.
        if (name.startsWith(DAY_PREFIX)) {
            val clean = round2(amount.coerceIn(0.0, 1_000_000_000.0))
            if (clean <= 0.0) d.deleteBudget(name) else d.upsertBudget(Budget(name, clean))
            return@withTransaction
        }
        if (name == OVERALL) {
            setOverallBudget(amount)
        } else {
            val head = d.categoryByName(name, "EXPENSE")
            if (head == null) {
                if (amount <= 0) d.deleteBudget(name) else d.upsertBudget(Budget(name, amount))
            } else if (amount <= 0) {
                setHeadBudget(head.name, BudgetRole.OPEN, 0.0, 0, head.budgetExcluded)
            } else {
                setHeadBudget(head.name, head.budgetRole, amount, head.dueDay, head.budgetExcluded)
            }
        }
    }

    suspend fun saveWithRepeat(t: Txn, repeat: String, pendingId: Long): SaveOutcome = db.withTransaction {
        val savedId = save(t)
        if (t.id == 0L && repeat != "NEVER") d.insertRecurring(
            Recurring(
                type = t.type, amount = t.amount, merchant = t.merchant, note = t.note, category = t.category,
                accountId = t.accountId, toAccountId = t.toAccountId, tag = t.tag,
                excludeFromBudget = t.excludeFromBudget, freq = repeat, nextDue = nextDate(t.date, repeat)
            )
        )
        SaveOutcome(savedId, closePrompts(t.takeIf { it.id == 0L }, pendingId))
    }

    /**
     * Closes payment prompts this entry answers. Only `pending` rows are deleted; the ledger,
     * budgets, backups and schema are untouched. A new expense or income on a prompt's linked
     * account (or a fresh unlinked prompt) is that payment, logged by hand.
     */
    private suspend fun closePrompts(t: Txn?, explicitId: Long): List<Long> {
        val ids = PendingPromptMatch.closedBySave(d.allPending(), explicitId, t, System.currentTimeMillis())
        ids.forEach { d.deletePending(it) }
        return ids
    }

    /** Prompts older than [olderThanMs] no longer describe anything the user remembers. */
    suspend fun expirePrompts(olderThanMs: Long): List<Long> = db.withTransaction {
        val cutoff = System.currentTimeMillis() - olderThanMs
        val ids = d.pendingBefore(cutoff).map { it.id }
        ids.forEach { d.deletePending(it) }
        ids
    }

    /** One save for a custom split: drop rows that were removed, write the rest as a set. */
    suspend fun saveRows(rows: List<Txn>, removeIds: List<Long>, repeat: String, pendingId: Long): List<Long> = db.withTransaction {
        val keep = rows.map { it.id }.toSet()
        val replacementGroups = rows.mapNotNull { parseSplit(it.items)?.supersedes?.takeIf { it != 0L } }.toSet()
        removeIds.distinct().filter { it != 0L && it !in keep }.forEach { id ->
            d.txnById(id)?.let { old ->
                if (delete(old)) {
                    val gid = splitGroupId(old.items)
                    // Old person rows are now represented by the consolidated row's shares.
                    // Leaving them in the bin would let a later restore double-count the bill.
                    if (gid != 0L && gid in replacementGroups) {
                        d.deleteDeletedTxn(id)
                        record("TXN", id, "MERGED_CLEARED", old.asJson().toString())
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            return@withTransaction closePrompts(null, pendingId)
        }
        rows.forEach { save(it) }
        val first = rows.first()
        if (first.id == 0L && repeat != "NEVER" && rows.none { splitGroupId(it.items) != 0L }) d.insertRecurring(
            Recurring(
                type = first.type, amount = first.amount, merchant = first.merchant, note = first.note,
                category = first.category, accountId = first.accountId, toAccountId = first.toAccountId,
                tag = first.tag, excludeFromBudget = first.excludeFromBudget, freq = repeat,
                nextDue = nextDate(first.date, repeat)
            )
        )
        closePrompts(rows.firstOrNull()?.takeIf { it.id == 0L }, pendingId)
    }

    /**
     * Repayments recorded from the entry sheet go through settlePerson, so an open group or trip
     * debt closes exactly like it does from People → Repaid. One row per person keeps the money
     * trail honest when a friend pays for more than their own share.
     */
    suspend fun saveSettlements(rows: List<Txn>, removeIds: List<Long>, pendingId: Long): List<Long> = db.withTransaction {
        removeIds.distinct().filter { it != 0L && rows.none { r -> r.id == it } }.forEach { id ->
            d.txnById(id)?.let { delete(it) }
        }
        rows.forEach { settlePerson(it) }
        closePrompts(rows.firstOrNull()?.takeIf { it.id == 0L }, pendingId)
    }

    /** Creates every repeating transaction that has come due (catches up if the app wasn't opened). */
    suspend fun materializeDue(): Int = db.withTransaction {
        val td = today()
        var n = 0
        for (r in d.allRecurring()) {
            var due = RecurringMath.nextDueAfterPause(r, td)
            var guard = 0
            while (due <= td && guard++ < 400) {
                d.insert(
                    linked(Txn(
                        type = r.type, amount = r.amount, merchant = r.merchant, note = r.note, date = due,
                        category = r.category, accountId = r.accountId, toAccountId = r.toAccountId,
                        tag = r.tag, excludeFromBudget = r.excludeFromBudget,
                        createdAt = System.currentTimeMillis()
                    ))
                )
                n++
                due = nextDate(due, r.freq)
            }
            val expired = r.pausedUntil in 1..td
            if (due != r.nextDue || expired) {
                d.updateRecurring(r.copy(nextDue = due, pausedUntil = if (expired) 0L else r.pausedUntil))
            }
        }
        n
    }

    /** Skipped dates never become ledger rows; the repeat resumes after `until`. */
    suspend fun pauseRecurring(id: Long, until: Long) = d.allRecurring()
        .firstOrNull { it.id == id }?.let { r ->
            d.updateRecurring(r.copy(
                pausedUntil = until,
                nextDue = RecurringMath.nextDueAfterPause(r.copy(pausedUntil = until), today())
            ))
        }

    /** Resume early at the date chosen by the user. */
    suspend fun resumeRecurring(id: Long, nextDue: Long = today()) = d.allRecurring()
        .firstOrNull { it.id == id }?.let { r ->
            d.updateRecurring(r.copy(pausedUntil = 0L, nextDue = nextDue))
        }

    suspend fun deleteRecurring(id: Long) = d.deleteRecurring(id)
    suspend fun deletePending(id: Long) = d.deletePending(id)
    suspend fun pendingCount(): Int = d.pendingCount()
    suspend fun clearPendingExtras() = d.clearPendingExtras()
    suspend fun addCategory(name: String, kind: String, icon: String = "") = db.withTransaction {
        val clean = HeadsMath.cleanName(name)
        require(clean.isNotBlank()) { "Name is required." }
        require(kind in setOf("EXPENSE", "INCOME")) { "Invalid head type." }
        require(icon.isEmpty() || icon in HEAD_ICON_MAP) { "Unknown icon." }
        require(d.categoryByName(clean, kind) == null) { "A head with that name already exists." }
        val next = d.allCategories().filter { it.kind == kind }.maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
        d.insertCategory(Category(clean, kind, icon, next))
    }

    suspend fun deleteCategory(name: String, kind: String) = db.withTransaction {
        d.deleteCategory(name, kind)
        if (kind == "EXPENSE") {
            d.deleteBudget(name)
            d.deleteBudget(DAY_PREFIX + name)
            d.deleteDailyLimitsOfHead(name)
            // A deleted head takes its monthly commitment rows with it, so a later head with the
            // same name never inherits a stale amount.
            d.deleteCommitments(name)
        }
    }

    /** Hidden heads stay in old transactions but leave pickers and the quick strip. */
    suspend fun setCategoryHidden(name: String, kind: String, hidden: Boolean) = db.withTransaction {
        require(d.categoryByName(name, kind) != null) { "Head not found." }
        d.setCategoryHidden(name, kind, hidden)
    }

    suspend fun setCategoryIcon(name: String, kind: String, icon: String) = db.withTransaction {
        require(d.categoryByName(name, kind) != null) { "Head not found." }
        require(icon.isEmpty() || icon in HEAD_ICON_MAP) { "Unknown icon." }
        d.setCategoryIcon(name, kind, icon)
    }

    /** Order is per kind. A stale or partial list is rejected instead of silently reordering. */
    suspend fun reorderCategories(kind: String, names: List<String>) = db.withTransaction {
        require(kind in setOf("EXPENSE", "INCOME")) { "Invalid head type." }
        val existing = d.allCategories().filter { it.kind == kind }.map { it.name }.toSet()
        require(names.size == existing.size && names.toSet() == existing) { "Head list is out of date." }
        names.forEachIndexed { i, n -> d.setCategoryOrder(n, kind, i) }
    }

    /** Renaming keeps past transactions, recycled rows, repeats and budgets pointing at the new name. */
    suspend fun renameCategory(name: String, kind: String, raw: String) = db.withTransaction {
        val clean = HeadsMath.cleanName(raw)
        require(clean.isNotBlank()) { "Name is required." }
        require(clean != name) { "Choose a different name." }
        require(d.categoryByName(name, kind) != null) { "Head not found." }
        require(d.categoryByName(clean, kind) == null) { "A head with that name already exists." }
        val budgets = if (kind == "EXPENSE") {
            d.allBudgets().filter { it.name == name || it.name == DAY_PREFIX + name }
        } else emptyList()
        budgets.forEach { b ->
            val next = if (b.name == name) clean else DAY_PREFIX + clean
            require(d.allBudgets().none { it.name == next }) { "A budget with that name already exists." }
        }
        d.renameCategoryRow(name, kind, clean)
        d.renameTxnCategory(name, kind, clean)
        d.renameDeletedTxnCategory(name, kind, clean)
        d.renameRecurringCategory(name, kind, clean)
        if (kind == "EXPENSE") {
            d.renameCommitments(name, clean)
            d.renameDailyLimits(name, clean)
            budgets.forEach { b ->
                d.deleteBudget(b.name)
                d.upsertBudget(b.copy(name = if (b.name == name) clean else DAY_PREFIX + clean))
            }
        }
        record("HEAD", 0L, "RENAME", JSONObject().put("kind", kind).put("from", name).put("to", clean).toString())
    }
    suspend fun markNoSpend(day: Long) = d.insertMark(DayMark(day))
    suspend fun addPerson(name: String): Long = db.withTransaction {
        val clean = PeopleMath.name(name)
        require(clean.isNotBlank()) { "Name is required." }
        val id = d.insertPerson(Person(name = clean))
        record("PERSON", id, "CREATE", JSONObject().put("name", clean).toString())
        id
    }
    suspend fun personById(id: Long): Person? = d.personById(id)

    suspend fun deletePerson(id: Long) = db.withTransaction {
        d.personById(id)?.let { p ->
            record("PERSON", id, "DELETE", JSONObject().put("id", p.id).put("name", p.name).toString())
        }
        d.allTxns().filter { it.personId == id }.forEach { t ->
            record("TXN", t.id, "PERSON_DETACH", t.asJson().toString())
        }
        // Split metadata is separate from personId; scrub it too, or editing an old split
        // would silently recreate a balance for a person who no longer exists.
        d.allTxns().forEach { t ->
            val sp = parseSplit(t.items)
            if (sp != null && id in sp.shares) d.update(t.copy(items = attachSplit(t.items, sp.copy(shares = sp.shares - id))))
        }
        d.allDeletedTxns().forEach { item ->
            val sp = parseSplit(item.items)
            if (sp != null && id in sp.shares) d.updateDeletedTxn(item.copy(items = attachSplit(item.items, sp.copy(shares = sp.shares - id))))
        }
        // Income rows name people in the same JSON column; a removed person must not linger there.
        d.allTxns().forEach { t ->
            if (id in incomePeople(t.items)) d.update(t.copy(items = detachIncomePerson(t.items, id)))
        }
        d.allDeletedTxns().forEach { item ->
            if (id in incomePeople(item.items)) d.updateDeletedTxn(item.copy(items = detachIncomePerson(item.items, id)))
        }
        d.detachPerson(id)
        d.detachDeletedPerson(id)
        d.deleteGroupMembersOfPerson(id); d.deleteGroupDebtsOfPerson(id)
        d.deleteTripMembersOfPerson(id); d.deleteTripDebtsOfPerson(id)
        d.deletePerson(id)
    }
    suspend fun addTxn(t: Txn) { save(t) }
    suspend fun savePerson(p: Person): Long = db.withTransaction {
        val clean = PeopleMath.name(p.name)
        require(clean.isNotBlank()) { "Name is required." }
        val row = p.copy(
            name = clean, relation = p.relation.trim().take(50),
            phone = p.phone.trim().take(24), note = p.note.trim().take(300)
        )
        if (p.id == 0L) {
            val id = d.insertPerson(row)
            record("PERSON", id, "CREATE", JSONObject().put("name", clean).toString())
            id
        } else {
            d.updatePerson(row)
            record("PERSON", p.id, "EDIT", JSONObject().put("name", clean).toString())
            p.id
        }
    }

    /** Splits whole rupees into paise so the saved shares always add back to the exact bill. */
    private fun splitCents(totalCents: Long, parts: List<Pair<Long, Double>>): Map<Long, Long> {
        val sum = parts.sumOf { it.second }
        require(sum > 0.0 && sum.isFinite()) { "Invalid split weights." }
        require(parts.all { it.second >= 0.0 && it.second.isFinite() }) { "Split weights must be positive." }
        val raw = parts.map { totalCents * it.second / sum }
        val cents = raw.map { floor(it).toLong() }.toMutableList()
        var left = totalCents - cents.sum()
        val order = raw.indices.sortedByDescending { raw[it] - cents[it] }
        var i = 0
        while (left > 0 && order.isNotEmpty()) {
            cents[order[i % order.size]]++
            left--
            i++
        }
        return parts.mapIndexed { idx, part -> part.first to cents[idx] }.toMap()
    }

    /**
     * Saves an occasion split. paidBy = 0 means you paid; otherwise it is the person who paid.
     * You are always a participant. The group card records every person's debt to the payer;
     * the normal ledger only records debts involving you, so a person page stays uncluttered.
     */
    suspend fun saveGroup(
        name: String, note: String, members: List<Long>, total: Double,
        mode: String, weights: Map<Long, Double>, paidBy: Long, accountId: Long, date: Long
    ): Long = db.withTransaction {
        val trimmed = name.trim()
        require(trimmed.isNotBlank()) { "Group name is required." }
        require(total > 0.0 && total.isFinite() && total <= 1_000_000_000.0) { "Invalid group total." }
        require(members.isNotEmpty()) { "Choose at least one person." }
        require(members.size == members.toSet().size) { "A person is selected twice." }
        val known = d.allPersons().map { it.id }.toSet()
        require(members.all { it in known }) { "Group references a missing person." }
        require(paidBy == 0L || paidBy in members) { "Payer must be one of the selected people." }
        if (paidBy == 0L) require(accountId != 0L) { "Choose an account for your payment." }
        require(date in 0L..4_102_444_800_000L) { "Group date out of range." }

        val peopleOrder = d.allPersons().map { it.id }
        val participants = listOf(0L) + peopleOrder.filter { it in members.toSet() }
        val totalCents = Math.round(total * 100.0)
        val shares = splitCents(totalCents, participants.map { it to (weights[it] ?: 1.0) })
        val gid = d.insertGroup(OccasionGroup(name = trimmed.take(80), note = note.trim().take(300), createdAt = System.currentTimeMillis()))
        members.forEach { d.insertGroupMember(GroupMember(gid, it)) }
        // Everyone except the payer owes the payer their own share. This keeps the whole
        // group visible inside the group card while the person page still shows only your own dealings.
        participants.filter { it != paidBy }.forEach { p ->
            val cents = shares[p] ?: 0L
            if (cents > 0L) d.insertGroupDebt(GroupDebt(groupId = gid, fromPersonId = p, toPersonId = paidBy, amount = cents / 100.0))
        }
        val noteText = "Group · ${trimmed.take(60)}"
        val now = System.currentTimeMillis()
        for (p in participants) {
            val cents = shares[p] ?: 0L
            if (cents <= 0L) continue
            val share = cents / 100.0
            val t = when {
                paidBy == 0L && p == 0L -> Txn(type = "EXPENSE", amount = share, note = noteText, date = date,
                    category = "People", accountId = accountId, createdAt = now)
                paidBy == 0L -> Txn(type = "EXPENSE", amount = share, note = noteText, date = date,
                    category = "People", accountId = accountId, personId = p, owed = share, createdAt = now)
                p == 0L -> Txn(type = "PERSON_ADJ", amount = share, note = noteText, date = date,
                    category = "People", accountId = 0, personId = paidBy, owed = -share, createdAt = now)
                else -> continue
            }
            d.insert(t)
        }
        record("GROUP", gid, "CREATE", JSONObject().put("name", trimmed).put("total", total)
            .put("mode", mode).put("paidBy", paidBy).toString())
        gid
    }

    suspend fun deleteGroup(id: Long) = db.withTransaction {
        record("GROUP", id, "DELETE", "")
        d.deleteGroupMembers(id)
        d.deleteGroupDebts(id)
        d.deleteGroup(id)
    }

    /** Settles one group debt that involves you, using the existing person-balance ledger. */
    suspend fun settleGroupDebt(debt: GroupDebt, accountId: Long) = db.withTransaction {
        require(debt.fromPersonId == 0L || debt.toPersonId == 0L) { "This debt is between two other people." }
        require(accountId != 0L) { "Choose an account." }
        // Conditional update is the guard: two rapid taps cannot write two settlement rows.
        require(d.settleGroupDebt(debt.id) == 1) { "Debt is already settled." }
        val other = if (debt.fromPersonId == 0L) debt.toPersonId else debt.fromPersonId
        val t = if (debt.fromPersonId == 0L) {
            Txn(type = "PERSON_OUT", amount = debt.amount, note = "Group · settled", date = today(),
                category = "People", accountId = accountId, personId = other, owed = debt.amount,
                createdAt = System.currentTimeMillis())
        } else {
            Txn(type = "PERSON_IN", amount = debt.amount, note = "Group · settled", date = today(),
                category = "People", accountId = accountId, personId = other, owed = -debt.amount,
                createdAt = System.currentTimeMillis())
        }
        d.insert(t)
        record("GROUP_DEBT", debt.id, "SETTLE", JSONObject().put("amount", debt.amount).toString())
    }

    /** Saves a person settlement and closes matching open group debts that it fully covers. */
    suspend fun settlePerson(t: Txn) = db.withTransaction {
        require(t.personId != 0L) { "Choose a person to settle." }
        d.insert(t)
        val youPay = t.type == "PERSON_OUT"
        val theyPay = t.type == "PERSON_IN"
        if (!youPay && !theyPay) return@withTransaction
        var left = t.amount
        for (debt in d.openGroupDebtsWith(t.personId)) {
            if (left <= 0.005) break
            val directionMatches = if (youPay) debt.fromPersonId == 0L else debt.fromPersonId == t.personId
            if (!directionMatches || debt.amount > left + 0.005) continue
            if (d.settleGroupDebt(debt.id) == 1) {
                left -= debt.amount
                record("GROUP_DEBT", debt.id, "SETTLE", JSONObject().put("amount", debt.amount).put("via", t.type).toString())
            }
        }
        for (debt in d.openTripDebtsWith(t.personId)) {
            if (left <= 0.005) break
            val directionMatches = if (youPay) debt.fromPersonId == 0L else debt.fromPersonId == t.personId
            if (!directionMatches) continue
            val portion = minOf(debt.amount, left)
            if (portion <= 0.005) continue
            if (portion >= debt.amount - 0.005) {
                if (d.settleTripDebt(debt.id, debt.note) == 1) {
                    left -= debt.amount
                    record("TRIP_DEBT", debt.id, "SETTLE", JSONObject().put("amount", debt.amount).put("via", t.type).toString())
                }
            } else {
                val remaining = round2(debt.amount - portion)
                if (remaining > 0.005 && d.partiallyPayTripDebt(debt.id, debt.amount, remaining) == 1) {
                    left = round2(left - portion)
                    record("TRIP_DEBT", debt.id, "PARTIAL", JSONObject().put("paid", portion)
                        .put("remaining", remaining).put("via", t.type).toString())
                }
            }
        }
    }

    // ---------- trips ----------

    /** Creates or edits a trip. You are always a member; archived trips keep their history. */
    suspend fun saveTrip(
        id: Long, name: String, place: String, startDate: Long, endDate: Long,
        budget: Double, note: String, members: List<Long>
    ): Long = db.withTransaction {
        val trimmed = name.trim()
        require(trimmed.isNotBlank()) { "Event name is required." }
        require(startDate in 0L..4_102_444_800_000L && endDate in startDate..4_102_444_800_000L) { "Invalid event dates." }
        require(budget >= 0.0 && budget.isFinite() && budget <= 1_000_000_000.0) { "Invalid event budget." }
        val people = members.filter { it != 0L }.distinct()
        val known = d.allPersons().map { it.id }.toSet()
        require(people.all { it in known }) { "Event references a missing person." }
        val now = System.currentTimeMillis()
        val cleanPlace = place.trim().take(80)
        val cleanNote = note.trim().take(300)
        val cleanName = trimmed.take(80)
        val tid = if (id == 0L) {
            d.insertTrip(Trip(name = cleanName, place = cleanPlace, startDate = startDate, endDate = endDate,
                budget = round2(budget), note = cleanNote, createdAt = now))
        } else {
            val old = d.tripById(id) ?: throw IllegalArgumentException("Event not found.")
            d.updateTrip(old.copy(name = cleanName, place = cleanPlace, startDate = startDate,
                endDate = endDate, budget = round2(budget), note = cleanNote))
            id
        }
        // Nobody with an unpaid or settled debt can be dropped from the trip: that would
        // leave a debt pointing at a non-member and make later backups fail validation.
        val owedPeople = if (id == 0L) emptySet() else d.allTripDebts().filter { it.tripId == tid }
            .flatMap { listOf(it.fromPersonId, it.toPersonId) }.filter { it != 0L }.toSet()
        d.deleteTripMembers(tid)
        (listOf(0L) + people + owedPeople).distinct().forEach { d.insertTripMember(TripMember(tid, it)) }
        record("TRIP", tid, if (id == 0L) "CREATE" else "EDIT",
            JSONObject().put("name", cleanName).put("people", people.size).toString())
        tid
    }

    /** Archiving hides a trip without touching its expenses or debts. */
    suspend fun setTripArchived(id: Long, archived: Boolean) = db.withTransaction {
        d.setTripArchived(id, archived)
        record("TRIP", id, if (archived) "ARCHIVE" else "RESTORE", "")
    }

    /** Permanent removal: trip metadata, members and debts go; ledger rows stay, only their trip link clears. */
    suspend fun deleteTrip(id: Long) = db.withTransaction {
        record("TRIP", id, "DELETE", "")
        d.deleteTripDebts(id)
        d.deleteTripMembers(id)
        d.clearTxnTripLink(id)
        d.clearDeletedTxnTripLink(id)
        d.deleteTrip(id)
    }

    /**
     * Records something paid on the trip. payer 0 means you paid from your account; otherwise
     * a member paid. Every share becomes a trip debt between two members so the trip shows all
     * of them, while the normal ledger only gets rows for debts involving you.
     */
    suspend fun addTripExpense(
        tripId: Long, title: String, amount: Double, payer: Long, participants: List<Long>,
        weights: Map<Long, Double>, accountId: Long, date: Long
    ) = db.withTransaction {
        val trip = d.tripById(tripId) ?: throw IllegalArgumentException("Event not found.")
        require(!trip.archived) { "Event is archived." }
        val cleanTitle = title.trim().ifBlank { "Event expense" }
        require(amount > 0.0 && amount.isFinite() && amount <= 1_000_000_000.0) { "Invalid amount." }
        require(date in 0L..4_102_444_800_000L) { "Expense date out of range." }
        val members = d.allTripMembers().filter { it.tripId == tripId }.map { it.personId }.toSet()
        val sharesOf = participants.distinct()
        require(sharesOf.isNotEmpty() && payer in sharesOf) { "Payer must be one of the people sharing this." }
        require(sharesOf.all { it in members }) { "Choose people from this event." }
        require(weights.values.all { it >= 0.0 && it.isFinite() } && weights.values.any { it > 0.0 }) { "Invalid split weights." }
        if (payer == 0L) require(accountId != 0L) { "Choose an account for your payment." }
        val cents = splitCents(Math.round(amount * 100.0), sharesOf.map { it to (weights[it] ?: 1.0) })
        val now = System.currentTimeMillis()
        val label = cleanTitle.take(60)
        val note = "Event · $label"
        sharesOf.filter { it != payer }.forEach { p ->
            val share = cents[p] ?: 0L
            if (share > 0L) d.insertTripDebt(TripDebt(tripId = tripId, fromPersonId = p, toPersonId = payer,
                amount = share / 100.0, note = label, createdAt = now))
        }
        if (payer == 0L) {
            val mine = cents[0L] ?: 0L
            if (mine > 0L) d.insert(Txn(type = "EXPENSE", amount = mine / 100.0, note = note, date = date,
                category = "Trips & travel", accountId = accountId, tag = "trip", tripId = tripId, createdAt = now))
            sharesOf.filter { it != 0L }.forEach { p ->
                val share = cents[p] ?: 0L
                if (share > 0L) d.insert(Txn(type = "EXPENSE", amount = share / 100.0, note = note, date = date,
                    category = "Trips & travel", accountId = accountId, personId = p, owed = share / 100.0,
                    tripId = tripId, createdAt = now))
            }
        } else {
            val mine = cents[0L] ?: 0L
            if (mine > 0L) d.insert(Txn(type = "PERSON_ADJ", amount = mine / 100.0, note = note, date = date,
                category = "People", accountId = 0, personId = payer, owed = -(mine / 100.0), tag = "trip",
                tripId = tripId, createdAt = now))
        }
        val updatedSpent = round2(trip.spent + amount)
        require(updatedSpent <= 1_000_000_000.0) { "Event total is too large." }
        d.updateTrip(trip.copy(spent = updatedSpent))
        record("TRIP", tripId, "EXPENSE", JSONObject().put("title", label).put("amount", amount)
            .put("payer", payer).toString())
    }

    /**
     * Settles one trip debt. Debts involving you move real money through an account; debts
     * between two other members are settled between them and only change the trip record.
     */
    suspend fun settleTripDebt(debt: TripDebt, accountId: Long, note: String) = db.withTransaction {
        val message = note.trim().take(200)
        val finalNote = if (message.isBlank()) debt.note else "${debt.note} · $message".take(200)
        require(d.settleTripDebt(debt.id, finalNote) == 1) { "Debt is already settled." }
        if (debt.fromPersonId == 0L || debt.toPersonId == 0L) {
            require(accountId != 0L) { "Choose an account." }
            val other = if (debt.fromPersonId == 0L) debt.toPersonId else debt.fromPersonId
            val t = if (debt.fromPersonId == 0L) {
                Txn(type = "PERSON_OUT", amount = debt.amount, note = message.ifBlank { "Event · settled" },
                    date = today(), category = "People", accountId = accountId, personId = other,
                    owed = debt.amount, tripId = debt.tripId, createdAt = System.currentTimeMillis())
            } else {
                Txn(type = "PERSON_IN", amount = debt.amount, note = message.ifBlank { "Event · settled" },
                    date = today(), category = "People", accountId = accountId, personId = other,
                    owed = -debt.amount, tripId = debt.tripId, createdAt = System.currentTimeMillis())
            }
            d.insert(t)
        }
        val via = if (debt.fromPersonId != 0L && debt.toPersonId != 0L) "members" else message.ifBlank { "account" }
        record("TRIP_DEBT", debt.id, "SETTLE", JSONObject().put("amount", debt.amount)
            .put("via", via).toString())
    }

    // ---------- CSV (Storage Access Framework URIs; no storage permission) ----------
    private val header = "date,type,amount,merchant,note,category,account,to_account,tag,exclude_from_budget"
    private val zone get() = ZoneId.systemDefault()
    private val formulaTriggers = setOf('=', '+', '-', '@', '\t', '\r')

    private fun safeTextCell(s: String): String {
        // Skip leading whitespace and Unicode format chars (BOM, zero-width, etc.)
        // so `=`, `+`, `-`, `@`, tab or CR can't hide behind them in spreadsheets.
        val first = s.firstOrNull { ch -> Character.getType(ch) != Character.FORMAT.toInt() && !ch.isWhitespace() }
        val guarded = if (first != null && first in formulaTriggers) "'$s" else s
        return q(guarded)
    }

    private fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    suspend fun exportCsv(cr: ContentResolver, uri: Uri): Int = withContext(Dispatchers.IO) {
        val accs = d.allAccounts().associateBy { it.id }
        val list = d.allTxns().sortedWith(compareBy({ it.date }, { it.id }))
        cr.openOutputStream(uri, "wt")!!.bufferedWriter().use { w ->
            w.write(header + "\n")
            for (t in list) {
                val dateStr = java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate().toString()
                val amountStr = if (t.amount.isFinite()) t.amount.toString() else "0.0"
                val line = listOf(
                    q(dateStr),
                    q(t.type),
                    q(amountStr),
                    safeTextCell(t.merchant),
                    safeTextCell(t.note),
                    safeTextCell(t.category),
                    safeTextCell(accs[t.accountId]?.name ?: ""),
                    safeTextCell(t.toAccountId?.let { accs[it]?.name } ?: ""),
                    safeTextCell(t.tag),
                    q(t.excludeFromBudget.toString())
                ).joinToString(",")
                w.write(line + "\n")
            }
        }
        list.size
    }

    suspend fun importCsv(cr: ContentResolver, uri: Uri): LedgerRules.CsvImportResult = withContext(Dispatchers.IO) {
        val text = cr.openInputStream(uri)!!.use { readTextBounded(it) }.removePrefix("\uFEFF")
        val rows = LedgerRules.parseCsvRows(text).drop(1)
            .filterNot { row -> row.cells.all { it.isBlank() } }
            .take(50_000)
        val accs = d.allAccounts().associateBy { it.name.trim().take(100).lowercase() }.toMutableMap()
        val rejected = mutableListOf<LedgerRules.CsvReject>()
        var imported = 0
        db.withTransaction {
            suspend fun accId(clean: String): Long {
                val key = clean.lowercase()
                accs[key]?.let { return it.id }
                val id = d.insertAccount(Account(name = clean, type = "BANK"))
                accs[key] = Account(id, clean, "BANK")
                return id
            }
            for (row in rows) {
                when (val parsed = LedgerRules.parseCsvTxn(row.cells, zone)) {
                    is LedgerRules.CsvParsed.Invalid ->
                        rejected += LedgerRules.CsvReject(row.line, parsed.reason)
                    is LedgerRules.CsvParsed.Valid -> {
                        val p = parsed.txn
                        // Validate the whole row before creating any missing accounts for it.
                        val fromId = accId(p.account)
                        val toId = p.toAccount?.let { accId(it) }
                        val importedTxn = Txn(
                            type = p.type, amount = p.amount,
                            merchant = p.merchant, note = p.note,
                            category = p.category, date = p.date,
                            accountId = fromId, toAccountId = toId,
                            tag = p.tag, excludeFromBudget = p.excludeFromBudget
                        )
                        // An imported expense in a Committed head settles that month like a typed one.
                        d.insert(linked(importedTxn))
                        if (p.type != "TRANSFER") d.insertCategory(Category(p.category, if (p.type == "INCOME") "INCOME" else "EXPENSE"))
                        imported++
                    }
                }
            }
        }
        LedgerRules.CsvImportResult(imported, rejected)
    }
}

fun nextDate(ms: Long, freq: String): Long {
    val z = ZoneId.systemDefault()
    val d = java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalDate()
    val n = when (freq) {
        "DAILY" -> d.plusDays(1)
        "WEEKLY" -> d.plusWeeks(1)
        "YEARLY" -> d.plusYears(1)
        else -> d.plusMonths(1)
    }
    return n.atStartOfDay(z).toInstant().toEpochMilli()
}
