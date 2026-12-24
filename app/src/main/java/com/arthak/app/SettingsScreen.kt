package com.arthak.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Help
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.roundToInt

private const val ARTHAK_SHARE_URL = "https://chaitanyaa04.github.io/Arthak/"

private fun shareArthak(c: Context) {
    val text = "Arthak — private offline expense tracker\n$ARTHAK_SHARE_URL"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    c.openSafely(Intent.createChooser(intent, "Share Arthak"))
}

@Composable
fun SettingsScreen(
    vm: MainViewModel,
    onMsg: (String) -> Unit,
    modifier: Modifier = Modifier,
    startPage: String = "home",
    onConfirm: (String, () -> Unit) -> Unit = { _, go -> go() }
) {
    var page by rememberSaveable(startPage) { mutableStateOf(startPage) }
    BackHandler(page != "home") { page = "home" }
    val back = { page = "home" }
    Box(modifier.fillMaxSize()) {
        when (page) {
            "home" -> SettingsHome { page = it }
            "appearance" -> AppearancePage(vm, back)
            "insights" -> InsightsPage(vm, back)
            "security" -> SecurityPage(vm, onMsg, onConfirm, back)
            "reminders" -> RemindersPage(vm, back)
            "habits" -> HabitsPage(vm, back)
            "categories" -> CategoriesPage(vm, onMsg, back)
            "entryform" -> EntryFormPage(vm, back)
            "recurring" -> RecurringPage(vm, onConfirm, back)
            "data" -> DataPage(vm, onMsg, onConfirm, back)
            "recycle" -> RecycleBinPage(vm, onMsg, onConfirm, back)
            "history" -> ChangeHistoryPage(vm, back)
            "updates" -> UpdatesPage(vm, onMsg, onConfirm, back)
            "share" -> SharePage(back, onMsg)
            "help" -> HelpPage(back)
            else -> AboutPage(back)
        }
    }
}

@Composable
private fun SubPage(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            Row(Modifier.fillMaxWidth().clickable(onClick = onBack).padding(24.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cap("‹ Back", color = L.muted)
                Spacer(Modifier.width(14.dp))
                Cap(title, color = L.text)
            }
            Hairline()
        }
        content()
    }
}

private data class SettingsConfirm(
    val title: String,
    val body: String,
    val confirmLabel: String = "Delete",
    val danger: Boolean = true,
    val action: () -> Unit
)

@Composable
private fun SettingsConfirmDialog(confirm: SettingsConfirm, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = L.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(confirm.title, color = L.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = { Text(confirm.body, color = L.muted, fontSize = 13.sp, lineHeight = 19.sp) },
        confirmButton = {
            TextButton({
                onDismiss()
                confirm.action()
            }) { Text(confirm.confirmLabel, color = if (confirm.danger) L.red else L.accent) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = L.muted) } }
    )
}

@Composable
private fun NavRow(title: String, sub: String? = null, icon: ImageVector, last: Boolean, onClick: () -> Unit) {
    Column(Modifier.tactile(pressedScale = 0.995f, onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(L.text.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = L.text, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = L.text, fontSize = 15.sp)
                // The icon already names the area; a second line is only kept when it adds facts.
                if (!sub.isNullOrBlank()) Text(sub, color = L.muted, fontSize = 12.sp)
            }
            Text("›", color = L.muted, fontSize = 22.sp)
        }
        if (!last) Hairline(Modifier.padding(start = 68.dp))
    }
}

@Composable
private fun SettingsHome(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val latest by AppPrefs.get(ctx).latestTag.collectAsState()
    val hasUpdate = latest.isNotBlank() && Updater.isNewer(latest, BuildConfig.VERSION_NAME)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
        item { Cap("Look & safety", Modifier.padding(24.dp, 12.dp, 24.dp, 8.dp), color = L.text) }
        item {
            Panel(Modifier.padding(horizontal = 16.dp)) {
                NavRow("Appearance", "Theme & formatting", Icons.Rounded.Palette, false) { go("appearance") }
                NavRow("Security & privacy", "App lock & privacy", Icons.Rounded.Lock, true) { go("security") }
            }
        }
        item { Cap("Insights", Modifier.padding(24.dp, 24.dp, 24.dp, 8.dp), color = L.text) }
        item {
            Panel(Modifier.padding(horizontal = 16.dp)) {
                NavRow("Insights sections", "Choose what appears, and in what order", Icons.Rounded.BarChart, true) { go("insights") }
            }
        }
        item { Cap("Entry & reminders", Modifier.padding(24.dp, 24.dp, 24.dp, 8.dp), color = L.text) }
        item {
            Panel(Modifier.padding(horizontal = 16.dp)) {
                NavRow("Payment reminders", "Instant or quiet prompts", Icons.Rounded.Notifications, false) { go("reminders") }
                NavRow("Daily check-in", null, Icons.Rounded.Today, false) { go("habits") }
                NavRow("Expense & income heads", "Names, icons & order", Icons.Rounded.Label, false) { go("categories") }
                NavRow("Entry form layout", "Drag, show or hide fields", Icons.Rounded.FormatListBulleted, false) { go("entryform") }
                NavRow("Repeating transactions", "Rent, bills, SIPs", Icons.Rounded.Repeat, true) { go("recurring") }
            }
        }
        item { Cap("Your data", Modifier.padding(24.dp, 24.dp, 24.dp, 8.dp), color = L.text) }
        item {
            Panel(Modifier.padding(horizontal = 16.dp)) {
                NavRow("Backup & restore", "Backup, restore & CSV", Icons.Rounded.Backup, false) { go("data") }
                NavRow("Recycle bin", "Recover deleted entries", Icons.Rounded.Delete, false) { go("recycle") }
                NavRow("Change history", "Edits, deletes & restores", Icons.Rounded.History, true) { go("history") }
            }
        }
        item { Cap("App & help", Modifier.padding(24.dp, 24.dp, 24.dp, 8.dp), color = L.text) }
        item {
            Panel(Modifier.padding(horizontal = 16.dp)) {
                NavRow("App updates", if (hasUpdate) "$latest is available" else "Version ${BuildConfig.VERSION_NAME}", Icons.Rounded.SystemUpdate, false) { go("updates") }
                NavRow("Share Arthak", null, Icons.Rounded.Share, false) { go("share") }
                NavRow("Install & permissions", "Play Protect, usage access", Icons.Rounded.Help, false) { go("help") }
                NavRow("About Arthak", "Version & build info", Icons.Rounded.Info, true) { go("about") }
            }
        }
    }
}

