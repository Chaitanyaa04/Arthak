package com.arthak.app

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object Extras {
    const val TYPE = "x_type"
    const val ACCOUNT = "x_account"
    const val NOTIF_ID = "x_nid"
    const val NOTIF_TAG = "x_ntag"
    const val PKG = "x_pkg"
    const val PENDING = "x_pending"
    const val OPEN = "x_open"
    const val TOKEN = "x_token"
    const val ACTION_NO_SPEND = "com.arthak.app.NO_SPEND"
    /** Kept only so an old, already-posted notification still resolves to Ignore. */
    const val ACTION_WRONG = "com.arthak.app.WRONG_CALL"
    const val ACTION_IGNORE = "com.arthak.app.IGNORE"
    /** Swiping a prompt away hides only its notice; the stored row stays for later logging. */
    const val ACTION_DISMISS = "com.arthak.app.DISMISS_PROMPT"
}

/** Constant-time comparison for internal intent tokens and other app-local secrets. */
internal fun secretEquals(supplied: String?, expected: String): Boolean {
    if (supplied == null) return false
    return java.security.MessageDigest.isEqual(
        supplied.toByteArray(Charsets.UTF_8),
        expected.toByteArray(Charsets.UTF_8)
    )
}

/** Opens a system settings screen safely; some OEM/stripped ROMs omit these activities. */
fun Context.openSafely(intent: Intent): Boolean = openSafely(intent) {
    Toast.makeText(this, it, Toast.LENGTH_LONG).show()
}

/** Same fallback, with a custom error sink for flows that show their own status text. */
fun Context.openSafely(intent: Intent, onError: (String) -> Unit): Boolean {
    val target = if ((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) == 0)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent
    if (runCatching { startActivity(target) }.isSuccess) return true
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val recovered = runCatching { startActivity(fallback) }.isSuccess
    onError(if (recovered) "That setting is unavailable here; opened app details instead."
            else "That setting is unavailable on this device.")
    return recovered
}

/** Aligned with the 50,000-row export ceiling so a valid long-term backup can still be restored. */
private const val MAX_LOCAL_TEXT_BYTES = 64 * 1024 * 1024

/** Reads UTF-8 text from an InputStream with a strict byte cap to prevent OOM on oversized files/responses. */
fun readTextBounded(input: InputStream, maxBytes: Int = MAX_LOCAL_TEXT_BYTES): String {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) throw IllegalArgumentException("File exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB).")
        out.write(buf, 0, n)
    }
    return out.toString(Charsets.UTF_8.name())
}

