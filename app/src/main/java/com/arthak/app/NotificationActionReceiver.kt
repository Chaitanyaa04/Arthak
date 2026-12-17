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
        val nid = i.getIntExtra(Extras.NOTIF_ID, -1)
        val pid = i.getLongExtra(Extras.PENDING, 0L)
        val nm = NotificationManagerCompat.from(c)
        // Ignore and swipe-away are safe even with App Lock: they only delete a prompt,
        // never a ledger row. ACTION_WRONG is the old name for Ignore, kept for stale notifications.
        if (i.action == Extras.ACTION_IGNORE || i.action == Extras.ACTION_WRONG || i.action == Extras.ACTION_DISMISS) {
            nm.cancel(nid)
            if (pid != 0L) async(c) { it.dao().deletePending(pid) }
            return
        }
        // Defense-in-depth: no background ledger mutation while App Lock is enabled.
        if (AppPrefs.get(c).lockEnabled.value) {
            nm.cancel(nid)
            return
        }
        when (i.action) {
            // Evening check-in: confirm a zero-spend day (keeps the streak alive).
            Extras.ACTION_NO_SPEND -> {
                nm.cancel(nid)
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