@Composable
private fun InsightsPage(vm: MainViewModel, onBack: () -> Unit) {
    val p = vm.prefs
    val order by p.insightsOrder.collectAsState()
    SubPage("Insights", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Choose which sections appear on the Insights tab and the order they appear in. " +
                        "Total spend always stays at the top.",
                    color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                )
                MonoButton("Restore default order", { p.resetInsightsOrder() }, filled = false)
            }
            Hairline()
        }
        order.forEachIndexed { index, raw ->
            val key = raw.removePrefix("-")
            val shown = !raw.startsWith("-")
            item(key = key) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(L.surface)
                                .then(if (index > 0) Modifier.tactile { p.moveInsight(key, -1) } else Modifier),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up", tint = if (index > 0) L.muted else L.border, modifier = Modifier.size(18.dp)) }
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(L.surface)
                                .then(if (index < order.lastIndex) Modifier.tactile { p.moveInsight(key, 1) } else Modifier),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.KeyboardArrowDown, "Move down", tint = if (index < order.lastIndex) L.muted else L.border, modifier = Modifier.size(18.dp)) }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(insightSectionLabel(key), color = if (shown) L.text else L.muted, fontSize = 15.sp, maxLines = 1)
                            Cap(if (shown) "Shown" else "Hidden", color = L.muted)
                        }
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(L.surface)
                                .tactile { p.setInsightEnabled(key, !shown) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (shown) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = if (shown) "Hide section" else "Show section",
                                tint = if (shown) L.text else L.muted, modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    Hairline(Modifier.padding(start = 52.dp))
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun AppearancePage(vm: MainViewModel, onBack: () -> Unit) {
    val p = vm.prefs
    val theme by p.theme.collectAsState()
    val hide by p.hideBalances.collectAsState()
    val haptics by p.haptics.collectAsState()
    val showDaily by p.showDailyCard.collectAsState()
    val parens by p.parenNegatives.collectAsState()
    SubPage("Appearance", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CapInfo("Theme", "System dark uses Soft Dark. OLED is pure black.", color = L.text)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("OLED Black", theme == "OLED") { p.setTheme("OLED") }
                    Chip("Soft Dark", theme == "SOFT_DARK") { p.setTheme("SOFT_DARK") }
                    Chip("Editorial White", theme == "PAPER") { p.setTheme("PAPER") }
                    Chip("System", theme == "SYSTEM") { p.setTheme("SYSTEM") }
                }
                Spacer(Modifier.height(4.dp))
                SwitchRow("Hide balances (••••)", hide) { p.setHide(it) }
                CapInfo("Negative amount style", "Positive amounts are never marked with a plus sign.", color = L.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("−₹1,250", !parens) { p.setParenNegatives(false) }
                    Chip("(₹1,250)", parens) { p.setParenNegatives(true) }
                }
                CapInfo("Safe today", "A small guide on Ledger. It never changes your data.", color = L.text)
                SwitchRow("Show daily card", showDaily) { p.setShowDailyCard(it) }
                SwitchRow("Haptic feedback", haptics) { p.setHaptics(it) }
            }
        }
    }
}

