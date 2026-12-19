package com.arthak.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val KNOWN_PAYMENT_PKGS = setOf(
    "com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm",
    "in.org.npci.upiapp", "in.amazon.mShop.android.shopping", "com.canarabank.mobility"
)
private val PAY_WORDS = listOf(
    "pay", "bank", "upi", "phonepe", "paytm", "slice", "canara", "sbi", "hdfc", "icici", "axis", "kotak",
    "cred", "bhim", "mobikwik", "freecharge", "jupiter", "groww", "zerodha", "imobile", "yono", "navi", "fi money"
)

@Suppress("DEPRECATION")
fun loadLaunchables(c: Context): List<Pair<String, String>> {
    val pm = c.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        .filter { it.second != c.packageName }
        .distinctBy { it.second }
        .sortedWith(compareByDescending<Pair<String, String>> { it.second in KNOWN_PAYMENT_PKGS }.thenBy { it.first.lowercase() })
}

fun looksLikePayment(label: String, pkg: String) =
    pkg in KNOWN_PAYMENT_PKGS || PAY_WORDS.any { label.contains(it, true) || pkg.contains(it, true) }

fun openAppInfo(c: Context) {
    c.openSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName)))
}

/**
 * Opens the closest usage-access page. Android's Settings app handles a package URI on the
 * usage-access action and lands on Arthak's own toggle; devices without that handler fall back
 * to the full list. The generic intent alone makes people hunt for the app in a long list.
 */