/** Hardware/OS-backed AES-GCM wrapper for storing the backup passphrase without saving it in plaintext. */
private object LocalKeyWrap {
    private const val ALIAS = "arthak_backup_pass_wrap"
    private const val STORE = "AndroidKeyStore"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(STORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // The daily backup worker must decrypt the passphrase in the background, so the
                // wrapping key cannot require a per-use user authentication prompt. App Lock
                // still guards changing the passphrase in the UI. Keep this explicit.
                .setUserAuthenticationRequired(false)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): Pair<String, String> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) to Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    fun decrypt(ivB64: String, ctB64: String): String? = runCatching {
        val iv = Base64.decode(ivB64, Base64.NO_WRAP)
        val ct = Base64.decode(ctB64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()
}

/** Manual account order; ids not listed here (new accounts) stay at the end. */
fun List<Account>.inDisplayOrder(order: List<Long>): List<Account> {
    val byId = associateBy { it.id }
    return order.mapNotNull(byId::get) + filter { it.id !in order }
}

/** Sections inside Insights that can be reordered or hidden. Keys are stored in SharedPreferences. */
val INSIGHT_SECTION_KEYS = listOf("charts", "cashflow", "cards", "compare", "balance", "rhythm", "heads", "merchants", "tags")
private val INSIGHT_SECTIONS_HIDDEN_BY_DEFAULT = setOf("balance")

/** At most this many quick-add tiles; the row stays a glance, not a second ledger. */
const val QUICK_TILE_LIMIT = 12

/** Stable identity for "keep out of Insights": id plus creation time survives id recycling. */
fun insightHideKey(t: Txn): String = "${t.id}:${t.createdAt}"

fun insightSectionLabel(key: String): String = when (key) {
    "charts" -> "Charts"
    "cashflow" -> "Cash flow"
    "cards" -> "What stands out"
    "compare" -> "Compared to last period"
    "balance" -> "Balance trend"
    "rhythm" -> "Weekly rhythm"
    "heads" -> "Spend by head"
    "merchants" -> "Top merchants"
    else -> "Spend by tag"
}

/** Local settings (SharedPreferences). watchApps is the set of package names we watch for payment visits. */
class AppPrefs private constructor(private val app: Context?, testSp: SharedPreferences?) {
    private val sp: SharedPreferences =
        testSp ?: app!!.getSharedPreferences("settings", Context.MODE_PRIVATE)

    internal constructor(c: Context) : this(c.applicationContext, null)
    /** JVM unit tests only: exercises preference round-trips without an Android runtime. */
    internal constructor(sp: SharedPreferences) : this(null, sp)
    val theme = MutableStateFlow(sp.getString("theme", "OLED") ?: "OLED")        // OLED | PAPER | SOFT_DARK | SYSTEM
    val checkinHour = MutableStateFlow(sp.getInt("checkin", 21))                   // -1 = off
    val hideBalances = MutableStateFlow(sp.getBoolean("hide", false))
    val onboarded = MutableStateFlow(sp.getBoolean("onboarded", false))
    val lockEnabled = MutableStateFlow(sp.getBoolean("lock", false))
    val secure = MutableStateFlow(sp.getBoolean("secure", true))
    val haptics = MutableStateFlow(sp.getBoolean("haptics", true))
    val autoBackup = MutableStateFlow(sp.getBoolean("autobackup", false))
    val backupUri = MutableStateFlow(sp.getString("backupuri", "") ?: "")
    val hasBackupPassphrase = MutableStateFlow(!sp.getString("bp_ct", "").isNullOrBlank())
    val lastBackup = MutableStateFlow(sp.getLong("lastbackup", 0L))
    val backupFiles = MutableStateFlow(loadBackupFiles())
    /** Per-app guard after a prompt: 10 s to 10 min. Saved values inside that range stay valid. */
    val cooldownSec = MutableStateFlow(sp.getInt("cooldown", 120).coerceIn(10, 600))
    /** Payment reminders start on by default; onboarding "No thanks" persists an opt-out. */
    val remindersEnabled = MutableStateFlow(sp.getBoolean("reminders", true))
    val lastScan = MutableStateFlow(sp.getLong("lastscan", 0L))
    val updateCheck = MutableStateFlow(sp.getBoolean("updcheck", true))
    /** NORMAL sees stable releases only; DEVELOPER also sees dev builds. Default is NORMAL. */
    val updateChannel = MutableStateFlow(Version.channelOrDefault(sp.getString("updchannel", null)))
    val latestTag = MutableStateFlow(sp.getString("latesttag", "") ?: "")
    val lastUpdateCheck = MutableStateFlow(sp.getLong("lastupd", 0L))
    val notifiedTag = MutableStateFlow(sp.getString("notifiedtag", "") ?: "")
    /** Last account used to pay a credit card, so "Pay bill" starts from the same source. */
    val lastPaySource = MutableStateFlow(sp.getLong("lastpaysrc", 0L))
    /** Statements already reminded, so an edit or restart never repeats the same notice. */
    val cardDueSeen = MutableStateFlow(loadEncodedSet("carddue"))
    /** Tags already announced, so dev channel does not repeat notifications on every check. */
    val seenUpdateTags = MutableStateFlow(loadEncodedSet("seenupd"))
    val defaultHeadsSeededV6 = MutableStateFlow(sp.getBoolean("headsseedv6", false))
    /** Daily guide is on until the user explicitly hides it; old installs had no key at all. */
    val showDailyCard = MutableStateFlow(if (sp.contains("dailycard")) sp.getBoolean("dailycard", false) else true)
    val adjustedDaily = MutableStateFlow(sp.getBoolean("adjustdaily", false)) // re-spread unspent budget
    val budgetView = MutableStateFlow(if (sp.getString("budgetview", "MONTH") == "DAY") "DAY" else "MONTH")
    /** One layout per entry view. Installs that had customised the old shared layout keep it. */
    val entryLayouts = MutableStateFlow(run {
        val legacy = sp.getString("entryform", null)
        EntryForm.decodeAll(sp.getString("entryformtypes", null), legacy?.let { EntryForm.decode(it) })
    })
    val accountOrder = MutableStateFlow(
        (sp.getString("accountorder", null) ?: "").split(',').mapNotNull { it.toLongOrNull() }.distinct()
    )
    /** Insights sections in display order; a "-" prefix keeps the section but hides it. */
    val insightsOrder = MutableStateFlow(loadInsightsOrder())
    /**
     * Quick-add tiles for the New entry tray: transaction ids the user picked.
     * Custom is false on fresh installs, so the tiles start from the most repeated entries.
     */
    val quickIds = MutableStateFlow(loadQuickIds())
    val quickCustom = MutableStateFlow(sp.getBoolean("quickcustom", false))
    val quickInstant = MutableStateFlow(if (sp.contains("quickinstant")) sp.getBoolean("quickinstant", true) else true)
    /**
     * Transactions kept out of Insights only (id:createdAt). This never changes the ledger,
     * budgets or balances, so a one-off abnormal month can be analysed without editing data.
     */
    val insightsHidden = MutableStateFlow(loadHiddenInsights())
    /** Heads with a monthly cap but no daily limit, for things that happen only a few times a month. */
    val monthlyOnlyHeads = MutableStateFlow(loadEncodedSet("monthlyonly"))
    /** Per-head charts shown in the Budget drill sheet. Separate from ledger and budget rows. */
    val headCharts = MutableStateFlow(loadHeadCharts())
    /** Saved chart cards shown in the Insights tab. Seeded once with pie, ring, radar and columns. */
    val insightCharts = MutableStateFlow(loadInsightCharts())
    /** False until the seeded budget has been seen once, so the quiet review line shows only then. */
    val budgetReviewed = MutableStateFlow(sp.getBoolean("budgetrev", false))
    /** "2026-12|Food|80" thresholds already shown, so an inline nudge never repeats. */
    val budgetNudges = MutableStateFlow(loadEncodedSet("budgetnudge"))
    /** Card sign-repair audit rows the user chose to leave alone. */
    val cardRepairDismissed = MutableStateFlow(loadEncodedSet("cardrepairdismiss"))
    /** Month whose Open-head warning was dismissed. */
    val openWarningMonth = MutableStateFlow(sp.getString("openwarn", "") ?: "")
    val parenNegatives = MutableStateFlow(sp.getBoolean("negparen", false))   // (₹…) instead of −₹…
    /** package -> apps we watch for a payment visit. Account ids are never stored here. */
    val watchApps = MutableStateFlow(loadWatchApps())
    /** INSTANT uses a foreground service; QUIET checks every ~15 minutes. */
    val reminderMode = MutableStateFlow(loadReminderMode())
    /** Seconds in a payment app before leaving is worth a prompt. */
    val dwellSec = MutableStateFlow((sp.getInt("dwell", sp.getInt("delay", 10))).coerceIn(5, 60))
    /** package -> every account that app can pay from (credit card, bank, wallet). */
    val appAccounts = MutableStateFlow(loadAppAccounts())
    /** One-time explanation of the notification Android requires for instant prompts. */
    val monitorNoticeSeen = MutableStateFlow(sp.getBoolean("monitornotice", false))
    /** Set once Android's notification permission request has been shown, so it is never re-asked. */
    val notificationPrompted = MutableStateFlow(sp.getBoolean("notifprompted", false))
    /** True when Instant could not start and the quiet periodic scan is running as fallback. */
    val monitorFallback = MutableStateFlow(sp.getBoolean("monitorfallback", false))

    /** Per-install random secret used to verify internal notification PendingIntents arriving at exported MainActivity. */
    @Volatile private var intentTokenCache: String? = null
    val intentToken: String
        get() = intentTokenCache ?: synchronized(this) {
            intentTokenCache ?: loadOrCreateIntentToken().also { intentTokenCache = it }
        }

    private fun loadOrCreateIntentToken(): String {
        val iv = sp.getString("it_iv", null)
        val ct = sp.getString("it_ct", null)
        if (iv != null && ct != null) {
            LocalKeyWrap.decrypt(iv, ct)?.takeIf { it.length >= 32 }?.let { return it }
        }
        val legacy = sp.getString("intent_token", null)?.takeIf { it.length >= 32 }
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val tok = legacy ?: Base64.encodeToString(fresh, Base64.NO_WRAP)
        storeIntentToken(tok)
        return tok
    }

    private fun storeIntentToken(tok: String) {
        val (iv, ct) = LocalKeyWrap.encrypt(tok)
        sp.edit().putString("it_iv", iv).putString("it_ct", ct).remove("intent_token").apply()
    }

    /** Rotating invalidates every previously issued privileged PendingIntent. */
    fun rotateIntentToken() {
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val tok = Base64.encodeToString(fresh, Base64.NO_WRAP)
        storeIntentToken(tok)
        intentTokenCache = tok
    }

    private fun loadEncodedSet(key: String): Set<String> =
        (sp.getString(key, "") ?: "").split(';').filter { it.isNotBlank() }
            .mapNotNull { runCatching { decodePrefToken(it) }.getOrNull() }.toSet()

    private fun loadQuickIds(): List<Long> =
        (sp.getString("quickids", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }
            .filter { it > 0L }.distinct().take(QUICK_TILE_LIMIT)

    private fun loadHiddenInsights(): Set<String> =
        (sp.getString("insighthidden", "") ?: "").split(';').filter { it.contains(':') }.toSet()

    private fun loadHeadCharts(): Map<String, List<HeadChart>> =
        decodeHeadCharts(sp.getString("headcharts", null))

    private fun loadInsightCharts(): List<HeadChart> {
        val raw = sp.getString("insightcharts", null)
        if (raw == null) {
            // First open after this build: seed a useful chart board; removing cards later
            // stores an explicit empty list so it never comes back.
            val seeded = cleanInsightChartList(defaultInsightCharts())
            sp.edit().putString("insightcharts", encodeInsightCharts(seeded)).apply()
            return seeded
        }
        return decodeInsightCharts(raw)
    }

    /**
     * Reads the saved Insights order. Unknown keys are dropped and any newly added section is
     * appended, so an app update never hides a section by accident.
     */
    private fun loadInsightsOrder(): List<String> {
        val stored = (sp.getString("insightsorder", null) ?: "").split(';').filter { it.isNotBlank() }
        val kept = stored.mapNotNull { raw ->
            val key = raw.removePrefix("-")
            if (key !in INSIGHT_SECTION_KEYS) null else if (raw.startsWith("-")) "-$key" else key
        }.distinctBy { it.removePrefix("-") }
        val missing = INSIGHT_SECTION_KEYS
            .filter { key -> kept.none { it.removePrefix("-") == key } }
            .map { key -> if (key in INSIGHT_SECTIONS_HIDDEN_BY_DEFAULT) "-$key" else key }
        return kept + missing
    }

    /**
     * Read the apps we watch for payment visits. Fresh installs read the new `watchapps` key;
     * older installs migrate just the package names from the old per-app account maps, so the
     * user keeps their chosen apps while the account ids are dropped.
     */
    private fun loadWatchApps(): Set<String> {
        val stored = sp.getString("watchapps", null)
        val apps: Set<String> = if (stored != null) {
            stored.split(';').filter { it.isNotBlank() }.toSet()
        } else {
            val accounts = sp.getString("app_accounts", "") ?: ""
            val legacy = sp.getString("apps", "") ?: ""
            (accounts.split(';') + legacy.split(';'))
                .mapNotNull { it.substringBefore('=').trim().takeIf { p -> p.isNotEmpty() } }
                .toSet()
        }
        sp.edit().putString("watchapps", apps.joinToString(";")).apply()
        return apps
    }

    /**
     * Instant is the default because the prompt is the feature: it fires when you leave
     * a payment app. Quiet is the opt-out for anyone who rejects the status notification.
     * Existing installs keep an explicit `live` / `mode` choice.
     */
    private fun loadReminderMode(): String {
        val stored = sp.getString("mode", null)
        if (stored == "INSTANT" || stored == "QUIET") return stored
        if (sp.contains("live")) return if (sp.getBoolean("live", true)) "INSTANT" else "QUIET"
        return "INSTANT"
    }

    /**
     * Read every account an app can pay from. The old key is still present on installs
     * that used the multi-account picker, so a rollback and this restore both work.
     */
    private fun loadAppAccounts(): Map<String, Set<Long>> {
        val stored = sp.getString("app_accounts", null)
        if (stored != null) return AppLinks.decode(stored)
        val legacy = sp.getString("apps", "") ?: ""
        val migrated = legacy.split(';').mapNotNull { part ->
            val at = part.indexOf('=')
            if (at <= 0) return@mapNotNull null
            val pkg = part.substring(0, at).trim()
            val id = part.substring(at + 1).trim().toLongOrNull()?.takeIf { it > 0L }
            if (pkg.isEmpty() || id == null) null else pkg to setOf(id)
        }.toMap()
        if (migrated.isNotEmpty()) sp.edit().putString("app_accounts", AppLinks.encode(migrated)).apply()
        return migrated
    }

    fun setTheme(v: String) { theme.value = v; sp.edit().putString("theme", v).apply() }
    fun setCheckin(v: Int) { checkinHour.value = v; sp.edit().putInt("checkin", v).apply() }
    fun setHide(v: Boolean) { hideBalances.value = v; sp.edit().putBoolean("hide", v).apply() }
    fun setOnboarded(v: Boolean) { onboarded.value = v; sp.edit().putBoolean("onboarded", v).apply() }
    fun setLock(v: Boolean) {
        if (v != lockEnabled.value) rotateIntentToken()
        lockEnabled.value = v
        sp.edit().putBoolean("lock", v).apply()
    }
    fun setSecure(v: Boolean) { secure.value = v; sp.edit().putBoolean("secure", v).apply() }
    fun setHaptics(v: Boolean) { haptics.value = v; sp.edit().putBoolean("haptics", v).apply() }
    fun setAutoBackup(v: Boolean) { autoBackup.value = v; sp.edit().putBoolean("autobackup", v).apply() }
    fun setBackupUri(v: String) { backupUri.value = v; sp.edit().putString("backupuri", v).apply() }

    private fun loadBackupFiles(): Set<String> =
        (sp.getString("backupfiles", "") ?: "").split(';').filter { it.startsWith("content://") }.toSet()

    /** Track only files this app wrote, so pruning never touches unrelated user files. */
    fun addBackupFile(uri: String) {
        backupFiles.value = (backupFiles.value + uri).toList().takeLast(8).toSet()
        sp.edit().putString("backupfiles", backupFiles.value.joinToString(separator = ";")).apply()
    }

    /** Returns tracked URIs beyond the newest 8 and forgets them. */
    fun pruneBackupFiles(): Set<String> {
        val keep = backupFiles.value.toList().takeLast(8).toSet()
        val removed = backupFiles.value - keep
        backupFiles.value = keep
        sp.edit().putString("backupfiles", keep.joinToString(separator = ";")).apply()
        return removed
    }

    fun setBackupPassphrase(passphrase: String): Boolean {
        val trimmed = passphrase.trim()
        if (trimmed.isEmpty()) {
            sp.edit().remove("bp_iv").remove("bp_ct").apply()
            hasBackupPassphrase.value = false
            return true
        }
        return runCatching {
            val (iv, ct) = LocalKeyWrap.encrypt(trimmed)
            sp.edit().putString("bp_iv", iv).putString("bp_ct", ct).apply()
            hasBackupPassphrase.value = true
            true
        }.getOrDefault(false)
    }
    fun getBackupPassphrase(): String? {
        val iv = sp.getString("bp_iv", null) ?: return null
        val ct = sp.getString("bp_ct", null) ?: return null
        return LocalKeyWrap.decrypt(iv, ct)?.takeIf { it.isNotBlank() }
    }
    fun setLastBackup(v: Long) { lastBackup.value = v; sp.edit().putLong("lastbackup", v).apply() }
    fun setCooldown(v: Int) {
        val next = v.coerceIn(10, 600)
        cooldownSec.value = next
        sp.edit().putInt("cooldown", next).apply()
    }
    fun cooldownMs(): Long = cooldownSec.value * 1000L
    fun lastPrompt(pkg: String): Long = sp.getLong("lp_$pkg", 0L)
    fun setPrompt(pkg: String, t: Long) { sp.edit().putLong("lp_$pkg", t).apply() }
    /** Atomic quiet-period claim, so the scan worker and live monitor cannot both prompt. */
    @Synchronized fun tryClaimPrompt(pkg: String, now: Long, windowMs: Long): Boolean {
        if (now - lastPrompt(pkg) < windowMs) return false
        setPrompt(pkg, now)
        return true
    }
    fun setRemindersEnabled(v: Boolean) {
        remindersEnabled.value = v
        sp.edit().putBoolean("reminders", v).apply()
        // Turning reminders off clears card jobs immediately; turning them back on re-schedules.
        app?.let { CardDueScheduler.sync(it) }
    }
    fun setLastScan(v: Long) { lastScan.value = v; sp.edit().putLong("lastscan", v).apply() }
    fun setUpdateCheck(v: Boolean) { updateCheck.value = v; sp.edit().putBoolean("updcheck", v).apply() }
    fun setUpdateChannel(v: String) {
        val value = Version.channelOrDefault(v)
        updateChannel.value = value
        sp.edit().putString("updchannel", value).apply()
    }
    fun setLatestTag(v: String) { latestTag.value = v; sp.edit().putString("latesttag", v).apply() }
    fun setLastUpdateCheck(v: Long) { lastUpdateCheck.value = v; sp.edit().putLong("lastupd", v).apply() }
    fun setNotifiedTag(v: String) { notifiedTag.value = v; sp.edit().putString("notifiedtag", v).apply() }
    fun setLastPaySource(id: Long) {
        val clean = if (id > 0L) id else 0L
        lastPaySource.value = clean
        sp.edit().putLong("lastpaysrc", clean).apply()
    }
    fun cardDueKey(accountId: Long, periodEnd: Long): String = "$accountId|$periodEnd"
    fun hasCardDueSeen(accountId: Long, periodEnd: Long): Boolean =
        cardDueKey(accountId, periodEnd) in cardDueSeen.value
    fun markCardDueSeen(accountId: Long, periodEnd: Long) {
        val next = cardDueSeen.value + cardDueKey(accountId, periodEnd)
        cardDueSeen.value = next
        sp.edit().putString("carddue", next.joinToString(";") { encodePrefToken(it) }).apply()
    }
    fun clearCardDueSeen() {
        cardDueSeen.value = emptySet()
        sp.edit().remove("carddue").apply()
    }
    fun markUpdateSeen(tags: Set<String>) {
        if (tags.isEmpty()) return
        val next = seenUpdateTags.value + tags
        seenUpdateTags.value = next
        sp.edit().putString("seenupd", next.joinToString(";") { encodePrefToken(it) }).apply()
    }
    fun setDefaultHeadsSeededV6(v: Boolean) { defaultHeadsSeededV6.value = v; sp.edit().putBoolean("headsseedv6", v).apply() }
    fun setShowDailyCard(v: Boolean) { showDailyCard.value = v; sp.edit().putBoolean("dailycard", v).apply() }
    fun setMonthlyOnlyHead(name: String, monthlyOnly: Boolean) {
        val next = monthlyOnlyHeads.value.toMutableSet().apply { if (monthlyOnly) add(name) else remove(name) }
        monthlyOnlyHeads.value = next
        sp.edit().putString("monthlyonly", next.joinToString(";") { encodePrefToken(it) }).apply()
    }
    fun setMonthlyOnlyHeads(names: Set<String>) {
        val next = names.filter { it.isNotBlank() }.toSet()
        monthlyOnlyHeads.value = next
        sp.edit().putString("monthlyonly", next.joinToString(";") { encodePrefToken(it) }).apply()
    }

    private fun saveHeadCharts(next: Map<String, List<HeadChart>>) {
        headCharts.value = next
        if (next.isEmpty()) sp.edit().remove("headcharts").apply()
        else sp.edit().putString("headcharts", encodeHeadCharts(next)).apply()
    }

    /** Replaces every saved chart card, used by backup restore. */
    fun setHeadCharts(charts: Map<String, List<HeadChart>>) {
        val next = LinkedHashMap<String, List<HeadChart>>()
        for ((rawHead, list) in charts) {
            if (next.size >= MAX_CHART_HEADS) break
            val head = HeadsMath.cleanName(rawHead)
            if (head.isEmpty()) continue
            val clean = cleanHeadChartList(list)
            if (clean.isNotEmpty()) next[head] = clean
        }
        saveHeadCharts(next)
    }

    /** Adds one card for a real head. Duplicate types and periods are allowed up to the card cap. */
    fun addHeadChart(head: String, type: HeadChartType, period: ChartPeriod): Boolean {
        val name = HeadsMath.cleanName(head)
        if (name.isEmpty()) return false
        val current = headCharts.value
        val list = current[name].orEmpty()
        if (list.size >= MAX_HEAD_CHARTS) return false
        val usedIds = current.values.asSequence().flatten().map { it.id }.toSet()
        var id = newHeadChartId()
        while (id in usedIds) id = newHeadChartId()
        saveHeadCharts(current + (name to (list + HeadChart(id, type, period))))
        return true
    }

    fun setHeadChartPeriod(head: String, id: String, period: ChartPeriod): Boolean {
        val name = HeadsMath.cleanName(head)
        val list = headCharts.value[name] ?: return false
        val index = list.indexOfFirst { it.id == id }
        if (index < 0 || list[index].period == period) return false
        val next = list.toMutableList().apply { set(index, list[index].copy(period = period)) }
        saveHeadCharts(headCharts.value + (name to next))
        return true
    }

    /** Moves one card by [delta] positions inside its head's saved order. */
    fun moveHeadChart(head: String, id: String, delta: Int): Boolean {
        if (delta == 0) return false
        val name = HeadsMath.cleanName(head)
        val list = headCharts.value[name] ?: return false
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return false
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return false
        val next = list.toMutableList().apply { add(to, removeAt(from)) }
        saveHeadCharts(headCharts.value + (name to next))
        return true
    }

    /** Removes one card and returns it so the caller can offer Undo. */
    fun removeHeadChart(head: String, id: String): HeadChart? {
        val name = HeadsMath.cleanName(head)
        val current = headCharts.value
        val list = current[name] ?: return null
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return null
        val removed = list[index]
        val remaining = list.toMutableList().apply { removeAt(index) }
        val next = if (remaining.isEmpty()) current - name else current + (name to remaining)
        saveHeadCharts(next)
        return removed
    }

    /** Restores a removed card at its old position for Undo. */
    fun restoreHeadChart(head: String, index: Int, chart: HeadChart): Boolean {
        val name = HeadsMath.cleanName(head)
        if (name.isEmpty() || !validChartId(chart.id)) return false
        val current = headCharts.value
        val list = current[name].orEmpty()
        if (list.any { it.id == chart.id } || list.size >= MAX_HEAD_CHARTS) return false
        val at = index.coerceIn(0, list.size)
        val restored = list.toMutableList().apply { add(at, chart) }
        saveHeadCharts(current + (name to restored))
        return true
    }

    private fun saveInsightCharts(next: List<HeadChart>) {
        val clean = cleanInsightChartList(next)
        insightCharts.value = clean
        // Always keep the key, even for an empty list, so "no charts" stays a saved choice.
        sp.edit().putString("insightcharts", encodeInsightCharts(clean)).apply()
    }

    /** Replaces the Insights chart board, used by backup restore. */
    fun setInsightCharts(charts: List<HeadChart>) {
        saveInsightCharts(charts)
    }

    /** Adds one card to Insights. Duplicate kinds are allowed up to the card cap. */
    fun addInsightChart(type: HeadChartType, period: ChartPeriod = ChartPeriod.ONE_M): Boolean {
        if (!isInsightChartType(type)) return false
        val current = insightCharts.value
        if (current.size >= MAX_HEAD_CHARTS) return false
        val used = current.map { it.id }.toSet()
        var id = newHeadChartId()
        while (id in used) id = newHeadChartId()
        saveInsightCharts(current + HeadChart(id, type, period))
        return true
    }

    /** Moves one Insights card by [delta] positions inside the saved order. */
    fun moveInsightChart(id: String, delta: Int): Boolean {
        if (delta == 0) return false
        val current = insightCharts.value
        val from = current.indexOfFirst { it.id == id }
        if (from < 0) return false
        val to = (from + delta).coerceIn(0, current.lastIndex)
        if (to == from) return false
        saveInsightCharts(current.toMutableList().apply { add(to, removeAt(from)) })
        return true
    }

    /** Removes one Insights card and returns it so the caller can offer Undo. */
    fun removeInsightChart(id: String): HeadChart? {
        val current = insightCharts.value
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return null
        val removed = current[index]
        saveInsightCharts(current.toMutableList().apply { removeAt(index) })
        return removed
    }

    /** Restores a removed Insights card at its old position for Undo. */
    fun restoreInsightChart(index: Int, chart: HeadChart): Boolean {
        if (!isInsightChartType(chart.type) || !validChartId(chart.id)) return false
        val current = insightCharts.value
        if (current.any { it.id == chart.id } || current.size >= MAX_HEAD_CHARTS) return false
        val at = index.coerceIn(0, current.size)
        saveInsightCharts(current.toMutableList().apply { add(at, chart) })
        return true
    }
    /**
     * Drops preferences that point at rows replaced by a backup restore. Restored prefs themselves
     * come from the backup; old ids (accounts, transactions, insight keys) must never leak across.
     */
    fun reconcileAfterRestore(
        monthlyOnly: Set<String>,
        accountIds: Set<Long>,
        txnIds: Set<Long>,
        insightKeys: Set<String>,
        charts: Map<String, List<HeadChart>> = emptyMap(),
        insightCharts: List<HeadChart> = emptyList()
    ) {
        setMonthlyOnlyHeads(monthlyOnly)
        // Restored charts come from the backup; an older backup without charts clears them.
        setHeadCharts(charts)
        setInsightCharts(insightCharts)
        setDefaultHeadsSeededV6(true)
        if (lastPaySource.value !in accountIds) setLastPaySource(0L)
        setAccountOrder(accountOrder.value.filter { it in accountIds })
        appAccounts.value.toList().forEach { (pkg, ids) ->
            val kept = ids.filter { it in accountIds }.toSet()
            if (kept != ids) setAppAccounts(pkg, kept)
        }
        val keptQuick = quickIds.value.filter { it in txnIds }
        if (keptQuick != quickIds.value) {
            quickIds.value = keptQuick
            sp.edit().putString("quickids", keptQuick.joinToString(",")).apply()
        }
        val keptHidden = insightsHidden.value.filter { it in insightKeys }.toSet()
        if (keptHidden != insightsHidden.value) {
            insightsHidden.value = keptHidden
            sp.edit().putString("insighthidden", keptHidden.joinToString(";")).apply()
        }
        if (cardDueSeen.value.isNotEmpty()) clearCardDueSeen()
    }
    fun setAdjustedDaily(v: Boolean) { adjustedDaily.value = v; sp.edit().putBoolean("adjustdaily", v).apply() }
    fun setBudgetView(v: String) {
        val value = if (v == "MONTH") "MONTH" else "DAY"
        budgetView.value = value
        sp.edit().putString("budgetview", value).apply()
    }
    fun setEntryLayout(type: String, v: EntryLayout) {
        val next = entryLayouts.value + (type to v)
        entryLayouts.value = next
        val editor = sp.edit().putString("entryformtypes", EntryForm.encodeAll(next))
        // Keep the old key current for expense so an older build can still read it.
        if (type == "EXPENSE") editor.putString("entryform", EntryForm.encode(v))
        editor.apply()
    }
    fun resetEntryLayout(type: String) = setEntryLayout(type, EntryForm.defaultFor(type))
    fun setAccountOrder(ids: List<Long>) {
        val clean = ids.distinct().filter { it > 0L }
        accountOrder.value = clean
        sp.edit().putString("accountorder", clean.joinToString(",")).apply()
    }
    fun setInsightEnabled(key: String, enabled: Boolean) {
        val next = insightsOrder.value.map { raw ->
            if (raw.removePrefix("-") == key) (if (enabled) key else "-$key") else raw
        }
        insightsOrder.value = next
        sp.edit().putString("insightsorder", next.joinToString(";")).apply()
    }
    fun moveInsight(key: String, steps: Int) {
        val cur = insightsOrder.value
        val from = cur.indexOfFirst { it.removePrefix("-") == key }
        if (from < 0) return
        val to = (from + steps).coerceIn(0, cur.lastIndex)
        if (to == from) return
        val next = cur.toMutableList().apply { add(to, removeAt(from)) }
        insightsOrder.value = next
        sp.edit().putString("insightsorder", next.joinToString(";")).apply()
    }
    fun resetInsightsOrder() {
        val next = INSIGHT_SECTION_KEYS.map { k -> if (k in INSIGHT_SECTIONS_HIDDEN_BY_DEFAULT) "-$k" else k }
        insightsOrder.value = next
        sp.edit().putString("insightsorder", next.joinToString(";")).apply()
    }
    fun setQuickIds(ids: List<Long>) {
        val clean = ids.filter { it > 0L }.distinct().take(QUICK_TILE_LIMIT)
        quickIds.value = clean
        quickCustom.value = true
        sp.edit().putString("quickids", clean.joinToString(",")).putBoolean("quickcustom", true).apply()
    }
    fun setQuickInstant(v: Boolean) {
        quickInstant.value = v
        sp.edit().putBoolean("quickinstant", v).apply()
    }
    fun setInsightHidden(t: Txn, hidden: Boolean) {
        val key = insightHideKey(t)
        val next = insightsHidden.value.toMutableSet().apply { if (hidden) add(key) else remove(key) }
        insightsHidden.value = next
        sp.edit().putString("insighthidden", next.joinToString(";")).apply()
    }
    fun markBudgetReviewed() {
        budgetReviewed.value = true
        sp.edit().putBoolean("budgetrev", true).apply()
    }
    fun dismissCardRepairs(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val next = cardRepairDismissed.value + ids.map { it.toString() }
        cardRepairDismissed.value = next
        sp.edit().putString("cardrepairdismiss", next.joinToString(";") { encodePrefToken(it) }).apply()
    }
    fun markBudgetNudge(key: String) {
        val next = budgetNudges.value + key
        budgetNudges.value = next
        sp.edit().putString("budgetnudge", next.joinToString(";") { encodePrefToken(it) }).apply()
    }
    fun dismissOpenWarning(month: String) {
        openWarningMonth.value = month
        sp.edit().putString("openwarn", month).apply()
    }
    fun setParenNegatives(v: Boolean) { parenNegatives.value = v; sp.edit().putBoolean("negparen", v).apply() }
    fun setMode(v: String) {
        val next = if (v == "INSTANT") "INSTANT" else "QUIET"
        reminderMode.value = next
        sp.edit().putString("mode", next).apply()
    }
    fun setDwell(v: Int) {
        val next = v.coerceIn(5, 60)
        dwellSec.value = next
        sp.edit().putInt("dwell", next).apply()
    }
    fun setMonitorNoticeSeen(v: Boolean) {
        monitorNoticeSeen.value = v
        sp.edit().putBoolean("monitornotice", v).apply()
    }
    fun setNotificationPrompted(v: Boolean) {
        notificationPrompted.value = v
        sp.edit().putBoolean("notifprompted", v).apply()
    }
    fun setMonitorFallback(v: Boolean) {
        if (monitorFallback.value == v) return
        monitorFallback.value = v
        sp.edit().putBoolean("monitorfallback", v).apply()
    }
    /** Remember which apps the user wants watched. No account or amount is stored. */
    fun setWatched(pkg: String, on: Boolean) {
        if (pkg.isBlank()) return
        val next = if (on) watchApps.value + pkg else watchApps.value - pkg
        watchApps.value = next
        sp.edit().putString("watchapps", next.sorted().joinToString(";")).apply()
    }

    /** Every account this app can pay from. Empty removes the app's mapping. */
    fun setAppAccounts(pkg: String, ids: Set<Long>) {
        if (pkg.isBlank()) return
        val clean = ids.filter { it > 0L }.toSet()
        val all = appAccounts.value.toMutableMap()
        if (clean.isEmpty()) all.remove(pkg) else all[pkg] = clean
        appAccounts.value = all
        sp.edit().putString("app_accounts", AppLinks.encode(all)).apply()

        // Keep the old single-account key valid so a rollback still sees the app.
        val legacy = (sp.getString("apps", "") ?: "")
            .split(';').filter { it.contains('=') }
            .associate { it.substringBefore('=') to (it.substringAfter('=').toLongOrNull() ?: 0L) }
            .toMutableMap()
        if (clean.isEmpty()) legacy.remove(pkg) else legacy[pkg] = clean.minOrNull() ?: 0L
        sp.edit().putString("apps", legacy.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    fun toggleAppAccount(pkg: String, accountId: Long) {
        val current = appAccounts.value[pkg].orEmpty()
        setAppAccounts(pkg, if (accountId in current) current - accountId else current + accountId)
    }

    /** First linked account in the user's saved order; the entry sheet still lets them change it. */
    fun preferredAccount(pkg: String): Long? {
        val ids = appAccounts.value[pkg].orEmpty()
        return accountOrder.value.firstOrNull { it in ids } ?: ids.minOrNull()
    }

    companion object {
        @Volatile private var i: AppPrefs? = null
        fun get(c: Context): AppPrefs = i ?: synchronized(this) { i ?: AppPrefs(c).also { i = it } }
    }
}

object Perms {
    fun usage(c: Context): Boolean {
        val ao = c.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ao.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        else ao.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Runtime permission only. Use notifications() for actual readiness. */
    fun notificationPermission(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Includes Android's app-level notification switch, not just the runtime permission. */
    fun notifications(c: Context): Boolean =
        notificationPermission(c) && NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun notificationSettings(c: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)

    /** Whether this install may use PackageInstaller without first granting unknown-app sources. */
    fun canInstallApps(c: Context): Boolean = c.packageManager.canRequestPackageInstalls()

    fun installSettings(c: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))

    fun label(c: Context, pkg: String): String = try {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }
}

object MonitorController {
    /** Instant uses the payment-app foreground service; quiet uses one ~15 minute scan. */
    fun sync(c: Context) {
        val p = AppPrefs.get(c)
        val have = p.remindersEnabled.value && p.watchApps.value.isNotEmpty() && Perms.usage(c)
        val instant = have && p.reminderMode.value == "INSTANT"
        val service = Intent(c, AppLaunchMonitorService::class.java)
        var instantStarted = false
        if (instant) {
            try {
                ContextCompat.startForegroundService(c, service)
                instantStarted = true
                p.setMonitorFallback(false)
            } catch (e: Exception) {
                // OEMs can refuse a background start. Do not leave monitoring silently dead:
                // fall back to the periodic usage scan and remember why for Settings.
                p.setMonitorFallback(true)
                runCatching { c.stopService(service) }
            }
        } else {
            runCatching { c.stopService(service) }
            if (p.monitorFallback.value) p.setMonitorFallback(false)
        }
        val quietOrFallback = have && (!instant || !instantStarted)
        UsageScanScheduler.sync(c, quietOrFallback)
    }
}

/**
 * Pure percent-encoding for preference tokens, compatible with Android's Uri.encode for the
 * characters names use. Keeps preference round-trips testable on a plain JVM.
 */
internal fun encodePrefToken(s: String): String {
    val hex = "0123456789ABCDEF"
    val out = StringBuilder()
    for (b in s.toByteArray(Charsets.UTF_8)) {
        val v = b.toInt() and 0xFF
        val ch = v.toChar()
        val safe = (v in 'A'.code..'Z'.code) || (v in 'a'.code..'z'.code) ||
            (v in '0'.code..'9'.code) || ch in "-_.!~*'()"
        if (safe) out.append(ch)
        else out.append('%').append(hex[v shr 4]).append(hex[v and 0xF])
    }
    return out.toString()
}

internal fun decodePrefToken(s: String): String {
    val out = ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%' && i + 2 < s.length) {
            val hi = Character.digit(s[i + 1], 16)
            val lo = Character.digit(s[i + 2], 16)
            if (hi >= 0 && lo >= 0) {
                out.write((hi shl 4) or lo)
                i += 3
                continue
            }
        }
        out.write(c.toString().toByteArray(Charsets.UTF_8))
        i++
    }
    return out.toString(Charsets.UTF_8.name())
}