@Composable
private fun SecurityPage(vm: MainViewModel, onMsg: (String) -> Unit, onConfirm: (String, () -> Unit) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    val lock by p.lockEnabled.collectAsState()
    val secure by p.secure.collectAsState()
    val canAuth = remember {
        val bm = BiometricManager.from(ctx)
        bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS ||
            bm.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    }
    SubPage("Security & privacy", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SwitchRow("App lock (fingerprint, face or phone PIN)", lock) { enable ->
                    if (enable) {
                        if (!canAuth) onMsg("Set a screen lock in Android settings first") else p.setLock(true)
                    } else {
                        onConfirm("Turn off app lock") { p.setLock(false) }
                    }
                }
                SwitchRow("Hide in recents & block screenshots", secure) { p.setSecure(it) }
                Spacer(Modifier.height(8.dp))
                CapInfo("Privacy promise", "Your transactions, accounts and people never leave this phone. No analytics, ads, accounts or servers. Internet is used only for app updates, which you can switch off.", color = L.text)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemindersPage(vm: MainViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    val remindersOn by p.remindersEnabled.collectAsState()
    val mode by p.reminderMode.collectAsState()
    val monitorFallback by p.monitorFallback.collectAsState()
    val dwell by p.dwellSec.collectAsState()
    val cooldown by p.cooldownSec.collectAsState()
    val watch by p.watchApps.collectAsState()
    val links by p.appAccounts.collectAsState()
    val allAccs by vm.orderedAccounts.collectAsState()
    // Keep a linked account visible even if it was archived later, so it can be unlinked.
    val linkedIds = remember(links) { links.values.flatten().toSet() }
    val accs = remember(allAccs, linkedIds) { allAccs.filter { !it.archived || it.id in linkedIds } }
    var installed by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var browse by remember { mutableStateOf(false) }
    var editingPkg by remember { mutableStateOf<String?>(null) }
    var showWatchNotice by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(Unit) { installed = withContext(Dispatchers.IO) { loadLaunchables(ctx) } }
    val usageOk = remember(tick) { Perms.usage(ctx) }
    val notifOk = remember(tick) { Perms.notifications(ctx) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val suggested = remember(installed, watch) {
        installed.filter { looksLikePayment(it.first, it.second) && it.second !in watch }.take(3)
    }
    val appCount = if (watch.size == 1) "1 app" else "${watch.size} apps"
    val status = when {
        !remindersOn -> "Off"
        !usageOk -> "Needs usage access"
        !notifOk -> "Allow notifications"
        mode == "INSTANT" && monitorFallback -> "On · Quiet fallback (instant unavailable)"
        mode == "INSTANT" -> "On · Instant · $appCount"
        else -> "On · Quiet · $appCount"
    }

    if (showWatchNotice) {
        WatchNoticePage {
            showWatchNotice = false
            MonitorController.sync(ctx)
        }
        return
    }

    SubPage("Payment reminders", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Panel {
                    Column(Modifier.padding(16.dp)) {
                        SwitchRow("Payment reminders", remindersOn) {
                            p.setRemindersEnabled(it)
                            if (it && mode == "INSTANT" && !p.monitorNoticeSeen.value) showWatchNotice = true
                            else MonitorController.sync(ctx)
                        }
                        Text(
                            status,
                            color = if (remindersOn && usageOk && notifOk && !(mode == "INSTANT" && monitorFallback)) L.green else L.muted,
                            fontSize = 12.sp
                        )
                    }
                }
                if (remindersOn && mode == "INSTANT" && monitorFallback) {
                    Text(
                        "Instant monitoring could not start on this phone. Arthak is checking about every 15 minutes instead.",
                        color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModeTile("Instant", "Ask when you leave a payment app", Icons.Rounded.Bolt, mode == "INSTANT") {
                        p.setRemindersEnabled(true)
                        p.setMode("INSTANT")
                        if (!p.monitorNoticeSeen.value) showWatchNotice = true
                        else MonitorController.sync(ctx)
                    }
                    ModeTile("Quiet", "Check every 15 minutes", Icons.Rounded.Schedule, mode == "QUIET") {
                        p.setRemindersEnabled(true)
                        p.setMode("QUIET")
                        MonitorController.sync(ctx)
                    }
                }
                if (mode == "INSTANT") {
                    Cap("Notify after", color = L.text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StepButton("−") { p.setDwell(dwell - 5) }
                        Text("${dwell}s", color = L.text, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.width(56.dp))
                        StepButton("+") { p.setDwell(dwell + 5) }
                        Spacer(Modifier.weight(1f))
                        Text("in the app", color = L.muted, fontSize = 12.sp)
                    }
                    Text(
                        "The prompt appears when you leave the app, so an ongoing payment is never interrupted.",
                        color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                } else {
                    Text(
                        "Checks about every 15 minutes. Short glances are ignored, and one summary replaces repeated prompts.",
                        color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
                StatusLink(Icons.Rounded.Notifications, "About the background notification") { showWatchNotice = true }
                Cap("After a prompt", color = L.text)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StepButton("−") { p.setCooldown(cooldown - 30) }
                    Text(
                        cooldownLabel(cooldown), color = L.text, fontSize = 18.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.width(76.dp)
                    )
                    StepButton("+") { p.setCooldown(cooldown + 30) }
                    Spacer(Modifier.weight(1f))
                    Text("same app", color = L.muted, fontSize = 12.sp)
                }
                Text(
                    "That app stays quiet for this long. A different app can still prompt, so a second payment is not missed.",
                    color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                )
                if (!usageOk) {
                    UsageSetupSteps(false, { openAppInfo(ctx) }, { openUsageAccess(ctx) })
                } else {
                    Cap("Usage access ready", color = L.green)
                }
                if (!Perms.notificationPermission(ctx)) {
                    MonoButton("Allow notifications", {
                        p.setNotificationPrompted(true)
                        notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }, filled = false)
                } else if (!notifOk) {
                    MonoButton("Open notification settings", { ctx.openSafely(Perms.notificationSettings(ctx)) }, filled = false)
                }
                StatusPill(DetectStatus("Payment prompts", remindersOn && usageOk && notifOk), null)
            }
        }
        item { Cap("Apps I watch", Modifier.padding(24.dp, 4.dp, 24.dp, 8.dp), color = L.text) }
        item {
            if (watch.isEmpty()) {
                Text("None yet. Add the apps you pay with below.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp, 0.dp, 24.dp, 8.dp))
            } else {
                Panel(Modifier.padding(horizontal = 16.dp)) {
                    val pkgs = watch.toList().sorted()
                    pkgs.forEachIndexed { i, pkg ->
                        val label = remember(pkg) { Perms.label(ctx, pkg) }
                        val ids = links[pkg].orEmpty()
                        val accText = when {
                            ids.isEmpty() -> "No account"
                            ids.size == 1 -> accs.firstOrNull { it.id in ids }?.name ?: "1 account"
                            else -> "${ids.size} accounts"
                        }
                        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(pkg, 42.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(label, color = L.text, fontSize = 15.sp, maxLines = 1)
                                Text(
                                    accText, color = L.muted, fontSize = 12.sp,
                                    modifier = Modifier.fillMaxWidth().clickable { editingPkg = pkg }.padding(vertical = 4.dp)
                                )
                            }
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).tactile {
                                    p.setWatched(pkg, false); MonitorController.sync(ctx)
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Close, "Remove $label", tint = L.muted, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (i < pkgs.lastIndex) Hairline(Modifier.padding(start = 72.dp))
                    }
                }
            }
        }
        if (suggested.isNotEmpty()) {
            item { Cap("Found on your phone", Modifier.padding(24.dp, 20.dp, 24.dp, 8.dp), color = L.text) }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    suggested.forEach { (label, pkg) ->
                        Column(
                            Modifier.width(92.dp).clip(RoundedCornerShape(18.dp)).clickable {
                                p.setRemindersEnabled(true)
                                p.setWatched(pkg, true); MonitorController.sync(ctx)
                            }.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AppIcon(pkg, 52.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(label, color = L.text, fontSize = 12.sp, maxLines = 1)
                            Cap("+ Add", color = L.muted)
                        }
                    }
                }
            }
        }
        item { Box(Modifier.padding(24.dp)) { MonoButton("Browse all apps", { browse = true }, filled = false) } }
    }

    if (browse) {
        var q by remember { mutableStateOf("") }
        val shown = installed.filter { q.isBlank() || it.first.contains(q, true) }
        ModalBottomSheet(onDismissRequest = { browse = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false), containerColor = L.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(Modifier.padding(horizontal = 24.dp)) { Cap("Add an app", color = L.text); Spacer(Modifier.height(8.dp)); Field("Search", q, { q = it }, autoFocus = true) }
            LazyColumn(Modifier.heightIn(max = 520.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                lazyItems(shown, key = { it.second }) { (label, pkg) ->
                    val on = pkg in watch
                    Row(Modifier.fillMaxWidth().clickable {
                        if (!on) p.setRemindersEnabled(true)
                        p.setWatched(pkg, !on); MonitorController.sync(ctx)
                    }.padding(24.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, 38.dp); Spacer(Modifier.width(14.dp))
                        Text(label, color = L.text, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = L.accent, checkmarkColor = L.onAccent, uncheckedColor = L.muted))
                    }
                }
            }
        }
    }

    editingPkg?.let { pkg ->
        val label = remember(pkg) { Perms.label(ctx, pkg) }
        ModalBottomSheet(
            onDismissRequest = { editingPkg = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            containerColor = L.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                Cap("Accounts for $label", color = L.text)
                Text("Pick every account this app can pay from.", color = L.muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                if (accs.isEmpty()) Text("Add an account first.", color = L.muted, fontSize = 13.sp)
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    items(accs, key = { it.id }) { a ->
                        val on = links[pkg].orEmpty().contains(a.id)
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                p.toggleAppAccount(pkg, a.id)
                                MonitorController.sync(ctx)
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(a.name, color = L.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = L.accent, checkmarkColor = L.onAccent, uncheckedColor = L.muted))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                MonoButton("Done", { editingPkg = null }, filled = false)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun RowScope.ModeTile(
    title: String, sub: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.weight(1f).clip(shape)
            .background(if (selected) L.accent.copy(alpha = 0.12f) else L.surface)
            .border(1.dp, if (selected) L.accent else L.border, shape)
            .tactile(onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(if (selected) L.accent else L.text.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = if (selected) L.onAccent else L.text, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.weight(1f))
            if (selected) Icon(Icons.Rounded.Check, "Selected", tint = L.accent, modifier = Modifier.size(18.dp))
        }
        Text(title, color = L.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(sub, color = L.muted, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier.size(38.dp).clip(shape).border(1.dp, L.border, shape).background(L.surface).tactile(onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, color = L.text, fontSize = 18.sp) }
}

private fun cooldownLabel(sec: Int): String = when {
    sec < 60 -> "${sec}s"
    sec % 60 == 0 -> "${sec / 60}m"
    else -> "${sec / 60}m ${sec % 60}s"
}

@Composable
private fun StatusLink(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = L.muted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = L.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("›", color = L.muted, fontSize = 16.sp)
    }
}

@Composable
private fun HabitsPage(vm: MainViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    val hour by p.checkinHour.collectAsState()
    SubPage("Daily check-in", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CapInfo("Evening check-in", "One nudge if nothing is logged, or a prompt is waiting. Includes one-tap “No spending today”.", color = L.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Off" to -1, "8 PM" to 20, "9 PM" to 21, "10 PM" to 22).forEach { (l, h) ->
                        Chip(l, hour == h) { p.setCheckin(h); CheckinScheduler.sync(ctx, force = true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoriesPage(vm: MainViewModel, onMsg: (String) -> Unit, onBack: () -> Unit) {
    val cats by vm.categories.collectAsState()
    var order by remember(cats) { mutableStateOf(cats) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Category?>(null) }
    var iconFor by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    fun move(c: Category, steps: Int) {
        val peers = order.filter { it.kind == c.kind }
        val from = peers.indexOfFirst { it.name == c.name }
        if (from < 0 || peers.size < 2) return
        val to = (from + steps).coerceIn(0, peers.lastIndex)
        if (from == to) return
        val moved = peers.toMutableList().also { it.add(to, it.removeAt(from)) }
        var p = 0
        order = order.map { if (it.kind == c.kind) moved[p++] else it }
        vm.reorderHeads(c.kind, moved.map { it.name }) { msg -> onMsg(msg); order = cats }
    }

    SubPage("Expense & income heads", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MonoButton("+ New head", { creating = true })
                MonoButton("Restore predefined heads", { vm.restoreDefaultHeads() }, filled = false)
                Text(
                    "Drag ≡ to reorder, or rename, change the icon, hide or delete a head. Hidden heads stay in old entries but leave the pickers. Deleting never changes past transactions.",
                    color = L.muted, fontSize = 12.sp, lineHeight = 17.sp
                )
            }
            Hairline()
        }
        items(order, key = { it.kind + "/" + it.name }) { c ->
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(32.dp, 52.dp).clip(RoundedCornerShape(10.dp)).background(L.surface)
                            .pointerInput(c.name, c.kind, order) {
                                var total = 0f
                                detectDragGestures(
                                    onDragEnd = {
                                        val steps = (total / 64.dp.toPx()).roundToInt()
                                        total = 0f
                                        if (steps != 0) move(c, steps)
                                    },
                                    onDragCancel = { total = 0f }
                                ) { change, drag ->
                                    change.consume()
                                    total += drag.y
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) { Cap("≡", color = L.muted) }
                    Spacer(Modifier.width(6.dp))
                    HeadTile(c.name, 38.dp, stored = c.icon.ifEmpty { null }, kind = c.kind)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, color = if (c.hidden) L.muted else L.text, fontSize = 15.sp, maxLines = 1)
                        Cap(if (c.hidden) "${c.kind} · hidden" else c.kind, color = L.muted)
                    }
                    Box(Modifier.size(40.dp).clip(CircleShape).background(L.surface).tactile { renaming = c },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Edit, "Rename head", tint = L.muted, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(2.dp))
                    Box(Modifier.size(40.dp).clip(CircleShape).background(L.surface).tactile { iconFor = c },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Star, "Change icon", tint = L.muted, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(2.dp))
                    Box(Modifier.size(40.dp).clip(CircleShape).background(L.surface)
                        .tactile { vm.setHeadHidden(c, !c.hidden, onMsg) }, contentAlignment = Alignment.Center) {
                        Icon(if (c.hidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = if (c.hidden) "Show head" else "Hide head",
                            tint = L.muted, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(2.dp))
                    Box(Modifier.size(40.dp).clip(CircleShape).background(L.surface).tactile { deleting = c },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Delete, "Delete head", tint = L.red, modifier = Modifier.size(17.dp))
                    }
                }
                Hairline(Modifier.padding(start = 52.dp))
            }
        }
    }
    if (creating) NewHeadDialog(
        "EXPENSE", { n, k, ic -> vm.addHead(n, k, ic, { creating = false }, { onMsg(it) }) }, { creating = false }
    )
    renaming?.let { c ->
        RenameHeadDialog(
            initial = c.name,
            onSave = { name -> vm.renameHead(c, name, { renaming = null }, { onMsg(it) }) },
            onDismiss = { renaming = null }
        )
    }
    iconFor?.let { c ->
        HeadIconDialog(
            c = c,
            onPick = { key -> vm.setHeadIcon(c, key, onMsg); iconFor = null },
            onDismiss = { iconFor = null }
        )
    }
    deleting?.let { c ->
        AppSheet(onDismiss = { deleting = null }, heightFraction = 0.48f) {
            SheetHeader("Delete “${c.name}”?", "Past entries stay untouched", { deleting = null })
            SheetSection("What happens", "Past transactions stay untouched.") {
                Text("Its budget, daily target and bill history are removed, along with its icon, order and hidden state.",
                    color = L.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", { deleting = null }, Modifier.weight(1f), filled = false)
                MonoButton("Delete", { vm.deleteCategory(c.name, c.kind); deleting = null }, Modifier.weight(1f), danger = true)
            }
        }
    }
}

@Composable
private fun RenameHeadDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    AppSheet(onDismiss = onDismiss, heightFraction = 0.44f) {
        SheetHeader("Rename head", "Existing entries keep their history", onDismiss)
        SheetSection("Name", "Keep it short and recognisable.") {
            Field("Name", name, { name = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton("Cancel", onDismiss, Modifier.weight(1f), filled = false)
            MonoButton("Save", { if (name.isNotBlank()) onSave(name.trim()) }, Modifier.weight(1f), enabled = name.isNotBlank())
        }
    }
}

@Composable
private fun HeadIconDialog(c: Category, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var icon by remember(c.name, c.icon) { mutableStateOf(c.icon.ifEmpty { guessIconKey(c.name) }) }
    val shape = RoundedCornerShape(12.dp)
    AppSheet(onDismiss = onDismiss, heightFraction = 0.62f) {
        SheetHeader("Icon · ${c.name}", "Pick a mark that is easy to spot", onDismiss)
        SheetSection("Icons", "The current choice is outlined.") {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                HEAD_ICON_KEYS.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (k, vector) ->
                            Box(
                                Modifier.size(44.dp).clip(shape)
                                    .border(if (k == icon) 2.dp else 1.dp, if (k == icon) L.text else L.border, shape)
                                    .tactile { icon = k },
                                contentAlignment = Alignment.Center
                            ) { Icon(vector, null, tint = L.text, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoButton("Cancel", onDismiss, Modifier.weight(1f), filled = false)
            MonoButton("Save", { onPick(icon) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun EntryFormPage(vm: MainViewModel, onBack: () -> Unit) {
    val layouts by vm.prefs.entryLayouts.collectAsState()
    var type by rememberSaveable { mutableStateOf("EXPENSE") }
    val layout = layouts[type] ?: EntryForm.defaultFor(type)
    val divider = EntryForm.dividerIndex(layout)
    // One divider row sits between the fields that stay out and the fields tucked away.
    val dividerRow = "__DIVIDER__"
    val rows = ArrayList<String>()
    layout.order.forEachIndexed { i, key ->
        if (i == divider) rows.add(dividerRow)
        rows.add(key)
    }
    if (divider >= layout.order.size) rows.add(dividerRow)
    SubPage("Entry form layout", onBack) {
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EntryTypeSwitch(selected = type, onSelect = { type = it }, modifier = Modifier.fillMaxWidth())
                CapInfo(
                    "Your ${type.lowercase()} sheet",
                    "Drag ≡ to reorder. Drag the divider, or use − and +, to choose what stays on the main sheet; everything below it opens under “More details”. The eye hides a field. Amount always stays visible.",
                    color = L.text
                )
                MonoButton("Reset this view", { vm.prefs.resetEntryLayout(type) }, filled = false)
            }
            Hairline()
        }
        items(rows, key = { "$type-$it" }) { key ->
            if (key == dividerRow) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                        .pointerInput(type, divider) {
                            var total = 0f
                            detectDragGestures(
                                onDragEnd = {
                                    val steps = (total / 58.dp.toPx()).roundToInt()
                                    total = 0f
                                    if (steps != 0) vm.prefs.setEntryLayout(type, EntryForm.setDivider(layout, divider + steps))
                                },
                                onDragCancel = { total = 0f }
                            ) { change, drag -> change.consume(); total += drag.y }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).tactile {
                            vm.prefs.setEntryLayout(type, EntryForm.setDivider(layout, divider - 1))
                        },
                        contentAlignment = Alignment.Center
                    ) { Text("−", color = L.accent, fontSize = 20.sp) }
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f).height(1.dp).background(L.accent.copy(alpha = 0.5f)))
                    Spacer(Modifier.width(6.dp))
                    Cap("More details", color = L.accent)
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f).height(1.dp).background(L.accent.copy(alpha = 0.5f)))
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).tactile {
                            vm.prefs.setEntryLayout(type, EntryForm.setDivider(layout, divider + 1))
                        },
                        contentAlignment = Alignment.Center
                    ) { Text("+", color = L.accent, fontSize = 20.sp) }
                }
            } else {
                val hidden = EntryForm.placement(layout, key) == EntryPlacement.HIDE
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp, 52.dp).clip(RoundedCornerShape(10.dp)).background(L.surface)
                            .pointerInput(key, layout.order) {
                                var total = 0f
                                detectDragGestures(
                                    onDragEnd = {
                                        val steps = (total / 58.dp.toPx()).roundToInt()
                                        total = 0f
                                        if (steps != 0) vm.prefs.setEntryLayout(type, EntryForm.move(layout, key, steps))
                                    },
                                    onDragCancel = { total = 0f }
                                ) { change, drag -> change.consume(); total += drag.y }
                            },
                        contentAlignment = Alignment.Center
                    ) { Cap("≡", color = L.muted) }
                    Spacer(Modifier.width(8.dp))
                    Text(EntryForm.label(key), color = if (hidden) L.muted else L.text,
                        fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    if (key == EntryForm.AMOUNT) Cap("Always", color = L.accent)
                    else Icon(
                        if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (hidden) "Show ${EntryForm.label(key)}" else "Hide ${EntryForm.label(key)}",
                        tint = if (hidden) L.muted else L.accent,
                        modifier = Modifier.size(40.dp).clip(CircleShape)
                            .tactile { vm.prefs.setEntryLayout(type, EntryForm.toggleHide(layout, key)) }
                            .padding(10.dp)
                    )
                }
                Hairline(Modifier.padding(start = 62.dp))
            }
        }
    }
}

@Composable
private fun RecurringPage(vm: MainViewModel, onConfirm: (String, () -> Unit) -> Unit, onBack: () -> Unit) {
    val recs by vm.recurring.collectAsState()
    val allAccs by vm.orderedAccounts.collectAsState()
    val accs = remember(allAccs) { allAccs.filter { !it.archived } }
    val names = remember(accs) { accs.associate { it.id to it.name } }
    var pausing by remember { mutableStateOf<Recurring?>(null) }
    var resuming by remember { mutableStateOf<Recurring?>(null) }
    var confirmingDelete by remember { mutableStateOf<Recurring?>(null) }
    SubPage("Repeating transactions", onBack) {
        if (recs.isEmpty()) item {
            Text("Nothing repeating. When adding a transaction, open “More details” → Repeat.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp))
        }
        items(recs, key = { "r${it.id}" }) { r ->
            val paused = r.pausedUntil > today()
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.merchant.ifBlank { r.category }, color = L.text, fontSize = 15.sp)
                        Num(
                            "${inr(r.amount)} · ${r.freq.lowercase()} · ${names[r.accountId] ?: "?"} · next ${dayLabel(r.nextDue)}" +
                                if (paused) " · paused until ${shortDate(r.pausedUntil)}" else "",
                            size = 12.sp, color = if (paused) L.accent else L.muted
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .tactile { if (paused) resuming = r else pausing = r },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (paused) "Resume repeat" else "Pause repeat",
                            tint = if (paused) L.accent else L.muted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .tactile {
                                if (vm.prefs.lockEnabled.value) onConfirm("Delete repeating transaction") { vm.deleteRecurring(r.id) }
                                else confirmingDelete = r
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Stop repeat", tint = L.red,
                            modifier = Modifier.size(18.dp))
                    }
                }
                Hairline()
            }
        }
    }
    pausing?.let { r ->
        var days by remember(r.id) { mutableStateOf("30") }
        val custom = days.toLongOrNull()?.takeIf { it in 1..3650 }
        val now = LocalDate.now()
        AppSheet(onDismiss = { pausing = null }, heightFraction = 0.56f) {
            SheetHeader("Pause ${r.merchant.ifBlank { r.category }}", "Skipped dates never become entries", { pausing = null })
            SheetSection("Quick pause", "Pick a ready-made pause or set your own.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoButton("Rest of month", { vm.pauseRecurring(r.id, RecurringMath.restOfMonth(now)) { pausing = null } },
                        Modifier.weight(1f), filled = false)
                    MonoButton("One month", { vm.pauseRecurring(r.id, RecurringMath.monthsFrom(now, 1)) { pausing = null } },
                        Modifier.weight(1f), filled = false)
                }
                Field("Or pause for days", days, { days = it.filter { c -> c.isDigit() }.take(4) },
                    kb = KeyboardType.Number)
                Text(
                    custom?.let { "Resumes ${dayLabel(dayMillis(now.plusDays(it)))}" }
                        ?: "Enter 1–3650 days.",
                    color = L.muted, fontSize = 12.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", { pausing = null }, Modifier.weight(1f), filled = false)
                MonoButton("Pause", {
                    if (custom != null) vm.pauseRecurring(r.id, dayMillis(now.plusDays(custom))) { pausing = null }
                }, Modifier.weight(1f), enabled = custom != null)
            }
        }
    }
    resuming?.let { r ->
        var choice by remember(r.id) { mutableIntStateOf(0) }
        var custom by remember(r.id) { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
        val customDate = runCatching { LocalDate.parse(custom) }.getOrNull()
        val chosenDue = when (choice) {
            0 -> today()
            1 -> r.nextDue
            else -> customDate?.let { dayMillis(it) }
        }
        AppSheet(onDismiss = { resuming = null }, heightFraction = 0.58f) {
            SheetHeader("Resume ${r.merchant.ifBlank { r.category }}", "Choose the next due date", { resuming = null })
            SheetSection("Next date", "Only the next prompt moves; the repeat rule stays.") {
                listOf(
                    0 to "Today",
                    1 to "Original next date (${shortDate(r.nextDue)})",
                    2 to "Custom date"
                ).forEach { (index, label) ->
                    Row(Modifier.fillMaxWidth().clickable { choice = index },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = choice == index, onClick = { choice = index })
                        Text(label, color = L.text, fontSize = 14.sp)
                    }
                }
                if (choice == 2) {
                    Field("Date (YYYY-MM-DD)", custom,
                        { custom = it.filter { c -> c.isDigit() || c == '-' }.take(10) },
                        kb = KeyboardType.Text)
                    if (customDate == null) Text("Enter a valid date.", color = L.red, fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", { resuming = null }, Modifier.weight(1f), filled = false)
                MonoButton("Resume", {
                    if (chosenDue != null) vm.resumeRecurring(r.id, chosenDue) { resuming = null }
                }, Modifier.weight(1f), enabled = chosenDue != null)
            }
        }
    }
    confirmingDelete?.let { r ->
        SettingsConfirmDialog(
            SettingsConfirm(
                title = "Delete repeating transaction?",
                body = "This stops future repeats for ${r.merchant.ifBlank { r.category }}. Entries already in your ledger stay.",
                action = { vm.deleteRecurring(r.id) }
            )
        ) { confirmingDelete = null }
    }
}

@Composable
private fun DataPage(vm: MainViewModel, onMsg: (String) -> Unit, onConfirm: (String, () -> Unit) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    val auto by p.autoBackup.collectAsState()
    val folder by p.backupUri.collectAsState()
    val hasPass by p.hasBackupPassphrase.collectAsState()
    val last by p.lastBackup.collectAsState()
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreEncrypted by remember { mutableStateOf(false) }
    var restorePass by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var previewError by remember { mutableStateOf("") }
    var confirmingImport by remember { mutableStateOf(false) }
    var showPassDialog by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u -> if (u != null) vm.exportCsv(u, onMsg) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.importCsv(u, onMsg) }
    val startImport = {
        importer.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream"))
    }
    val restorer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) restoreUri = u }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) {
            ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            p.setBackupUri(u.toString()); BackupScheduler.sync(ctx); onMsg("Backup folder set")
        }
    }
    LaunchedEffect(restoreUri) {
        restoreEncrypted = restoreUri?.let { vm.isBackupEncrypted(it) } ?: false
        restorePass = ""
    }
    LaunchedEffect(restoreUri, restorePass, restoreEncrypted) {
        val u = restoreUri
        if (u == null) {
            preview = null; previewError = ""
        } else {
            val r = runCatching { vm.previewBackup(u, restorePass.takeIf { restoreEncrypted }) }
            preview = r.getOrNull()
            previewError = r.exceptionOrNull()?.message ?: ""
        }
    }
    val lastText = if (last == 0L) "Never" else Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH))

    SubPage("Backup & restore", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CapInfo("Encrypted backup", "AES-256-GCM with your passphrase before writing to your folder, so synced copies stay private.", color = L.text)
                Text(if (folder.isBlank()) "Folder: not set" else "Folder: set · last backup $lastText", color = L.text, fontSize = 13.sp)
                Text(if (hasPass) "Encryption passphrase: set" else "Encryption passphrase: not set (required)", color = if (hasPass) L.green else L.red, fontSize = 12.sp)
                CapInfo("Passphrase protection", "Stored in Android Keystore on this device so automatic daily backups can run in the background. App Lock still asks before you change it.", color = L.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoButton(if (hasPass) "Change passphrase" else "Set passphrase", {
                        onConfirm("Manage backup passphrase") { showPassDialog = true }
                    }, filled = !hasPass)
                    MonoButton(if (folder.isBlank()) "Choose folder" else "Change folder", {
                        onConfirm("Change backup folder") { tree.launch(null) }
                    }, filled = false)
                }
                MonoButton("Back up now", { vm.backupNow(onMsg) })
                SwitchRow("Automatic daily backup", auto) { enable ->
                    if (enable && !hasPass) {
                        onMsg("Set a backup passphrase first")
                    } else {
                        p.setAutoBackup(enable); BackupScheduler.sync(ctx)
                    }
                }
                MonoButton("Restore from backup file", {
                    onConfirm("Restore backup") { restorer.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                }, filled = false)
            }
            Hairline()
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CapInfo("Spreadsheet (CSV)", "Files go through Android’s picker. No storage permission, no network.", color = L.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoButton("Export CSV", { onConfirm("Export transactions to CSV") { export.launch("arthak-${LocalDate.now()}.csv") } })
                    MonoButton("Import CSV", {
                        if (vm.prefs.lockEnabled.value) onConfirm("Import transactions from CSV") { startImport() }
                        else confirmingImport = true
                    }, filled = false)
                }
            }
        }
    }
    if (showPassDialog) {
        var pass1 by remember { mutableStateOf("") }
        var pass2 by remember { mutableStateOf("") }
        var err by remember { mutableStateOf("") }
        AppSheet(onDismiss = { showPassDialog = false }, heightFraction = 0.52f) {
            SheetHeader("Backup passphrase", "At least 8 characters, kept only on this phone", { showPassDialog = false })
            SheetSection("Passphrase", "You need it to restore on another phone.") {
                Field("Passphrase", pass1, { pass1 = it; err = "" }, secret = true)
                Field("Confirm passphrase", pass2, { pass2 = it; err = "" }, secret = true)
                if (hasPass) {
                    Text(
                        "Only new backups use this passphrase. Files already in your folder stay locked with the old one.",
                        color = L.red, fontSize = 11.sp, lineHeight = 16.sp
                    )
                }
                if (err.isNotEmpty()) Text(err, color = L.red, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", { showPassDialog = false }, Modifier.weight(1f), filled = false)
                MonoButton("Save", {
                    when {
                        pass1.trim().length < 8 -> err = "Use at least 8 characters."
                        pass1 != pass2 -> err = "Passphrases do not match."
                        else -> {
                            val ok = p.setBackupPassphrase(pass1)
                            BackupScheduler.sync(ctx)
                            onMsg(if (ok) "Backup passphrase saved" else "Could not save passphrase")
                            showPassDialog = false
                        }
                    }
                }, Modifier.weight(1f))
            }
        }
    }
    restoreUri?.let { u ->
        var confirmText by remember { mutableStateOf("") }
        val ready = confirmText.trim() == "RESTORE" && preview != null && (!restoreEncrypted || restorePass.isNotBlank())
        val previewText = preview?.let { b ->
            val whenText = if (b.exportedAt == 0L) "unknown date" else
                Instant.ofEpochMilli(b.exportedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH))
            "Exported $whenText · ${b.accounts} accounts · ${b.transactions} transactions · ${b.persons} people\n" +
                "${b.heads} heads · ${b.budgets} budgets · ${b.recurring} repeats · ${b.pending} prompts · ${b.dayMarks} day marks\n" +
                "${b.deleted} in recycle bin · ${b.history} history entries · ${b.groups} occasions · ${b.trips} events"
        } ?: if (previewError.isNotBlank()) "Backup check failed: $previewError" else "Checking backup…"
        AppSheet(onDismiss = { restoreUri = null }) {
            SheetHeader("Restore backup?", "Checked first, with a private recovery copy", { restoreUri = null })
            SheetSection("Backup preview", "This replaces current data. The restore is cancelled if the recovery copy fails.") {
                Text(previewText, color = if (preview != null) L.text else L.red, fontSize = 12.sp, lineHeight = 18.sp)
                if (preview != null && !restoreEncrypted) {
                    Text("This file is not encrypted. Only restore a backup you trust.", color = L.red, fontSize = 12.sp)
                }
                if (restoreEncrypted) Field("Backup passphrase", restorePass, { restorePass = it }, secret = true)
                Field("Type RESTORE to confirm", confirmText, { confirmText = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonoButton("Cancel", { restoreUri = null }, Modifier.weight(1f), filled = false)
                MonoButton("Restore", {
                    vm.restoreBackup(u, restorePass.takeIf { restoreEncrypted }, onMsg); restoreUri = null
                }, Modifier.weight(1f), enabled = ready, danger = true)
            }
        }
    }
    if (confirmingImport) SettingsConfirmDialog(
        SettingsConfirm(
            title = "Import transactions from CSV?",
            body = "Choose a CSV file to add its transactions to your ledger. Rows that fail validation are skipped and reported with their line numbers.",
            confirmLabel = "Import", danger = false, action = startImport
        )
    ) { confirmingImport = false }
}

@Composable
private fun RecycleBinPage(
    vm: MainViewModel, onMsg: (String) -> Unit,
    onConfirm: (String, () -> Unit) -> Unit, onBack: () -> Unit
) {
    val deleted by vm.deletedTxns.collectAsState()
    var pendingConfirm by remember { mutableStateOf<SettingsConfirm?>(null) }
    fun confirmOrAsk(title: String, body: String, action: () -> Unit) {
        if (vm.prefs.lockEnabled.value) onConfirm(title) { action() }
        else pendingConfirm = SettingsConfirm(title, body, action = action)
    }
    SubPage("Recycle bin", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CapInfo("Deleted transactions", "Swiped or account-removed entries stay here for 30 days, then clear automatically on this phone.",
                        Modifier.weight(1f), color = L.text)
                    if (deleted.isNotEmpty()) Cap("Delete all forever",
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                            confirmOrAsk(
                                "Delete everything in the recycle bin?",
                                "Every transaction in the recycle bin will be permanently removed. This cannot be undone."
                            ) {
                                vm.deleteAllDeletedForever { n -> onMsg("$n deleted forever") }
                            }
                        }.padding(horizontal = 10.dp, vertical = 12.dp), color = L.red)
                }
            }
            Hairline()
        }
        if (deleted.isEmpty()) item {
            Text("Nothing in the bin.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp))
        }
        items(deleted, key = { "d${it.id}" }) { d ->
            val isSplit = splitGroupId(d.items) != 0L
            Column {
                Row(Modifier.fillMaxWidth().padding(24.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.merchant.ifBlank { d.note }.ifBlank { d.category }, color = L.text, fontSize = 15.sp, maxLines = 1)
                        Num("${dayLabel(d.date)} · ${inrS(d.amount)} · ${d.type}${if (isSplit) " · split" else ""}",
                            size = 12.sp, color = L.muted)
                    }
                    Cap(if (isSplit) "Restore split" else "Restore",
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                            onConfirm(if (isSplit) "Restore split" else "Restore transaction") {
                                vm.restoreDeleted(d) { restored ->
                                    onMsg(
                                        when {
                                            restored == 0 -> "Already saved as one entry · old rows removed"
                                            isSplit -> "Split restored"
                                            else -> "Transaction restored"
                                        }
                                    )
                                }
                            }
                        }.padding(horizontal = 8.dp, vertical = 12.dp), color = L.green)
                    Cap(if (isSplit) "Delete split" else "Delete",
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                            val title = if (isSplit) "Delete split forever" else "Delete forever"
                            val body = if (isSplit) "Every row in this split will be permanently removed. This cannot be undone."
                            else "This transaction will be permanently removed. This cannot be undone."
                            confirmOrAsk(title, body) {
                                vm.deleteDeletedForever(d.id)
                                onMsg(if (isSplit) "Split deleted forever" else "Deleted forever")
                            }
                        }.padding(horizontal = 8.dp, vertical = 12.dp), color = L.red)
                }
                Hairline(Modifier.padding(start = 24.dp))
            }
        }
    }
    pendingConfirm?.let { req -> SettingsConfirmDialog(req) { pendingConfirm = null } }
}

