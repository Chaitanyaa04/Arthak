package com.arthak.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val prefs = AppPrefs.get(c)
        // Only PendingIntents posted by this app carry a valid rotating token.
        if (!secretEquals(i.getStringExtra(Extras.TOKEN), prefs.intentToken)) return
        val nid = i.getIntExtra(Extras.NOTIF_ID, -1)
        val tag = i.getStringExtra(Extras.NOTIF_TAG)
        val pid = i.getLongExtra(Extras.PENDING, 0L)
        val nm = NotificationManagerCompat.from(c)
        fun cancelNotice() {
            if (nid < 0) return
            if (tag != null) nm.cancel(tag, nid) else nm.cancel(nid)
        }
        // App Lock is the same boundary here as in the UI: no stored prompt or ledger change
        // from a notification action, not even Ignore/swipe-away. The notice itself is cleared.
        if (prefs.lockEnabled.value) {
            cancelNotice()
            return
        }
        when (i.action) {
            Extras.ACTION_IGNORE, Extras.ACTION_WRONG -> {
                cancelNotice()
                if (pid > 0L) async(c) {
                    it.dao().deletePending(pid)
                    ReminderNotifier.syncPendingOverview(c, it.dao().pendingCount())
                }
            }
            // Swiping a prompt away only hides its notice; the stored row stays for later logging.
            Extras.ACTION_DISMISS -> cancelNotice()
            // Evening check-in: confirm a zero-spend day (keeps the streak alive).
            Extras.ACTION_NO_SPEND -> {
                cancelNotice()
                async(c) { it.dao().insertMark(DayMark(today())) }
            }
        }
    }

    private fun async(c: Context, block: suspend (AppDatabase) -> Unit) {
        val pr = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { block(AppDatabase.get(c)) } finally { pr.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            MonitorController.sync(c)
            UpdateScheduler.sync(c)
            CheckinScheduler.sync(c)
        }
    }
}
