package com.arthak.app

import android.app.Application
import android.net.Uri
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID

const val OVERALL = "__overall__"
/** Daily caps live in the same table, with this prefix. */
const val DAY_PREFIX = "D|"
const val DAY_OVERALL = "D|__overall__"

fun startOfDay(ms: Long): Long {
    val z = ZoneId.systemDefault()
    return Instant.ofEpochMilli(ms).atZone(z).toLocalDate().atStartOfDay(z).toInstant().toEpochMilli()
}
fun today(): Long = startOfDay(System.currentTimeMillis())
fun dayMillis(d: LocalDate): Long = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun monthStart(): Long = dayMillis(LocalDate.now().withDayOfMonth(1))
/** Material date pickers return UTC midnight; convert to local start-of-day. */
fun pickerToLocal(utcMs: Long): Long = dayMillis(Instant.ofEpochMilli(utcMs).atZone(ZoneOffset.UTC).toLocalDate())
fun fmtAmt(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.2f", v)
fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

data class Draft(
    val id: Long = 0,
    val type: String = "EXPENSE",
    val amount: String = "",
    val merchant: String = "",
    val note: String = "",
    val date: Long = today(),
    val category: String = "",
    val accountId: Long = 0,
    val toAccountId: Long = 0,
    val tag: String = "",
    val exclude: Boolean = false,
    val isRefund: Boolean = false,
    val commitmentOptOut: Boolean = false,
    val commitmentId: Long = 0,
    val pendingId: Long = 0,
    /** Package that produced a payment prompt, used only to order its linked accounts. */
    val fromPkg: String = "",
    val repeat: String = "NEVER",
    val routeFrom: String = "",
    val routeTo: String = "",
    val items: String = "",
    val personId: Long = 0,
    val owed: Double = 0.0,
    val splitGroupId: Long = 0,
    val splitShares: Map<Long, Double> = emptyMap(),
    val splitNoteOnly: Boolean = false,
    val splitRows: List<Txn> = emptyList(),
    val tripId: Long = 0,
    val createdAt: Long = 0,
    val original: Txn? = null
)

fun computeBalances(t: List<Txn>, a: List<Account>): Map<Long, Double> = LedgerMath.balances(t, a)

/** Returns (consecutive logged days, whether today is already covered). Days with a "no spending" mark count. */
fun computeStreak(t: List<Txn>, m: List<DayMark>): Pair<Int, Boolean> {
    val days = HashSet<Long>()
    t.forEach { days.add(it.date) }
    m.forEach { days.add(it.date) }
    val loggedToday = dayMillis(LocalDate.now()) in days
    var d = if (loggedToday) LocalDate.now() else LocalDate.now().minusDays(1)
    var n = 0
    while (dayMillis(d) in days) { n++; d = d.minusDays(1) }
    return n to loggedToday
}

/** A short, human name for a quick tile: the note, else the merchant, else the head. */
fun quickTitle(t: Txn): String = t.note.trim().ifBlank { t.merchant.trim() }.ifBlank { t.category }

/**
 * Quick tiles only mirror plain expense/income rows. A split row or a settlement would
 * duplicate people's dues if it were copied, so those never become one-tap entries.
 */
private fun quickEligible(t: Txn): Boolean =
    (t.type == "EXPENSE" || t.type == "INCOME") && !PeopleMath.isSettlement(t) && splitGroupId(t.items) == 0L

private fun quickSignature(t: Txn): String = listOf(
    t.type, t.merchant.trim().lowercase(), t.note.trim().lowercase(), t.category,
    round2(t.amount).toString()
).joinToString("|")

/** Until the user picks tiles, offer the entries they repeat most (newest wins a tie). */
private fun quickSuggestions(list: List<Txn>): List<Txn> =
    list.filter(::quickEligible).groupBy(::quickSignature).values
        .sortedByDescending { it.size }.take(6).map { it.first() }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(AppDatabase.get(app))
    val prefs = AppPrefs.get(app)

    private fun <T> kotlinx.coroutines.flow.Flow<T>.eager(init: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.Eagerly, init)

    val txns = repo.txns.eager(emptyList())
    val accounts = repo.accounts.eager(emptyList())
    /** Shared display order for the pager and every account picker. */
    val orderedAccounts = combine(accounts, prefs.accountOrder) { all, order -> all.inDisplayOrder(order) }.eager(emptyList())
    val budgets = repo.budgets.eager(emptyList())
    val commitments = repo.commitments.eager(emptyList())
    val dailyLimits = repo.dailyLimits.eager(emptyList())
    val pending = repo.pending.eager(emptyList())
    val recurring = repo.recurring.eager(emptyList())
    val categories = repo.categories.eager(emptyList())
    /** Hidden heads stay in history but never appear in pickers or the quick strip. */
    val visibleCategories = categories.map { HeadsMath.visible(it) }.eager(emptyList())
    val dayMarks = repo.dayMarks.eager(emptyList())
    val persons = repo.persons.eager(emptyList())
    val deletedTxns = repo.deletedTxns.eager(emptyList())
    val changeHistory = repo.changeHistory.eager(emptyList())
    val groups = repo.groups.eager(emptyList())
    val groupMembers = repo.groupMembers.eager(emptyList())
    val groupDebts = repo.groupDebts.eager(emptyList())
    val trips = repo.trips.eager(emptyList())
    val tripMembers = repo.tripMembers.eager(emptyList())
    val tripDebts = repo.tripDebts.eager(emptyList())
    val cardCycles = repo.cardCycleSettings.eager(emptyList())
    val statementMetas = repo.statementMetas.eager(emptyList())
    /** Midnight changes the open cycle even if no data changes; resume refreshes it. */
    private val dayTick = MutableStateFlow(today())
    val cardBills = combine(accounts, txns, cardCycles, statementMetas, dayTick) { accs, list, cycles, metas, day ->
        val date = Instant.ofEpochMilli(day).atZone(ZoneId.systemDefault()).toLocalDate()
        accs.filter { it.type == "CARD" }.associate { a ->
            a.id to CardCycleMath.calculate(a, list, cycles, metas, date)
        }
    }.eager(emptyMap())
    val peopleNames = persons.map { l -> l.associate { it.id to it.name } }.eager(emptyMap())
    /** Existing tags from saved entries, for the entry sheet's tag picker. */
    val tags = txns.map { l -> l.map { it.tag.trim() }.filter { it.isNotBlank() }.distinct().sorted() }.eager(emptyList())
    /** personId -> balance. Positive = they owe you, negative = you owe them. */
    val personBalances = txns.map { l -> PeopleMath.balances(l) }.eager(emptyMap())

    val balances = combine(txns, accounts) { t, a -> computeBalances(t, a) }.eager(emptyMap())
    val streak = combine(txns, dayMarks) { t, m -> computeStreak(t, m) }.eager(0 to false)

    /** One-tap repeats: newest distinct merchant+amount combos. */
    val recents = txns.map { l ->
        // A split row's amount is only one share, so it must never become a one-tap "recent" draft.
        l.filter { (it.type == "EXPENSE" || it.type == "INCOME") && splitGroupId(it.items) == 0L &&
                (it.merchant.isNotBlank() || it.note.isNotBlank()) }
            .distinctBy { it.type + it.note.lowercase() + it.merchant.lowercase() + it.amount }.take(12)
    }.eager(emptyList())

    /** Quick-add tiles: pinned entries, or the most repeated ones until the user curates them. */
    val quickTiles = combine(txns, accounts, prefs.quickIds, prefs.quickCustom) { list, accs, ids, custom ->
        val valid = accs.mapTo(HashSet()) { it.id }
        val usable = { t: Txn -> quickEligible(t) && t.accountId in valid }
        if (custom) ids.mapNotNull { id -> list.firstOrNull { it.id == id && usable(it) } }
        else quickSuggestions(list.filter(usable))
    }.eager(emptyList())

    /** Every distinct plain entry, newest first, for the quick-add picker. */
    val quickChoices = combine(txns, accounts) { list, accs ->
        val valid = accs.mapTo(HashSet()) { it.id }
        list.filter { quickEligible(it) && it.accountId in valid }.distinctBy(::quickSignature)
    }.eager(emptyList())

    /** Merchant names, most used first (powers autocomplete). */
    val merchantNames = txns.map { l ->
        l.filter { (it.type == "EXPENSE" || it.type == "INCOME") && it.merchant.isNotBlank() }
            .groupingBy { it.merchant.trim() }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }.eager(emptyList())

    val usage = txns.map { l ->
        l.filter { it.type != "TRANSFER" }.groupingBy { (if (it.type == "INCOME") "INCOME" else "EXPENSE") + "|" + it.category }.eachCount()
    }.eager(emptyMap())
    /** Icons are keyed both by head name and by kind+name, so "Other" in two kinds stays distinct. */
    val iconMap = categories.map { l ->
        buildMap<String, String> {
            l.forEach { c ->
                if (c.icon.isEmpty()) return@forEach
                put(c.name, c.icon)
                put("${c.kind}|${c.name}", c.icon)
            }
        }
    }.eager(emptyMap())

    val draft = MutableStateFlow<Draft?>(null)
    /** First step of a new entry: choose a head before the full form opens. */
    val headFirst = MutableStateFlow<Draft?>(null)
    /** Changes on every new entry so Composable remember state cannot leak into the next draft. */
    val entryGeneration = MutableStateFlow(0L)
    val locked = MutableStateFlow(false)
    val settingsTarget = MutableStateFlow<String?>(null)
    /** Guards Save so a double tap cannot insert the same entry twice. */
    private val saving = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        materialize()
        viewModelScope.launch {
            repo.clearPendingExtras()   // old builds cached notification text; new prompts never do
            cancelPrompts(repo.expirePrompts(PROMPT_TTL_MS)) // stale prompts must not pile up
            repo.pruneRecycleBin()      // recycle bin only; the ledger itself is never auto-removed
            repo.pruneHistory()         // cap the audit trail so a backup always restores
            BackupManager.pruneSafetyCopies(getApplication<Application>()) // plaintext pre-restore copies expire
            if (!prefs.defaultHeadsSeededV6.value) {
                repo.seedDefaultHeads()
                prefs.setDefaultHeadsSeededV6(true)
            }
            refreshOldAdjustments()
            loadCardRepairs()
        }
    }

    fun materialize() { viewModelScope.launch { repo.materializeDue(); repo.ensureMonthlyCommitments() } }

    /** Called on resume so a date change can close a cycle without restarting the app. */
    fun refreshDay() { dayTick.value = today() }

    private fun syncCardDue() = CardDueScheduler.sync(getApplication())

    /** Same merchant as before? Reuse its category/account/tag. */
    fun lookup(m: String): Txn? =
        txns.value.firstOrNull { (it.type == "EXPENSE" || it.type == "INCOME") && it.merchant.trim().equals(m.trim(), ignoreCase = true) }

    private fun firstAcc() = accounts.value.firstOrNull { it.isDefault && !it.archived }?.id
        ?: accounts.value.firstOrNull { !it.archived }?.id ?: 0L

    /** Split ids must be random and checked: a wall-clock id can collide after a clock change. */
    private fun freshSplitGroupId(): Long {
        val used = (txns.value.map { splitGroupId(it.items) } +
            deletedTxns.value.map { splitGroupId(it.items) }).toSet()
        var id: Long
        do { id = UUID.randomUUID().mostSignificantBits } while (id == 0L || id in used)
        return id
    }

    private fun draftFor(type: String, accountId: Long, tripId: Long, pendingId: Long) = Draft(
        type = type, accountId = if (accountId != 0L) accountId else firstAcc(),
        tripId = tripId, pendingId = pendingId, splitGroupId = freshSplitGroupId()
    )

    /** Only one entry surface is ever open: the head tray or the full form. */
    private fun openEntry(base: Draft, headStep: Boolean) {
        entryGeneration.value += 1
        headFirst.value = null
        draft.value = null
        if (headStep) headFirst.value = base else draft.value = base
    }

    /** New entries ask for a head first; transfers go straight to the two-account form. */
    fun newDraft(type: String = "EXPENSE", tripId: Long = 0) =
        openEntry(draftFor(type, 0L, tripId, 0L), type != "TRANSFER")

    fun pickHead(name: String, kind: String) {
        val base = headFirst.value ?: return
        entryGeneration.value += 1
        headFirst.value = null
        draft.value = base.copy(type = kind, category = name)
    }

    fun cancelHeadFirst() { headFirst.value = null }

    /**
     * One-tap repeat of a plain entry: same type, amount, head and merchant, dated today.
     * Nothing is rewritten in the source row; a fresh copy is saved as a normal entry.
     */
    fun quickSave(t: Txn, onDone: (String, Txn) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!saving.compareAndSet(false, true)) return@launch
        try {
            // A quick tile opened from a payment prompt keeps that prompt's linked account.
            val prompt = headFirst.value?.takeIf { it.pendingId != 0L }
            val linkedAcc = prompt?.accountId?.takeIf { id -> id != 0L && accounts.value.any { it.id == id } }
            val sourceId = linkedAcc ?: t.accountId
            // The source account can have been archived/deleted since the tile was pinned.
            if (accounts.value.none { it.id == sourceId }) { quickDraft(t); return@launch }
            val copy = t.copy(
                id = 0, date = today(), createdAt = 0, personId = 0, owed = 0.0,
                accountId = sourceId,
                toAccountId = null, tripId = 0, routeFrom = "", routeTo = "",
                items = if (splitGroupId(t.items) == 0L) t.items else ""
            )
            val saved = repo.saveWithRepeat(copy, "NEVER", prompt?.pendingId ?: 0L)
            cancelPrompts(saved.closedPrompts)
            headFirst.value = null
            draft.value = null
            syncCardDue()
            onDone("Recorded ${quickTitle(t)} · ${inr(t.amount)}", copy.copy(id = saved.id))
        } finally {
            saving.set(false)
        }
    }

    /** The "ask first" path: open the normal form prefilled with the quick entry, dated today. */
    fun quickDraft(t: Txn) {
        val prompt = headFirst.value?.takeIf { it.pendingId != 0L }
        val linkedAcc = prompt?.accountId?.takeIf { id -> id != 0L && accounts.value.any { it.id == id } }
        entryGeneration.value += 1
        headFirst.value = null
        draft.value = Draft(
            type = t.type, amount = fmtAmt(t.amount), merchant = t.merchant, note = t.note,
            date = today(), category = t.category, accountId = linkedAcc ?: t.accountId, tag = t.tag,
            exclude = t.excludeFromBudget,
            items = if (splitGroupId(t.items) == 0L) t.items else "",
            routeFrom = t.routeFrom, routeTo = t.routeTo, tripId = t.tripId,
            pendingId = prompt?.pendingId ?: 0L, fromPkg = prompt?.fromPkg.orEmpty()
        )
    }

    fun edit(t: Txn) {
        // Settlement rows are audit history; the sheet cannot faithfully re-save them.
        if (PeopleMath.isSettlement(t)) return
        entryGeneration.value += 1
        headFirst.value = null
        val info = parseSplit(t.items)
        val gid = info?.groupId ?: 0L
        val rows = if (gid != 0L) txns.value.filter { splitGroupId(it.items) == gid } else emptyList()
        draft.value = Draft(
            id = t.id, type = t.type, amount = rows.sumOf { it.amount }.let { if (it > 0) fmtAmt(it) else fmtAmt(t.amount) },
            merchant = t.merchant, note = t.note, date = t.date,
            category = t.category, accountId = t.accountId, toAccountId = t.toAccountId ?: 0, tag = t.tag, exclude = t.excludeFromBudget,
            isRefund = t.isRefund, commitmentOptOut = t.commitmentOptOut, commitmentId = t.commitmentId,
            routeFrom = t.routeFrom, routeTo = t.routeTo, items = t.items, personId = t.personId, owed = t.owed,
            // A new internal group id keeps edited rows distinct from their old Recycle Bin copies.
            splitGroupId = freshSplitGroupId(),
            splitShares = info?.shares ?: emptyMap(), splitNoteOnly = info?.noteOnly ?: false, splitRows = rows,
            tripId = t.tripId, createdAt = t.createdAt, original = t
        )
    }

    /** A payment prompt opens the head tray first; amount and merchant are entered manually. */
    fun fromReminder(type: String, accountId: Long, pendingId: Long, pkg: String = "") {
        if (pendingId != 0L) {
            NotificationManagerCompat.from(getApplication())
                .cancel(pendingNotificationTag(pendingId), pendingNotificationId(pendingId))
        }
        openEntry(draftFor(type, accountId, 0L, pendingId).copy(fromPkg = pkg), type != "TRANSFER")
    }

    fun fromPending(p: Pending, type: String) = fromReminder(type, p.accountId, p.id, p.pkg)

    fun dismissPending(p: Pending) = viewModelScope.launch {
        repo.deletePending(p.id)
        cancelPrompts(listOf(p.id))
    }

    fun save(t: Txn, repeat: String, pendingId: Long) = viewModelScope.launch {
        if (!saving.compareAndSet(false, true)) return@launch
        try {
            val saved = repo.saveWithRepeat(t, repeat, pendingId)
            cancelPrompts(saved.closedPrompts)
            draft.value = null
            syncCardDue()
        } finally {
            saving.set(false)
        }
    }

    /** Saves every row of a custom split together, replacing the old rows when editing. */
    fun saveRows(rows: List<Txn>, removeIds: List<Long>, repeat: String, pendingId: Long) = viewModelScope.launch {
        if (!saving.compareAndSet(false, true)) return@launch
        try {
            cancelPrompts(repo.saveRows(rows, removeIds, repeat, pendingId))
            rememberPaySource(rows)
            draft.value = null
            syncCardDue()
        } finally {
            saving.set(false)
        }
    }

    /** A transfer into a card becomes the starting point for the next "Pay bill". */
    private fun rememberPaySource(rows: List<Txn>) {
        val t = rows.firstOrNull { it.type == "TRANSFER" && it.toAccountId != null } ?: return
        val to = t.toAccountId ?: return
        if (accounts.value.firstOrNull { it.id == to }?.type == "CARD") prefs.setLastPaySource(t.accountId)
    }

    /** Repayments typed into the income form settle dues exactly like People → Repaid. */
    fun saveSettlements(rows: List<Txn>, removeIds: List<Long>, pendingId: Long) = viewModelScope.launch {
        if (!saving.compareAndSet(false, true)) return@launch
        try {
            cancelPrompts(repo.saveSettlements(rows, removeIds, pendingId))
            draft.value = null
        } finally {
            saving.set(false)
        }
    }

    /** A closed prompt must not leave its notice, summary or check-in count behind. */
    private suspend fun cancelPrompts(ids: List<Long>) {
        val app = getApplication<Application>()
        ReminderNotifier.cancelPromptNotices(app, ids)
        ReminderNotifier.syncPendingOverview(app, repo.pendingCount())
    }

    /** Deletes a whole split as one action and hands back every row so Undo can restore them all. */
    fun delete(
        t: Txn, onDeleted: (List<Txn>) -> Unit, onError: (String) -> Unit = {}
    ) {
        if (PeopleMath.isSettlement(t)) return
        viewModelScope.launch {
            runCatching { repo.deleteGroup(t) }
                .onSuccess { rows ->
                    syncCardDue()
                    onDeleted(rows)
                }
                .onFailure { onError("Couldn't delete this entry. Nothing was changed.") }
        }
    }
    fun restore(t: Txn) = viewModelScope.launch { repo.restore(t); syncCardDue() }
    fun restoreRows(rows: List<Txn>, onResult: (Int) -> Unit = {}) = viewModelScope.launch {
        onResult(repo.restoreRows(rows))
        syncCardDue()
    }
    fun restoreDeleted(item: DeletedTxn, onResult: (Int) -> Unit = {}) = viewModelScope.launch {
        onResult(repo.restoreDeleted(item))
        syncCardDue()
    }
    fun deleteDeletedForever(id: Long) = viewModelScope.launch { repo.deleteDeletedForever(id) }
    fun deleteAllDeletedForever(onResult: (Int) -> Unit = {}) = viewModelScope.launch {
        onResult(repo.deleteAllDeletedForever())
    }
    fun restoreDefaultHeads() = viewModelScope.launch {
        repo.seedDefaultHeads(); prefs.setDefaultHeadsSeededV6(true)
    }
    fun saveAccount(a: Account, cycle: CardCycleSetting? = null) = viewModelScope.launch {
        repo.saveAccountWithCycle(a, cycle)
        syncCardDue()
    }

    /** Saves account details first, then reconciles the balance in the same coroutine so the target is never lost. */
    val oldAdjustmentIds = MutableStateFlow<List<Long>>(emptyList())
    fun refreshOldAdjustments() = viewModelScope.launch { oldAdjustmentIds.value = repo.oldSuspenseAdjustmentIds() }
    fun dismissOldAdjustments() { oldAdjustmentIds.value = emptyList() }
    /** Earlier card credit-to-debt reconciles the user can review and repair with one tap. */
    val cardRepairCandidates = MutableStateFlow<List<CardSignRepair.Candidate>>(emptyList())
    private var allCardRepairs: List<CardSignRepair.Candidate> = emptyList()
    private fun publishCardRepairs() {
        val dismissed = prefs.cardRepairDismissed.value
        cardRepairCandidates.value = allCardRepairs.filter { it.historyId.toString() !in dismissed }
    }
    private suspend fun loadCardRepairs() {
        allCardRepairs = repo.cardSignRepairCandidates()
        publishCardRepairs()
    }
    fun refreshCardRepairs() = viewModelScope.launch { loadCardRepairs() }
    fun dismissCardRepairs() {
        prefs.dismissCardRepairs(cardRepairCandidates.value.map { it.historyId }.toSet())
        cardRepairCandidates.value = emptyList()
    }
    fun repairCardSigns(ids: Set<Long>, onResult: (String) -> Unit) = viewModelScope.launch {
        val msg = runCatching {
            val app = getApplication<Application>()
            // Reviewable but still guarded: a private snapshot is written before any new rows.
            if (!BackupManager.makeSafetyCopy(app)) {
                throw IllegalStateException("Could not save a safety copy")
            }
            val n = if (ids.isEmpty()) 0 else repo.repairCardSigns(ids)
            loadCardRepairs()
            if (n > 0) syncCardDue()
            if (n > 0) "Corrected $n card balance adjustment${if (n == 1) "" else "s"}"
            else "Nothing to repair"
        }.getOrElse { "Repair failed: ${it.message ?: "try again"}" }
        onResult(msg)
    }
    fun convertOldAdjustments(onResult: (Int) -> Unit = {}) = viewModelScope.launch {
        val ids = oldAdjustmentIds.value.toSet()
        val n = if (ids.isEmpty()) 0 else repo.convertOldSuspenseAdjustments(ids)
        oldAdjustmentIds.value = emptyList()
        if (n > 0) syncCardDue()
        onResult(n)
    }

    fun saveAccount(a: Account, target: Double, cycle: CardCycleSetting?, onResult: (Double, String) -> Unit) = viewModelScope.launch {
        runCatching {
            repo.saveAccountWithCycle(a, cycle)
            repo.adjustBalance(a.id, target)
        }.onSuccess { diff ->
            refreshOldAdjustments()
            syncCardDue()
            onResult(diff, if (diff == 0.0) "Already at that balance"
            else "Recorded ${inr(kotlin.math.abs(diff))} as balance adjustment")
        }.onFailure { onResult(0.0, it.message ?: "Could not adjust balance") }
    }

    fun setMinimumDue(accountId: Long, periodEnd: Long, value: Double?) = viewModelScope.launch {
        repo.setMinimumDue(accountId, periodEnd, value)
    }

    /**
     * Opens the normal Transfer sheet with the card as the destination. Full bill is used
     * when a closed statement is unpaid; otherwise the whole outstanding balance is offered.
     */
    fun payCard(cardId: Long, amount: Double? = null) {
        val bill = cardBills.value[cardId] ?: return
        val active = accounts.value.filter { !it.archived && it.id != cardId }
        val source = prefs.lastPaySource.value.takeIf { id -> active.any { it.id == id } }
            ?: active.firstOrNull { it.isDefault }?.id
            ?: active.firstOrNull()?.id ?: 0L
        val full = bill.closedRemaining.takeIf { it > 0.005 } ?: bill.outstanding.coerceAtLeast(0.0)
        val pay = amount ?: full
        entryGeneration.value += 1
        headFirst.value = null
        draft.value = Draft(
            type = "TRANSFER",
            amount = if (pay > 0.005) fmtAmt(round2(pay)) else "",
            date = today(),
            category = "Transfer",
            accountId = source,
            toAccountId = cardId
        )
    }

    fun deleteAccount(id: Long) = viewModelScope.launch {
        val closedPrompts = repo.deleteAccount(id)
        cancelPrompts(closedPrompts)
        syncCardDue()
    }
    fun setDailyLimit(
        head: String, amount: Double?, done: () -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.setDailyLimit(head, amount) }
            .onSuccess { done() }
            .onFailure { fail(it.message ?: "Could not save the daily target.") }
    }

    fun setBudget(name: String, amount: Double) = viewModelScope.launch { repo.setBudget(name, amount) }

    fun setOverallBudget(amount: Double, done: () -> Unit = {}, fail: (String) -> Unit = {}) = viewModelScope.launch {
        runCatching { repo.setOverallBudget(amount) }
            .onSuccess { prefs.markBudgetReviewed(); done() }
            .onFailure { fail(it.message ?: "Could not save the budget.") }
    }

    fun setHeadBudget(
        name: String, role: String, amount: Double, dueDay: Int, excluded: Boolean,
        done: () -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.setHeadBudget(name, role, amount, dueDay, excluded) }
            .onSuccess { done() }
            .onFailure { fail(it.message ?: "Could not save this head.") }
    }

    /** Marks a bill full & final for [month], logging any unpaid difference as an expense. */
    fun settleBill(
        name: String, actualPaid: Double, accountId: Long, month: String = monthKey(),
        done: () -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.settleBill(name, actualPaid, accountId, month) }
            .onSuccess { syncCardDue(); done() }
            .onFailure { fail(it.message ?: "Could not settle this bill.") }
    }

    /** Reopens a bill settled below its ceiling, reserving the full ceiling again. */
    fun reopenBill(
        name: String, month: String = monthKey(), done: () -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.reopenBill(name, month) }
            .onSuccess { done() }
            .onFailure { fail(it.message ?: "Could not reopen this bill.") }
    }

    fun setHeadExcluded(name: String, excluded: Boolean, fail: (String) -> Unit = {}) = viewModelScope.launch {
        runCatching { repo.setHeadExcluded(name, excluded) }
            .onFailure { fail(it.message ?: "Could not change this head.") }
    }

    fun ensureMonthlyCommitments() = viewModelScope.launch { repo.ensureMonthlyCommitments() }

    fun unlinkCommitment(id: Long) = viewModelScope.launch { repo.unlinkCommitment(id) }

    fun relinkCommitment(id: Long) = viewModelScope.launch { repo.relinkCommitment(id) }
    fun addCategory(name: String, kind: String) = viewModelScope.launch { if (name.isNotBlank()) repo.addCategory(name, kind) }
    fun addHead(
        name: String, kind: String, icon: String,
        done: () -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.addCategory(name, kind, icon) }
            .onSuccess { done() }
            .onFailure { fail(it.message ?: "Could not add the head.") }
    }
    fun deleteCategory(name: String, kind: String) = viewModelScope.launch { repo.deleteCategory(name, kind) }

    fun setHeadHidden(c: Category, hidden: Boolean, fail: (String) -> Unit = {}) = viewModelScope.launch {
        runCatching { repo.setCategoryHidden(c.name, c.kind, hidden) }
            .onFailure { fail(it.message ?: "Could not change that head.") }
    }

    fun setHeadIcon(c: Category, icon: String, fail: (String) -> Unit = {}) = viewModelScope.launch {
        runCatching { repo.setCategoryIcon(c.name, c.kind, icon) }
            .onFailure { fail(it.message ?: "Could not change the icon.") }
    }

    fun renameHead(c: Category, name: String, done: () -> Unit, fail: (String) -> Unit) = viewModelScope.launch {
        runCatching { repo.renameCategory(c.name, c.kind, name) }
            .onSuccess {
                val current = prefs.monthlyOnlyHeads.value
                val next = HeadsMath.renameMonthlyOnly(current, c.name, name, c.kind)
                if (next != current) prefs.setMonthlyOnlyHeads(next)
                done()
            }
            .onFailure { fail(it.message ?: "Could not rename the head.") }
    }

    /** Reorder happens only inside one kind; a stale list is rejected by the repository. */
    fun reorderHeads(kind: String, names: List<String>, fail: (String) -> Unit = {}) = viewModelScope.launch {
        runCatching { repo.reorderCategories(kind, names) }
            .onFailure { fail(it.message ?: "Could not reorder heads.") }
    }
    fun pauseRecurring(id: Long, until: Long, onDone: () -> Unit = {}) = viewModelScope.launch {
        repo.pauseRecurring(id, until); onDone()
    }
    fun resumeRecurring(id: Long, nextDue: Long = today(), onDone: () -> Unit = {}) = viewModelScope.launch {
        repo.resumeRecurring(id, nextDue); onDone()
    }
    fun deleteRecurring(id: Long) = viewModelScope.launch { repo.deleteRecurring(id) }
    fun markNoSpend() = viewModelScope.launch { repo.markNoSpend(today()) }

    fun exportCsv(uri: Uri, done: (String) -> Unit) = viewModelScope.launch {
        val r = runCatching { repo.exportCsv(getApplication<Application>().contentResolver, uri) }
        done(r.fold({ "Exported $it transactions" }, { "Export failed" }))
    }

    fun importCsv(uri: Uri, done: (String) -> Unit) = viewModelScope.launch {
        val r = runCatching { repo.importCsv(getApplication<Application>().contentResolver, uri) }
        if (r.isSuccess) syncCardDue()
        done(r.fold(
            { out ->
                if (out.rejected.isEmpty()) "Imported ${out.imported} transactions"
                else {
                    val detail = out.rejected.take(3).joinToString("; ") { "line ${it.line}: ${it.reason}" } +
                        if (out.rejected.size > 3) "; +${out.rejected.size - 3} more" else ""
                    "Imported ${out.imported}; rejected ${out.rejected.size} row${if (out.rejected.size == 1) "" else "s"} · $detail"
                }
            },
            { e -> "Import failed: ${e.message?.takeIf { it.isNotBlank() } ?: "not a valid ledger CSV"}" }
        ))
    }

    suspend fun isBackupEncrypted(uri: Uri): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val app = getApplication<Application>()
            val txt = app.contentResolver.openInputStream(uri)!!.use { readTextBounded(it) }
            BackupManager.isEncrypted(txt)
        }.getOrDefault(false)
    }

    suspend fun previewBackup(uri: Uri, passphrase: String?): BackupPreview =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val app = getApplication<Application>()
            val txt = app.contentResolver.openInputStream(uri)!!.use { readTextBounded(it) }
            BackupManager.preview(txt, passphrase)
        }

    fun restoreBackup(uri: Uri, passphrase: String?, done: (String) -> Unit) = viewModelScope.launch {
        val r = runCatching {
            val app = getApplication<Application>()
            val txt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)!!.use { readTextBounded(it) }
            }
            // Always leave an app-private snapshot first. If a backup folder and passphrase
            // are configured, also save an encrypted copy there. Stop if any required write
            // fails, including an incomplete/misconfigured encrypted safety backup.
            if (!BackupManager.makeSafetyCopy(app)) {
                throw IllegalStateException("Could not save a safety copy. Restore cancelled.")
            }
            val prefs = AppPrefs.get(app)
            val status = BackupManager.backupToFolder(app)
            restoreSafetyBlocker(status, prefs.backupUri.value.isNotBlank(), prefs.hasBackupPassphrase.value)
                ?.let { throw IllegalStateException(it) }
            BackupManager.restore(AppDatabase.get(app), txt, passphrase, app)
        }
        if (r.isSuccess) {
            syncCardDue()
            refreshOldAdjustments()
            refreshCardRepairs()
            cancelPrompts(repo.expirePrompts(PROMPT_TTL_MS))
        }
        done(r.fold(
            { "Restored $it transactions" },
            { "Restore failed: ${it.message ?: "check the backup file and passphrase"}" }
        ))
    }

    fun backupNow(done: (String) -> Unit) = viewModelScope.launch {
        val msg = when (BackupManager.backupToFolder(getApplication<Application>())) {
            BackupManager.BackupStatus.OK -> "Encrypted backup saved to your folder"
            BackupManager.BackupStatus.NO_FOLDER -> "Choose a backup folder first"
            BackupManager.BackupStatus.NO_PASSPHRASE -> "Set a backup passphrase first to encrypt backups"
            BackupManager.BackupStatus.FAILED -> "Backup failed"
        }
        done(msg)
    }

    /** Newest transaction that has a route, for "return trip / continue" suggestions. */
    fun lastTrip(): Txn? = txns.value.firstOrNull { it.routeFrom.isNotBlank() && it.routeTo.isNotBlank() }
    fun places(): List<String> = txns.value.flatMap { listOf(it.routeFrom, it.routeTo) }.filter { it.isNotBlank() }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(30)
    fun usualRoutes(): List<Pair<String, String>> = txns.value.filter { it.routeFrom.isNotBlank() && it.routeTo.isNotBlank() }
        .groupingBy { it.routeFrom to it.routeTo }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(4)

    fun addPerson(name: String, done: (Long) -> Unit = {}) = viewModelScope.launch { if (name.isNotBlank()) done(repo.addPerson(name)) }

    fun deletePerson(id: Long) = viewModelScope.launch {
        val old = repo.personById(id)
        repo.deletePerson(id)
        if (old != null && old.photoUri.isNotBlank()) runCatching { File(getApplication<Application>().filesDir, old.photoUri).delete() }
    }

    fun savePerson(p: Person) = viewModelScope.launch {
        val old = if (p.id == 0L) null else repo.personById(p.id)
        repo.savePerson(p)
        if (old != null && old.photoUri != p.photoUri && old.photoUri.isNotBlank()) {
            runCatching { File(getApplication<Application>().filesDir, old.photoUri).delete() }
        }
    }

    /** Rare-action group split. Shares are written as normal ledger rows, so balances stay consistent. */
    fun saveGroup(
        name: String, note: String, members: List<Long>, total: Double,
        mode: String, weights: Map<Long, Double>, paidBy: Long, accountId: Long, date: Long,
        done: (Long) -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.saveGroup(name, note, members, total, mode, weights, paidBy, accountId, date) }
            .onSuccess(done)
            .onFailure { fail(it.message ?: "Could not save the group.") }
    }

    fun deleteGroup(id: Long) = viewModelScope.launch { repo.deleteGroup(id) }

    fun settleGroupDebt(debt: GroupDebt, accountId: Long, done: () -> Unit = {}, fail: (String) -> Unit = {}) =
        viewModelScope.launch {
            runCatching { repo.settleGroupDebt(debt, accountId) }
                .onSuccess { done() }
                .onFailure { fail(it.message ?: "Could not settle this debt.") }
        }

    /** kind: GIVE (money leaves your account, they owe you more), RECEIVE (money comes in, they owe you less),
     *  THEY_PAID (they paid something for you; no account involved, you owe them more). */
    fun settle(personId: Long, kind: String, amount: Double, accountId: Long, note: String) = viewModelScope.launch {
        val t = when (kind) {
            "GIVE" -> Txn(type = "PERSON_OUT", amount = amount, note = note, date = today(), category = "People", accountId = accountId, personId = personId, owed = amount)
            "RECEIVE" -> Txn(type = "PERSON_IN", amount = amount, note = note, date = today(), category = "People", accountId = accountId, personId = personId, owed = -amount)
            else -> if (accountId != 0L)
                Txn(type = "PERSON_IN", amount = amount, note = note, date = today(), category = "People", accountId = accountId, personId = personId, owed = -amount)
            else Txn(type = "PERSON_ADJ", amount = amount, note = note, date = today(), category = "People", accountId = 0, personId = personId, owed = -amount)
        }
        repo.settlePerson(t)
    }

    // ---------- trips ----------

    fun saveTrip(
        id: Long, name: String, place: String, startDate: Long, endDate: Long,
        budget: Double, note: String, members: List<Long>,
        done: (Long) -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.saveTrip(id, name, place, startDate, endDate, budget, note, members) }
            .onSuccess(done)
            .onFailure { fail(it.message ?: "Could not save the event.") }
    }

    fun setTripArchived(id: Long, archived: Boolean) = viewModelScope.launch { repo.setTripArchived(id, archived) }
    fun deleteTrip(id: Long) = viewModelScope.launch { repo.deleteTrip(id) }

    fun addTripExpense(
        tripId: Long, title: String, amount: Double, payer: Long, participants: List<Long>,
        weights: Map<Long, Double>, accountId: Long, date: Long,
        done: () -> Unit = {}, fail: (String) -> Unit = {}
    ) = viewModelScope.launch {
        runCatching { repo.addTripExpense(tripId, title, amount, payer, participants, weights, accountId, date) }
            .onSuccess { done() }
            .onFailure { fail(it.message ?: "Could not save the expense.") }
    }

    fun settleTripDebt(debt: TripDebt, accountId: Long, note: String, done: () -> Unit = {}, fail: (String) -> Unit = {}) =
        viewModelScope.launch {
            runCatching { repo.settleTripDebt(debt, accountId, note) }
                .onSuccess { done() }
                .onFailure { fail(it.message ?: "Could not settle this debt.") }
        }
}
