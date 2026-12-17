package com.mtracker.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

private const val CARD_DUE_TAG = "card-due"
private const val KEY_ACCOUNT = "account"

/**
 * WorkManager keeps this in the app's normal background budget: no exact alarms, no new
 * permissions, and no always-on notification. Each card gets one one-time job at 09:00 on
 * `dueDate − notifyDaysBefore`. Every transaction, account or cycle change re-evaluates it.
 */
object CardDueScheduler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun quietWaitMs(prefs: AppPrefs, key: String, nowMs: Long): Long =
        (prefs.lastPrompt(key) + prefs.cooldownMs() - nowMs).coerceAtLeast(0L)

    fun sync(c: Context) {
        val app = c.applicationContext
        val wm = WorkManager.getInstance(app)
        val prefs = AppPrefs.get(app)
        if (!prefs.remindersEnabled.value) {
            wm.cancelAllWorkByTag(CARD_DUE_TAG)
            return
        }
        scope.launch {
            runCatching {
                val d = AppDatabase.get(app).dao()
                val accounts = d.allAccounts().filter { it.type == "CARD" && !it.archived }
                val txns = d.allTxns()
                val cycles = d.allCardCycleSettings()
                val metas = d.allStatementMetas()
                val zone = ZoneId.systemDefault()
                val now = ZonedDateTime.now(zone)
                val today = now.toLocalDate()

                wm.cancelAllWorkByTag(CARD_DUE_TAG)
                for (a in accounts) {
                    // Reminder switches are a current preference, not a historical boundary.
                    val latest = cycles.filter { it.accountId == a.id }.maxByOrNull { it.effectiveFrom } ?: continue
                    if (!latest.notifyEnabled) continue
                    val bill = CardCycleMath.calculate(a, txns, cycles, metas, today, zone)
                    val due = CardCycleMath.nextReminder(bill, today, zone) {
                        prefs.hasCardDueSeen(a.id, it.periodEnd)
                    } ?: continue
                    val dueMs = due.dueDate ?: continue
                    val dueDate = Instant.ofEpochMilli(dueMs).atZone(zone).toLocalDate()
                    val notifyDate = dueDate.minusDays(latest.notifyDaysBefore.coerceIn(0, 60).toLong())
                    val runAt = ZonedDateTime.of(notifyDate, LocalTime.of(9, 0), zone)
                    val dueDelay = Duration.between(now, runAt).toMillis().coerceAtLeast(0L)
                    // Do not repeat a reminder inside the user's quiet period. A later unpaid
                    // statement waits for the same cooldown instead of being dropped.
                    val quietWait = quietWaitMs(prefs, "card-due-${a.id}", System.currentTimeMillis())
                    val delay = maxOf(dueDelay, quietWait)
                    val req = OneTimeWorkRequestBuilder<CardDueWorker>()
                        .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                        .setInputData(workDataOf(KEY_ACCOUNT to a.id))
                        .addTag(CARD_DUE_TAG)
                        .build()
                    wm.enqueueUniqueWork("card-due-${a.id}", ExistingWorkPolicy.REPLACE, req)
                }
            }
        }
    }
}

class CardDueWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val id = inputData.getLong(KEY_ACCOUNT, 0L)
        if (id == 0L) return Result.success()
        val prefs = AppPrefs.get(app)
        if (!prefs.remindersEnabled.value) return Result.success()
        if (!Perms.notifications(app)) return Result.success()

        val d = AppDatabase.get(app).dao()
        val account = d.allAccounts().firstOrNull { it.id == id && it.type == "CARD" && !it.archived }
            ?: return Result.success()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val cycles = d.allCardCycleSettings()
        val latest = cycles.filter { it.accountId == id }.maxByOrNull { it.effectiveFrom } ?: return Result.success()
        if (!latest.notifyEnabled) return Result.success()
        val bill = CardCycleMath.calculate(
            account, d.allTxns(), cycles, d.allStatementMetas(), today, zone
        )
        val due = CardCycleMath.nextReminder(bill, today, zone) {
            prefs.hasCardDueSeen(id, it.periodEnd)
        } ?: return Result.success()
        val dueMs = due.dueDate ?: return Result.success()

        val dueDate = Instant.ofEpochMilli(dueMs).atZone(zone).toLocalDate()
        val notifyDate = dueDate.minusDays(latest.notifyDaysBefore.coerceIn(0, 60).toLong())
        // A clock change can fire the job early; the next sync will schedule it again.
        if (today.isBefore(notifyDate)) return Result.success()

        // Respect the existing "stay quiet after a prompt" preference for this card. A blocked
        // attempt is rescheduled after the quiet window rather than silently lost.
        val key = "card-due-$id"
        if (!prefs.tryClaimPrompt(key, System.currentTimeMillis(), prefs.cooldownMs())) {
            CardDueScheduler.sync(app)
            return Result.success()
        }
        if (ReminderNotifier.cardDue(app, account.name, dueDate, 8200 + (id % 500).toInt())) {
            prefs.markCardDueSeen(id, due.periodEnd)
        }
        // Pick up the next unpaid statement (and let the quiet window delay it if needed).
        CardDueScheduler.sync(app)
        return Result.success()
    }
}
