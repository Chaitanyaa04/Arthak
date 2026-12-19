package com.arthak.app

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

private enum class WatchResult { NONE, HIDDEN, UNCHANGED }

/**
 * One calm page that explains Android's foreground-service notice and lets the user hide it in
 * two taps. It never reads notification content and never asks for a NotificationListenerService
 * or AccessibilityService: only Usage Access, as before.
 */
@Composable
fun WatchNoticePage(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val p = AppPrefs.get(ctx)
    var result by remember { mutableStateOf(WatchResult.NONE) }
    var wentToSettings by rememberSaveable { mutableStateOf(false) }
    var hideAfterPermission by remember { mutableStateOf(false) }
    val modernAndroid = Build.VERSION.SDK_INT >= 33

    // Seeing this page once is enough; reopening it from Settings never nags again.
    LaunchedEffect(Unit) { p.setMonitorNoticeSeen(true) }

    fun openChannelSettings(c: android.content.Context) {
        // The channel must exist before the intent; Android opens the exact toggle otherwise.
        ReminderNotifier.ensureChannels(c)
        val i = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, ReminderNotifier.CH_WATCH)
        if (!c.openSafely(i)) c.openSafely(Perms.notificationSettings(c))
    }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (hideAfterPermission) {
            hideAfterPermission = false
            openChannelSettings(ctx)
            wentToSettings = true
        } else {
            onClose()
        }
    }

    fun hideNow() {
        ReminderNotifier.ensureChannels(ctx)
        if (modernAndroid && ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            // Permission first, then the channel page: a denied app cannot change a channel.
            p.setNotificationPrompted(true)
            hideAfterPermission = true
            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openChannelSettings(ctx)
            wentToSettings = true
        }
    }

    var batteryFree by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        batteryFree = ctx.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(ctx.packageName)
        if (!wentToSettings) return@LifecycleEventEffect
        wentToSettings = false
        val importance = ctx.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(ReminderNotifier.CH_WATCH)?.importance
            ?: NotificationManager.IMPORTANCE_MIN
        result = if (importance == NotificationManager.IMPORTANCE_NONE) {
            WatchResult.HIDDEN
        } else {
            WatchResult.UNCHANGED
        }
    }

    BackHandler(onBack = onClose)

    Column(
        Modifier.fillMaxSize().background(L.bg)
            .statusBarsPadding().navigationBarsPadding().padding(24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Cap("Background notification", color = L.muted)
        Spacer(Modifier.height(8.dp))
        Text(
            "Why you'll see a small notification",
            color = L.text, fontSize = 26.sp, fontWeight = FontWeight.Light, lineHeight = 32.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Arthak notices when you open a payment app so it can offer to log the expense. " +
                "Android requires apps that watch in the background to show a small status notification.",
            color = L.muted, fontSize = 14.sp, lineHeight = 21.sp
        )
        if (!modernAndroid) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Your Android version always shows this notification, but it's silent and minimal.",
                color = L.muted, fontSize = 13.sp, lineHeight = 19.sp
            )
        }
        Spacer(Modifier.height(18.dp))

        Panel {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (modernAndroid) "In the next screen, turn the toggle off, or set it to Silent. Then press back to return to Arthak."
                    else "In the next screen you can block or silence it. Your Android version may still keep the line visible.",
                    color = L.text, fontSize = 13.sp, lineHeight = 19.sp
                )
                Text(
                    "Nothing else changes. Arthak keeps watching for payments either way.",
                    color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        when (result) {
            WatchResult.NONE -> {
                MonoButton("Hide it", { hideNow() }, Modifier.fillMaxWidth().heightIn(min = 48.dp))
                Spacer(Modifier.height(10.dp))
                MonoButton("Keep it", onClose, Modifier.fillMaxWidth().heightIn(min = 48.dp), filled = false)
            }
            WatchResult.HIDDEN -> {
                Text(
                    "Hidden. Arthak keeps working quietly in the background.",
                    color = L.green, fontSize = 13.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                MonoButton("Done", onClose, Modifier.fillMaxWidth().heightIn(min = 48.dp))
            }
            WatchResult.UNCHANGED -> {
                Text(
                    "Still visible. You can hide it from that same screen whenever you like.",
                    color = L.muted, fontSize = 13.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                MonoButton("Try again", { hideNow() }, Modifier.fillMaxWidth().heightIn(min = 48.dp))
                Spacer(Modifier.height(10.dp))
                MonoButton("Keep it", onClose, Modifier.fillMaxWidth().heightIn(min = 48.dp), filled = false)
            }
        }

        Spacer(Modifier.height(24.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (batteryFree) "Battery use is unrestricted" else "Run without battery limits",
                    color = L.text, fontSize = 13.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (batteryFree) "Arthak can stay available in the background."
                    else "Optional. Helps on Xiaomi, Oppo and Vivo phones that stop background apps.",
                    color = L.muted, fontSize = 11.sp, lineHeight = 16.sp
                )
            }
            Spacer(Modifier.width(12.dp))
            MonoButton(
                if (batteryFree) "Check" else "Open",
                {
                    val i = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    if (!ctx.openSafely(i)) ctx.openSafely(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                },
                Modifier.heightIn(min = 48.dp), filled = false
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Arthak only sees which app came to the front. It never reads screen content, SMS or notification text.",
            color = L.muted, fontSize = 11.sp, lineHeight = 16.sp
        )
        Spacer(Modifier.height(12.dp))
    }
}