fun openUsageAccess(c: Context) {
    val perApp = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + c.packageName))
    if (runCatching { c.startActivity(perApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    c.openSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
}

/**
 * A compact mock of the system App info page. Android exposes no API to open the
 * "Allow restricted settings" menu directly, so show exactly where the three dots are.
 * Tapping the card reopens App info for a real attempt.
 */
@Composable
fun AppInfoMenuGuide(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(L.bg)
            .border(1.dp, L.border, shape)
            .clickable(onClick = onOpen).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandMark(20.dp)
            Spacer(Modifier.width(8.dp))
            Text("Arthak", color = L.text, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(L.accent.copy(alpha = 0.14f))
                    .border(1.5.dp, L.accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.MoreVert, "Three-dot menu",
                    tint = L.accent, modifier = Modifier.size(18.dp)
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Allow restricted settings", color = L.text, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text("in the ⋮ menu", color = L.accent, fontSize = 11.sp)
        }
        Text(
            "The three dots sit at the top-right of App info. Android only shows this menu for apps installed outside Play.",
            color = L.muted, fontSize = 11.sp, lineHeight = 16.sp
        )
    }
}

/** Shortest safe path: unlock once, then allow usage access. Returning is auto-detected. */
@Composable
fun UsageSetupSteps(usageOk: Boolean, onUnlock: () -> Unit, onUsage: () -> Unit) {
    if (usageOk) Cap("Usage access ready", color = L.green)
    else {
        MonoButton("1 · Open App info → ⋮", onUnlock)
        AppInfoMenuGuide(onUnlock)
        MonoButton("2 · Allow usage access", onUsage, filled = false)
        Text(
            "Android opens Arthak’s own toggle. Switch it on and come back — it is detected automatically.",
            color = L.muted, fontSize = 12.sp, lineHeight = 18.sp
        )
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(L.bg).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            BrandMark(72.dp)
            Cap("Arthak is locked", color = L.text)
            MonoButton("Unlock", onUnlock)
        }
    }
}

@Composable
fun Onboarding(vm: MainViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val allAccs by vm.orderedAccounts.collectAsState()
    val accs = remember(allAccs) { allAccs.filter { !it.archived } }
    val bal by vm.balances.collectAsState()
    val hour by vm.prefs.checkinHour.collectAsState()
    var wantReminders by rememberSaveable { mutableStateOf(true) }
    var reminderSeed by rememberSaveable { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val usageOk = remember(tick) { Perms.usage(ctx) }
    val notifOk = remember(tick) { Perms.notifications(ctx) }
    val noticeSeen by vm.prefs.monitorNoticeSeen.collectAsState()
    var showWatchNotice by rememberSaveable { mutableStateOf(false) }
    // Set when Continue opened the explainer, so closing it also moves the user forward.
    var advanceAfterNotice by rememberSaveable { mutableStateOf(false) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var deleteCandidate by remember { mutableStateOf<Account?>(null) }
    var suggested by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    LaunchedEffect(Unit) {
        suggested = withContext(Dispatchers.IO) { loadLaunchables(ctx).filter { looksLikePayment(it.first, it.second) }.take(8) }
    }
    val last = 3

    LaunchedEffect(wantReminders, suggested) {
        vm.prefs.setRemindersEnabled(wantReminders)
        // Seed the suggested apps once. Recomposition must not re-add an app the user removed.
        if (wantReminders && !reminderSeed && suggested.isNotEmpty()) {
            suggested.forEach { (_, pkg) -> vm.prefs.setWatched(pkg, true) }
            reminderSeed = true
        } else if (!wantReminders && reminderSeed) {
            suggested.forEach { (_, pkg) -> vm.prefs.setWatched(pkg, false) }
            reminderSeed = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(L.bg).statusBarsPadding().navigationBarsPadding().padding(28.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(last + 1) { i -> Box(Modifier.weight(1f).height(2.dp).background(if (i <= step) L.text else L.border)) }
            }
            Spacer(Modifier.height(36.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                AnimatedContent(step, label = "onboarding") { s ->
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (s) {
                            0 -> {
                                BrandMark(64.dp)
                                Text("Every rupee, tracked on your phone only.", color = L.text, fontSize = 28.sp, fontWeight = FontWeight.Light, lineHeight = 34.sp)
                                Text("No account, no cloud, no ads. Internet is used only for app updates.", color = L.muted, fontSize = 15.sp, lineHeight = 22.sp)
                                Hairline()
                                Cap("What Arthak is", color = L.text)
                                Text(
                                    "A private daily ledger for expenses, income, splits and budgets. Built for quick logging — not bank sync, auto-payments or cloud accounts.",
                                    color = L.text, fontSize = 14.sp, lineHeight = 20.sp
                                )
                                Hairline()
                                Cap("Quick walkthrough", color = L.text)
                                listOf(
                                    "Set your account balances — next step.",
                                    "Tap + to log expense, income or transfer.",
                                    "Budgets shows what is safe to spend today.",
                                    "Optional reminders ask after you pay; you type every amount.",
                                    "Reminders start on; you can opt out."
                                ).forEachIndexed { i, line ->
                                    Row(Modifier.padding(vertical = 3.dp)) {
                                        Num("${i + 1}.", size = 14.sp, color = L.muted, modifier = Modifier.width(24.dp))
                                        Text(line, color = L.text, fontSize = 14.sp, lineHeight = 20.sp)
                                    }
                                }
                            }
                            1 -> {
                                Cap("Step 2 · Accounts", color = L.text)
                                Text("Where does your money live?", color = L.text, fontSize = 24.sp, fontWeight = FontWeight.Light)
                                Text("Tap an account to set its balance. Add your bank, wallets and credit cards.", color = L.muted, fontSize = 14.sp)
                                Hairline()
                                accs.forEach { a ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { editing = a }.padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(a.name, color = L.text, fontSize = 15.sp)
                                        Num(inrS(bal[a.id] ?: 0.0))
                                    }
                                    Hairline()
                                }
                                MonoButton("+ Add account", { adding = true }, filled = false)
                            }
                            2 -> {
                                Cap("Step 3 · Payment reminders", color = L.text)
                                Text("We suggest keeping this on.", color = L.text, fontSize = 24.sp, fontWeight = FontWeight.Light)
                                Text("Arthak only sees which payment app you opened — never notification text, SMS, screens, contacts, balances or amounts. You type every detail yourself. Built as a hobby project: no account, cloud, ads or data selling.", color = L.muted, fontSize = 14.sp, lineHeight = 21.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Chip("Use reminders", wantReminders) {
                                        wantReminders = true
                                        if (!noticeSeen) { advanceAfterNotice = false; showWatchNotice = true }
                                    }
                                    Chip("No thanks", !wantReminders) { wantReminders = false }
                                }
                                if (wantReminders) {
                                    UsageSetupSteps(usageOk, { openAppInfo(ctx) }, { openUsageAccess(ctx) })
                                    if (Build.VERSION.SDK_INT >= 33 && !Perms.notificationPermission(ctx)) MonoButton("Allow notifications", {
                                        vm.prefs.setNotificationPrompted(true)
                                        notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }, filled = false)
                                    else if (!notifOk) MonoButton("Open notification settings", {
                                        ctx.openSafely(Perms.notificationSettings(ctx))
                                    }, filled = false)
                                    if (usageOk) Text("Detected payment apps added. Change them in Settings → Payment reminders.", color = L.muted, fontSize = 13.sp, lineHeight = 19.sp)
                                } else {
                                    Text("No problem — you can turn reminders on later in Settings.", color = L.muted, fontSize = 13.sp, lineHeight = 19.sp)
                                }
                            }
                            else -> {
                                Cap("Step 4 · Daily check-in", color = L.text)
                                Text("A nightly nudge keeps the habit.", color = L.text, fontSize = 24.sp, fontWeight = FontWeight.Light)
                                Text("If you haven’t logged anything, or a payment prompt is waiting, you’ll get one reminder, with a one-tap “No spending today”.", color = L.muted, fontSize = 14.sp, lineHeight = 21.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("Off" to -1, "8 PM" to 20, "9 PM" to 21, "10 PM" to 22).forEach { (l, h) ->
                                        Chip(l, hour == h) { vm.prefs.setCheckin(h) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) MonoButton("Back", { step-- }, filled = false) else Spacer(Modifier.width(1.dp))
                MonoButton(if (step == last) "Start tracking" else if (step == 2 && !wantReminders) "Continue without reminders" else "Continue", {
                    when {
                        step == last -> {
                            // Leaving onboarding without granting means the user skipped or
                            // denied it here; do not immediately ask again from the Shell.
                            if (wantReminders && !Perms.notificationPermission(ctx)) vm.prefs.setNotificationPrompted(true)
                            onDone()
                        }
                        step == 2 && wantReminders && !noticeSeen -> { advanceAfterNotice = true; showWatchNotice = true }
                        else -> step++
                    }
                })
            }
        }
        if (showWatchNotice) WatchNoticePage {
            showWatchNotice = false
            if (advanceAfterNotice) {
                advanceAfterNotice = false
                if (step < last) step++ else onDone()
            }
        }
    }

    if (adding) AccountDialog(null, { adding = false }, { saved, _, cycle -> vm.saveAccount(saved, cycle); adding = false }, {})
    editing?.let { a ->
        AccountDialog(a, { editing = null }, { saved, _, cycle -> vm.saveAccount(saved, cycle); editing = null }, { deleteCandidate = a; editing = null })
    }
    deleteCandidate?.let { a ->
        ConfirmDeleteAccountDialog(
            a,
            { vm.deleteAccount(a.id); deleteCandidate = null },
            { deleteCandidate = null }
        )
    }
}