private fun historyLabel(h: ChangeHistory): String = when (h.entity) {
    "TXN" -> when (h.action) {
        "EDIT" -> "Transaction edited"
        "DELETE" -> "Transaction deleted"
        "RESTORE" -> "Transaction restored"
        "DELETE_FOREVER" -> "Deleted forever"
        "RECYCLE_PRUNED" -> "Recycle bin cleaned"
        "MERGED_CLEARED" -> "Old split rows merged"
        "PERSON_DETACH" -> "Person link removed"
        else -> "Transaction changed"
    }
    "ACCOUNT" -> when (h.action) {
        "BALANCE_ADJUST" -> "Balance adjusted"
        CardSignRepair.ACTION_REPAIRED -> "Card balance sign repaired"
        else -> "Account archived"
    }
    "HEAD" -> when (h.action) {
        "BUDGET" -> "Head budget changed"
        "DAILY_TARGET" -> "Daily target changed"
        "SETTLE" -> "Bill marked settled"
        "REOPEN" -> "Bill reopened"
        else -> "Head renamed"
    }
    "PERSON" -> when (h.action) { "CREATE" -> "Person added"; "DELETE" -> "Person removed"; else -> "Person edited" }
    "GROUP" -> if (h.action == "CREATE") "Occasion added" else "Occasion removed"
    "GROUP_DEBT" -> "Shared expense settled"
    "TRIP" -> when (h.action) { "CREATE" -> "Event added"; "EDIT" -> "Event edited"; "ARCHIVE" -> "Event archived"; "RESTORE" -> "Event restored"; "DELETE" -> "Event removed"; else -> "Event expense" }
    "TRIP_DEBT" -> if (h.action == "PARTIAL") "Event expense part-paid" else "Event expense settled"
    else -> h.action.replace("_", " ")
}

