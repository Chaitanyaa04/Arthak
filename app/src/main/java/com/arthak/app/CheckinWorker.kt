package com.arthak.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class CheckinWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val db = AppDatabase.get(app)
        val d = db.dao()
        val repo = Repository(db)
        repo.materializeDue()
        repo.ensureMonthlyCommitments()
        val t = today()
        val expired = repo.expirePrompts(PROMPT_TTL_MS)
        ReminderNotifier.cancelPromptNotices(app, expired)
        val pending = d.pendingCount()
        val logged = d.countOn(t) > 0 || d.markOn(t) > 0
        ReminderNotifier.syncPendingOverview(app, pending)
        if (pending > 0 || !logged) CheckinNotifier.show(app, pending)
        if (AppPrefs.get(app).remindersEnabled.value) notifyCommitments(app, d, java.time.LocalDate.now())
        return Result.success()
    }

    /** Two days before a committed head is due, unless that head is already settled. */
    private suspend fun notifyCommitments(
        app: Context, d: LedgerDao, t: java.time.LocalDate
    ) {
        val month = monthKey(t)
        val start = t.withDayOfMonth(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = t.withDayOfMonth(1).plusMonths(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val paid = d.allTxns()
            .filter {
                it.type == "EXPENSE" && it.date in start until end &&
                    !it.excludeFromBudget && !it.commitmentOptOut
            }
            .groupBy { it.category }
            .mapValues { row -> row.value.sumOf { if (it.isRefund) -it.myAmount else it.myAmount } }
        val committedHeads = d.allCategories()
            .filter { it.kind == "EXPENSE" && it.budgetRole == BudgetRole.COMMITTED && !it.budgetExcluded }
            .map { it.name }.toSet()
        d.allCommitments().filter {
            it.month == month && it.name in committedHeads && dueSoon(it.dueDay, t)
        }.forEach { c ->
            val settled = (paid[c.name] ?: 0.0) >= c.amount - 0.004
            if (!settled) ReminderNotifier.commitmentDue(app, c.name, c.dueDay, t)
        }
    }
}

object CheckinScheduler {
    private const val NAME = "daily-checkin"

    /** Delay until the next local occurrence of [hour], or null when check-in is off. */
    internal fun nextCheckinDelayMs(
        now: LocalDateTime,
        hour: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (hour !in 0..23) return null
        val nowZoned = now.atZone(zone)
        var next = now.toLocalDate().atTime(hour, 0).atZone(zone)
        if (!next.isAfter(nowZoned)) next = now.toLocalDate().plusDays(1).atTime(hour, 0).atZone(zone)
        // Compare zoned instants so an upcoming DST shift does not move the reminder by an hour.
        return Duration.between(nowZoned, next).toMillis()
    }

    /**
     * Default keeps an existing schedule so ON_RESUME never resets the daily anchor.
     * Pass force = true after the user changes the hour or turns check-in off/on.
     */
    fun sync(c: Context, force: Boolean = false) {
        val wm = WorkManager.getInstance(c)
        val h = AppPrefs.get(c).checkinHour.value
        if (h !in 0..23) { wm.cancelUniqueWork(NAME); return }
        val delayMs = nextCheckinDelayMs(LocalDateTime.now(), h) ?: return
        val req = PeriodicWorkRequestBuilder<CheckinWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(
            NAME,
            if (force) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            req
        )
    }
}
