package com.mtracker.app

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Looks ONLY at "which package came to the foreground" from UsageStatsManager.
 * No screen content, SMS, notification text or amount is ever read.
 *
 * A prompt is shown when the user LEAVES a watched app after staying at least the
 * chosen dwell time. Nothing interrupts an ongoing payment.
 */
class AppLaunchMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var lastPoll = System.currentTimeMillis()
    private var sessionPkg: String? = null
    private var sessionStart = 0L
    private var pausedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = AppPrefs.get(this)
        if (!p.remindersEnabled.value || p.reminderMode.value != "INSTANT") {
            stopSelf()
            return START_NOT_STICKY
        }
        ReminderNotifier.ensureChannels(this)
        val status = NotificationCompat.Builder(this, ReminderNotifier.CH_WATCH)
            .setSmallIcon(R.drawable.ic_stat_rupee)
            .setContentTitle("Arthak is watching for payments")
            .setContentText("Tap to manage")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(activityPi(this, 8005, null) { putExtra(Extras.OPEN, "reminders") })
            .build()
        try {
            ServiceCompat.startForeground(
                this, SERVICE_ID, status,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            )
        } catch (e: Exception) {
            // OEM ROMs can refuse the type or the notification slot; do not crash the app.
            stopSelf()
            return START_NOT_STICKY
        }
        if (job == null) {
            lastPoll = System.currentTimeMillis()
            job = scope.launch {
                while (isActive) {
                    poll()
                    delay(1500)
                }
            }
        }
        return START_STICKY
    }

    private fun poll() {
        val p = AppPrefs.get(this)
        if (!p.remindersEnabled.value || p.reminderMode.value != "INSTANT") {
            stopSelf()
            return
        }
        if (!Perms.usage(this)) {
            // Access was revoked in system settings; stop instead of running an empty status bar.
            stopSelf()
            return
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isInteractive) {
            // Screen off is an exit; no resume event follows it.
            closeSession(p, System.currentTimeMillis())
            lastPoll = System.currentTimeMillis()
            return
        }

        val usm = getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val events = try {
            usm.queryEvents(lastPoll, now)
        } catch (e: Exception) {
            // Usage access was revoked; stop quietly and let Settings show the fix.
            stopSelf()
            return
        }
        lastPoll = now
        val e = UsageEvents.Event()
        val watch = p.watchApps.value
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    if (pkg == sessionPkg) {
                        // Returning within five seconds is the same visit, not a new one.
                        if (pausedAt != 0L && e.timeStamp - pausedAt <= 5_000L) {
                            pausedAt = 0L
                        } else if (pausedAt != 0L) {
                            closeSession(p, pausedAt)
                            if (pkg in watch) startSession(pkg, e.timeStamp)
                        }
                    } else {
                        if (sessionPkg != null) {
                            closeSession(p, pausedAt.takeIf { it > 0L } ?: e.timeStamp)
                        }
                        if (pkg in watch) startSession(pkg, e.timeStamp)
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    if (pkg == sessionPkg && pausedAt == 0L) pausedAt = e.timeStamp
                }
            }
        }
    }

    private fun startSession(pkg: String, at: Long) {
        sessionPkg = pkg
        sessionStart = at
        pausedAt = 0L
    }

    private fun closeSession(p: AppPrefs, at: Long) {
        val pkg = sessionPkg ?: return
        val start = sessionStart
        sessionPkg = null
        sessionStart = 0L
        pausedAt = 0L
        if (start <= 0L || at <= start) return
        if (at - start < p.dwellSec.value * 1000L) return
        val c = applicationContext
        ReminderNotifier.show(c, pkg, Perms.label(c, pkg), p.preferredAccount(pkg) ?: 0L)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val SERVICE_ID = 1
    }
}