private fun historySummary(h: ChangeHistory): String {
    val o = runCatching { JSONObject(h.payload) }.getOrNull() ?: return h.payload.take(140)
    fun text(key: String) = o.optString(key, "").takeIf { it.isNotBlank() && it != "null" }
    fun money(key: String) = o.optDouble(key, Double.NaN).takeIf { it.isFinite() }?.let { inr(it) }
    var name: String? = null
    for (key in listOf("merchant", "name", "title", "category", "head")) {
        val found = text(key)
        if (found != null) { name = found; break }
    }
    val amount = money("amount") ?: money("paid")
    return when {
        h.entity == "ACCOUNT" && h.action == "BALANCE_ADJUST" ->
            "From ${money("from") ?: "?"} to ${money("to") ?: "?"}"
        h.entity == "ACCOUNT" && h.action == CardSignRepair.ACTION_REPAIRED ->
            "Corrected ${money("from") ?: "?"} to ${money("to") ?: "?"}"
        h.entity == "HEAD" && h.action == "RENAME" -> "From ${text("from") ?: "?"} to ${text("to") ?: "?"}"
        h.entity == "GROUP" -> listOfNotNull(name, amount?.let { "Total $it" }).joinToString(" · ")
        h.entity == "PERSON" -> name ?: ""
        h.entity == "TRIP" -> listOfNotNull(name, amount?.let { "Expense $it" }).joinToString(" · ")
        h.entity.startsWith("TRIP_DEBT") || h.entity.startsWith("GROUP_DEBT") ->
            amount?.let { "Amount $it" } ?: ""
        amount != null -> listOfNotNull(name, amount, text("category")?.let { "under $it" }).joinToString(" · ")
        name != null -> name
        h.payload.isBlank() -> "No saved details"
        else -> h.payload.take(140)
    }
}

