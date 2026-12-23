package com.arthak.app

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

/** Payment prompts use a disjoint notification-id band; small ids belong to fixed app notices. */
fun pendingNotificationId(pid: Long): Int = 1000 + pid.toInt()

/** Notification tags isolate every dynamic notice even if numeric ids or hashes collide. */
fun pendingNotificationTag(pid: Long): String = "pending:$pid"

/**
 * Activity PendingIntents compare only by request code (extras are ignored), so pending rows use
 * a wide dedicated band that cannot overlap singleton notices (0..9,999) or commitments (1.6b+).
 */
internal fun pendingRequestCode(pid: Long, rc: Int): Int {
    val slots = 500_000_000L
    return 10_000 + Math.floorMod(pid, slots).toInt() * 3 + rc
}

private const val COMMIT_REQUEST_BASE = 1_600_000_000

fun activityPi(c: Context, rc: Int, type: String?, extra: Intent.() -> Unit = {}): PendingIntent {
    val i = Intent(c, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(Extras.TOKEN, AppPrefs.get(c).intentToken)
        if (type != null) putExtra(Extras.TYPE, type)
        extra()
    }
    return PendingIntent.getActivity(c, rc, i, PI_FLAGS)
}

object ReminderNotifier {
    const val CH = "reminders"
    /** The foreground-service notice. Kept at MIN so it never makes a sound or badge. */
    const val CH_WATCH = "watch"
    /** Older installs used this id; ensureChannels migrates them and deletes it. */
    private const val CH_WATCH_LEGACY = "monitor"
    const val CH_CHECKIN = "checkin"
    const val CH_UPDATE = "updates"
    const val CH_CARD = "card_due"
    const val CH_COMMIT = "commitments"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "Payment reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
        )
        // A foreground service must show a notification. Minimum importance keeps it out of the
        // status bar on Android 13+, silent, badge-free and hidden on the lock screen.
        nm.createNotificationChannel(
            NotificationChannel(CH_WATCH, "Payment watcher", NotificationManager.IMPORTANCE_MIN).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
                description = "Shown while Arthak watches for payment apps. Tap to manage."
            }
        )
        // One-time migration: never keep two watcher channels side by side.
        nm.deleteNotificationChannel(CH_WATCH_LEGACY)
        nm.createNotificationChannel(
            NotificationChannel(CH_CHECKIN, "Daily check-in", NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATE, "Updates & confirmations", NotificationManager.IMPORTANCE_LOW).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CARD, "Card due reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                description = "A quiet reminder before a credit-card bill is due. No amount is shown."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_COMMIT, "Committed reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                description = "A quiet reminder two days before a committed head is due. No amount is shown."
            }
        )
    }

    /** One prompt per quiet period. No amount or merchant is read from anywhere. */
    fun show(c: Context, pkg: String, label: String, accountId: Long) {
        val app = c.applicationContext
        scope.launch {
            val p = AppPrefs.get(app)
            val now = System.currentTimeMillis()
            if (!p.tryClaimPrompt(pkg, now, p.cooldownMs())) return@launch
            val dao = AppDatabase.get(app).dao()
            val pid = dao.insertPending(
                Pending(time = now, pkg = pkg, label = label, accountId = accountId)
            )
            val accountName = if (accountId != 0L) {
                dao.allAccounts().firstOrNull { it.id == accountId }?.name.orEmpty()
            } else ""
            post(app, pid, pkg, label, accountId, accountName)
            // Keep an already visible summary or check-in count in step with the new prompt.
            syncPendingOverview(app, dao.pendingCount())
        }
    }

    /** Cancel every prompt notice tied to rows that were answered, dismissed or expired. */
    fun cancelPromptNotices(c: Context, ids: Iterable<Long>) {
        val nm = NotificationManagerCompat.from(c)
        ids.forEach { nm.cancel(pendingNotificationTag(it), pendingNotificationId(it)) }
    }

    /** Restore replaces the pending table, so notices from the replaced rows must not linger. */
    fun cancelAllPromptNotices(c: Context) {
        val active = runCatching {
            c.getSystemService(NotificationManager::class.java).activeNotifications
        }.getOrNull().orEmpty()
        val nm = NotificationManagerCompat.from(c)
        active.forEach { sbn ->
            if (sbn.tag?.startsWith("pending:") == true) nm.cancel(sbn.tag, sbn.id)
        }
        nm.cancel(ID_SUMMARY)
        nm.cancel(CheckinNotifier.ID)
    }

    private fun hasActiveUntagged(c: Context, id: Int): Boolean = runCatching {
        c.getSystemService(NotificationManager::class.java).activeNotifications
            .any { it.id == id && it.tag == null }
    }.getOrDefault(false)

    /** Keeps summary/check-in notices in step after a prompt is logged, ignored or expires. */
    fun syncPendingOverview(c: Context, remaining: Int) {
        val nm = NotificationManagerCompat.from(c)
        if (remaining <= 0) {
            nm.cancel(ID_SUMMARY)
            nm.cancel(CheckinNotifier.ID)
            return
        }
        if (hasActiveUntagged(c, ID_SUMMARY)) summary(c, remaining)
        if (hasActiveUntagged(c, CheckinNotifier.ID)) CheckinNotifier.show(c, remaining)
    }

    /** One summary for the latest quiet scan. No amount or merchant is read from anywhere. */
    @SuppressLint("MissingPermission")
    fun summary(c: Context, count: Int) {
        ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (count <= 0) { nm.cancel(ID_SUMMARY); return }
        if (!nm.areNotificationsEnabled()) return
        val pub = NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak")
            .setContentText("Payment reminder available")
            .build()
        nm.notify(ID_SUMMARY, NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle(if (count == 1) "1 payment visit to log" else "$count payment visits to log")
            .setContentText("Tap to review. Ignore anything that was not a payment.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(pub)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityPi(c, 8001, null) { putExtra(Extras.OPEN, "unlogged") })
            .build())
    }

    private const val ID_SUMMARY = 4
    private const val ID_CARD = 5
    private const val ID_UPDATE = 6
    private const val ID_BACKUP_FAILED = 7
    private const val ID_COMMIT = 8

    /** Each release gets its own tag, so hash collisions can never replace another release's notice. */
    private fun updateTag(tag: String) = "update:$tag"

    private fun commitmentTag(headName: String, dueDay: Int, month: java.time.LocalDate) =
        "commit:$headName|${monthKey(month)}|$dueDay"

    @SuppressLint("MissingPermission")
    fun updateAvailable(c: Context, tag: String) {
        ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        nm.notify(updateTag(tag), ID_UPDATE, NotificationCompat.Builder(c, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak $tag is ready")
            .setContentText("Tap to update. It takes a few seconds.")
            .setAutoCancel(true)
            .setContentIntent(activityPi(c, 8002, null) { putExtra(Extras.OPEN, "updates") }).build())
    }

    /** Failure notice for the daily encrypted backup worker. No financial data is shown. */
    @SuppressLint("MissingPermission")
    fun backupFailed(c: Context) {
        ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        nm.notify(ID_BACKUP_FAILED, NotificationCompat.Builder(c, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Backup did not finish")
            .setContentText("Check the backup folder or passphrase in Settings → Backup & restore.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(activityPi(c, 8004, null) { putExtra(Extras.OPEN, "data") })
            .build())
    }

    /**
     * One reminder per unpaid statement. The lock screen never shows an amount, merchant or
     * card number; only the card name and due date requested by the user.
     */
    @SuppressLint("MissingPermission")
    fun cardDue(c: Context, cardName: String, dueDate: java.time.LocalDate, accountId: Long): Boolean {
        ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return false
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)
        val whenText = dueDate.format(fmt)
        val pub = NotificationCompat.Builder(c, CH_CARD)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak")
            .setContentText("Card bill reminder")
            .build()
        val b = NotificationCompat.Builder(c, CH_CARD)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("$cardName bill due $whenText")
            .setContentText("Open Arthak to pay or review the statement.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(pub)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityPi(c, 8200, null))
        nm.notify("card-due:$accountId", ID_CARD, b.build())
        return true
    }

    /**
     * Two days before a committed head is due. The lock screen shows only the head name and the
     * due day, never an amount.
     */
    @SuppressLint("MissingPermission")
    fun commitmentDue(c: Context, headName: String, dueDay: Int, month: java.time.LocalDate) {
        ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        val due = month.withDayOfMonth(dueDay.coerceIn(1, month.lengthOfMonth()))
        val whenText = due.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH))
        val pub = NotificationCompat.Builder(c, CH_COMMIT)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak")
            .setContentText("Committed reminder")
            .build()
        val tag = commitmentTag(headName, dueDay, month)
        nm.notify(tag, ID_COMMIT, NotificationCompat.Builder(c, CH_COMMIT)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("$headName due $whenText")
            .setContentText("Two days left. Open Arthak to settle or review it.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(pub)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityPi(c, COMMIT_REQUEST_BASE + (tag.hashCode() and 0x7fff), null) { putExtra(Extras.OPEN, "budgets") })
            .build())
    }

    @SuppressLint("MissingPermission")
    private fun post(c: Context, pid: Long, pkg: String, label: String, accountId: Long, accountName: String) {
        ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        val nid = pendingNotificationId(pid)
        val tag = pendingNotificationTag(pid)
        val token = AppPrefs.get(c).intentToken
        val appLocked = AppPrefs.get(c).lockEnabled.value

        // Opening Expense / Income only creates an empty draft. No ledger write happens from the notification.
        fun draft(type: String, rc: Int) = activityPi(c, pendingRequestCode(pid, rc), type) {
            putExtra(Extras.ACCOUNT, accountId)
            putExtra(Extras.PKG, pkg)
            putExtra(Extras.NOTIF_ID, nid)
            putExtra(Extras.NOTIF_TAG, tag)
            putExtra(Extras.PENDING, pid)
        }
        val ignore = PendingIntent.getBroadcast(
            c, pendingRequestCode(pid, 3),
            Intent(c, NotificationActionReceiver::class.java).setAction(Extras.ACTION_IGNORE).setPackage(c.packageName)
                .putExtra(Extras.TOKEN, token).putExtra(Extras.NOTIF_ID, nid).putExtra(Extras.NOTIF_TAG, tag)
                .putExtra(Extras.PENDING, pid),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Swiping the notification away hides only the notice; the stored prompt stays under
        // "Unlogged payments" so it can still be logged or ignored later.
        val dismiss = PendingIntent.getBroadcast(
            c, pendingRequestCode(pid, 4),
            Intent(c, NotificationActionReceiver::class.java).setAction(Extras.ACTION_DISMISS).setPackage(c.packageName)
                .putExtra(Extras.TOKEN, token).putExtra(Extras.NOTIF_ID, nid).putExtra(Extras.NOTIF_TAG, tag),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pub = NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak")
            .setContentText("Payment reminder — unlock to view")
            .build()

        val b = NotificationCompat.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Did you pay via $label?")
            .setContentText(
                if (appLocked) "Open Arthak and unlock to log it."
                else if (accountName.isNotBlank()) "Linked to $accountName. Choose expense, income or ignore."
                else "Choose expense, income or ignore. You enter the details."
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(pub)
            .setAutoCancel(true).setOnlyAlertOnce(true)
            .setTimeoutAfter(30 * 60_000L)   // the stored row waits until recorded or 24 h old
            .setDeleteIntent(dismiss)
            .setContentIntent(draft("EXPENSE", 0))

        if (!appLocked) {
            b.addAction(0, "Expense", draft("EXPENSE", 1))
            b.addAction(0, "Income", draft("INCOME", 2))
            b.addAction(0, "Ignore", ignore)
        }
        nm.notify(tag, nid, b.build())
    }
}

/** Evening nudge: unlogged payments, or nothing logged today. */
object CheckinNotifier {
    const val ID = 3

    @SuppressLint("MissingPermission")
    fun show(c: Context, pending: Int) {
        ReminderNotifier.ensureChannels(c)
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        val appLocked = AppPrefs.get(c).lockEnabled.value
        val title = if (pending > 0) "$pending payment(s) not logged yet" else "Nothing logged today"
        val pub = NotificationCompat.Builder(c, ReminderNotifier.CH_CHECKIN)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak")
            .setContentText("Daily check-in")
            .build()
        val b = NotificationCompat.Builder(c, ReminderNotifier.CH_CHECKIN)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle(title)
            .setContentText("Takes 5 seconds. Add it before you forget.")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(pub)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityPi(c, 7001, if (pending > 0) null else "EXPENSE") {
                if (pending > 0) putExtra(Extras.OPEN, "unlogged")
                putExtra(Extras.NOTIF_ID, ID)
            })
            .addAction(0, "Add expense", activityPi(c, 7002, "EXPENSE") { putExtra(Extras.NOTIF_ID, ID) })
        if (pending == 0 && !appLocked) b.addAction(
            0, "No spending today",
            PendingIntent.getBroadcast(
                c, 7003,
                Intent(c, NotificationActionReceiver::class.java).setAction(Extras.ACTION_NO_SPEND)
                    .setPackage(c.packageName)
                    .putExtra(Extras.TOKEN, AppPrefs.get(c).intentToken)
                    .putExtra(Extras.NOTIF_ID, ID),
                PI_FLAGS
            )
        )
        nm.notify(ID, b.build())
    }
}