@Composable
private fun ChangeHistoryPage(vm: MainViewModel, onBack: () -> Unit) {
    val history by vm.changeHistory.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val filtered = remember(history, filter) {
        when (filter) {
            1 -> history.filter { it.entity == "TXN" }
            2 -> history.filter { it.entity == "PERSON" || it.entity.startsWith("GROUP") || it.entity.startsWith("TRIP") }
            else -> history
        }
    }
    val groups = remember(filtered) {
        filtered.groupBy { startOfDay(it.changedAt) }.toList().sortedByDescending { it.first }
    }
    SubPage("Change history", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CapInfo("Recent local changes", "Edits, deletions and restores with their earlier values. The log stays on this phone.", color = L.text)
                SegmentedChoice(
                    labels = listOf("All", "Entries", "People & events"),
                    selected = filter,
                    onSelect = { filter = it }
                )
            }
            Hairline()
        }
        if (filtered.isEmpty()) item {
            Text("No changes recorded yet.", color = L.muted, fontSize = 13.sp, modifier = Modifier.padding(24.dp))
        }
        groups.forEach { (day, list) ->
            item(key = "hd$day") {
                Cap(dayLabel(day), Modifier.padding(24.dp, 14.dp, 24.dp, 6.dp), color = L.text)
            }
            items(list, key = { "h${it.id}" }) { h ->
                val whenText = Instant.ofEpochMilli(h.changedAt).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
                Row(Modifier.fillMaxWidth().padding(24.dp, 8.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(L.accent).padding(top = 5.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(historyLabel(h), color = L.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        val detail = historySummary(h)
                        if (detail.isNotBlank()) Text("Earlier: $detail", color = L.muted, fontSize = 12.sp, maxLines = 2)
                        Text(whenText, color = L.muted, fontSize = 11.sp)
                    }
                }
                Hairline(Modifier.padding(start = 24.dp))
            }
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Num("$n.", size = 14.sp, color = L.muted, modifier = Modifier.width(24.dp))
        Text(text, color = L.text, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun HelpPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    SubPage("Install & permissions", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CapInfo("Restricted usage access", "Android blocks sensitive permissions for sideloaded apps. Unlock once, then allow access.", color = L.text)
                Step(1, "Tap “Open App info” below.")
                Step(2, "Tap the ⋮ menu at the top-right — shown in the preview here.")
                AppInfoMenuGuide(onOpen = { openAppInfo(ctx) })
                Step(3, "Choose “Allow restricted settings” and confirm with your PIN or fingerprint.")
                Step(4, "Come back and tap “Open usage access”, then switch Arthak on.")
                InfoTip("If ⋮ has no option, tap the usage-access toggle once to reveal the block message, then revisit App info.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoButton("Open App info", { openAppInfo(ctx) })
                    MonoButton("Open usage access", { openUsageAccess(ctx) }, filled = false)
                }
                Spacer(Modifier.height(16.dp))
                CapInfo("Play Protect", "This build has no notification-reading code. Its only internet use is signed updates from your GitHub repo, which you can switch off.", color = L.text)
                Step(1, "Install from your file manager (or adb), not directly from a browser or chat app.")
                Step(2, "If asked, tap “Scan app” / “Send for security check”. Once Google has seen the app, the prompt stops.")
                Step(3, "Keep installing updates signed with the same key, so the app stays recognised.")
                InfoTip("Don’t turn Play Protect off permanently. Review each prompt and only proceed for an app you built yourself.")
                Spacer(Modifier.height(16.dp))
                CapInfo(
                    "Home-screen shortcuts",
                    "Long-press the Arthak icon for Add expense / income, then drag one to your home screen. Nothing sits in the notification shade.",
                    color = L.text
                )
            }
        }
    }
}

@Composable
private fun AboutPage(onBack: () -> Unit) {
    SubPage("About", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BrandMark(64.dp)
                Text("Arthak", color = L.text, fontSize = 22.sp)
                Text(
                    "A private, offline ledger for expenses, splits and budgets. No account, cloud, ads or analytics.",
                    color = L.muted, fontSize = 13.sp, lineHeight = 18.sp
                )
                Text(
                    "Payment prompts use app-open metadata only; you type every amount.",
                    color = L.muted, fontSize = 13.sp, lineHeight = 18.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Num("Version ${BuildConfig.VERSION_NAME}" + if (BuildConfig.AUTOFILL) " · auto-fill build" else "", size = 13.sp, color = L.muted)
                    InfoTip("Internet is used only for optional app updates. Entries, backups and reminders stay on this phone.")
                }
            }
        }
    }
}

@Composable
private fun UpdatesPage(
    vm: MainViewModel, onMsg: (String) -> Unit,
    onConfirm: (String, () -> Unit) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val p = vm.prefs
    val st by Updater.state.collectAsState()
    val auto by p.updateCheck.collectAsState()
    val channel by p.updateChannel.collectAsState()
    var askDeveloper by remember { mutableStateOf(false) }
    fun applyChannel(target: String) {
        p.setUpdateChannel(target)
        p.setLatestTag("")   // never keep a subtitle from the other channel
        UpdateScheduler.sync(ctx)
        Updater.check(ctx, manual = true)
    }
    LaunchedEffect(Unit) {
        if (auto) Updater.check(ctx, manual = false)
        else { p.setLatestTag(""); Updater.state.value = UpdState.Idle }
    }
    SubPage("App updates", onBack) {
        item {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Panel {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Cap("Installed", color = L.text)
                        Num("Version ${BuildConfig.VERSION_NAME}", size = 22.sp, weight = FontWeight.Light)
                        when (val s = st) {
                            is UpdState.Checking -> Text("Checking…", color = L.muted, fontSize = 13.sp)
                            is UpdState.UpToDate -> Text("You’re up to date.", color = L.green, fontSize = 13.sp)
                            is UpdState.Idle -> Text(if (auto) "Not checked yet." else "Automatic checks are off. Tap Check now.", color = L.muted, fontSize = 13.sp)
                            is UpdState.Available -> {
                                Text("${s.info.tag} is available", color = L.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                if (s.info.notes.isNotBlank()) Text(s.info.notes.trim().take(420), color = L.muted, fontSize = 12.sp, lineHeight = 18.sp)
                                MonoButton("Update now", { onConfirm("Install app update") { Updater.downloadAndInstall(ctx, s.info) } }, Modifier.fillMaxWidth())
                            }
                            is UpdState.Downloading -> {
                                Text("Downloading… ${s.pct}%", color = L.text, fontSize = 14.sp)
                                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(L.border)) {
                                    Box(Modifier.fillMaxWidth(s.pct / 100f).fillMaxHeight().background(L.text))
                                }
                            }
                            is UpdState.Installing -> Text("Installing… confirm if Android asks.", color = L.text, fontSize = 14.sp)
                            is UpdState.Error -> Text(s.msg, color = L.red, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                    }
                }
                MonoButton("Check now", { Updater.check(ctx, manual = true) }, filled = false)
                SwitchRow("Check for updates daily and tell me", auto) { enabled ->
                    p.setUpdateCheck(enabled)
                    UpdateScheduler.sync(ctx)
                    if (!enabled) { p.setLatestTag(""); Updater.state.value = UpdState.Idle }
                    else Updater.check(ctx, manual = true)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CapInfo(
                        "Update channel",
                        "Normal gets tested stable updates. Developer adds early access to new features at beta stage — the same app, with no extra or high-risk access.",
                        color = L.text
                    )
                    SegmentedChoice(
                        labels = listOf("Normal", "Developer"),
                        selected = if (channel == Version.CHANNEL_DEVELOPER) 1 else 0,
                        onSelect = {
                            val target = if (it == 0) Version.CHANNEL_NORMAL else Version.CHANNEL_DEVELOPER
                            when {
                                target == channel -> {}
                                target == Version.CHANNEL_DEVELOPER -> askDeveloper = true
                                else -> applyChannel(target)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(), fill = true
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Cap("Update source", color = L.text)
                        Num(Updater.repo().ifBlank { "Not configured" }, size = 14.sp, color = L.text)
                    }
                    InfoTip("Updates are pinned to this build’s GitHub repository. Every APK must match the package name and signing key, have a higher version code, and be confirmed by Android before installing.")
                }
            }
        }
    }

    if (askDeveloper) AlertDialog(
        onDismissRequest = { askDeveloper = false },
        containerColor = L.surface,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Try early-access builds?", color = L.text, fontSize = 18.sp) },
        text = {
            Text(
                "Developer builds are early-access betas of the same app. You see new features sooner, sometimes with rough edges. Nothing extra is turned on: same privacy, same permissions, no high-risk or technical setup. They do update more often and carry a higher version code, so going back to a normal build needs a fresh install. Back up first.",
                color = L.muted, fontSize = 14.sp, lineHeight = 20.sp
            )
        },
        confirmButton = {
            TextButton({
                askDeveloper = false
                applyChannel(Version.CHANNEL_DEVELOPER)
            }) { Text("Use Developer", color = L.accent) }
        },
        dismissButton = {
            TextButton({ askDeveloper = false }) { Text("Stay on Normal", color = L.text) }
        }
    )
}

@Composable
private fun SharePage(onBack: () -> Unit, onMsg: (String) -> Unit) {
    val ctx = LocalContext.current
    // Generated on the device from the fixed link: no network call, no third-party service.
    val qr = remember { runCatching { qrBitmap(ARTHAK_SHARE_URL, 720) }.getOrNull() }
    SubPage("Share Arthak", onBack) {
        item {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Scan to download", color = L.text, fontSize = 20.sp, fontWeight = FontWeight.Light)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Point a phone camera here. It opens the official Arthak download page.",
                    color = L.muted, fontSize = 12.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                val shape = RoundedCornerShape(20.dp)
                Box(
                    Modifier.size(236.dp).clip(shape).background(Color.White)
                        .border(1.dp, L.border, shape).padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qr != null) {
                        Image(
                            qr, "QR code for the Arthak download link",
                            Modifier.fillMaxSize(), contentScale = ContentScale.Fit
                        )
                    } else {
                        Text("QR could not be drawn on this device.", color = Color.Black, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonoButton("Share link", { shareArthak(ctx) }, Modifier.weight(1f))
                    MonoButton("Copy link", {
                        val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clip.setPrimaryClip(android.content.ClipData.newPlainText("Arthak link", ARTHAK_SHARE_URL))
                        onMsg("Link copied")
                    }, Modifier.weight(1f), filled = false)
                }
                Spacer(Modifier.height(12.dp))
                Text(ARTHAK_SHARE_URL, color = L.muted, fontSize = 11.sp, textAlign = TextAlign.Center)
            }
            Hairline()
        }
        item {
            Column(Modifier.padding(24.dp)) {
                CapInfo(
                    "Official build only",
                    "The APK always comes from this project's GitHub page and must match the package name and signing key. Arthak still needs no account or cloud after install.",
                    color = L.text
                )
            }
        }
    }
}

/** Black-and-white QR bitmap built locally with ZXing, kept small enough to cache in composition. */
private fun qrBitmap(content: String, size: Int): ImageBitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val row = y * size
        for (x in 0 until size) {
            pixels[row + x] = if (matrix[x, y]) Color.Black.toArgb() else Color.White.toArgb()
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
