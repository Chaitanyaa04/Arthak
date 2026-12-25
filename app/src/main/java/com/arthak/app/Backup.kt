package com.arthak.app

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Human-readable summary shown before a destructive restore. */
data class BackupPreview(
    val exportedAt: Long,
    val accounts: Int,
    val transactions: Int,
    val persons: Int,
    val budgets: Int,
    val heads: Int,
    val recurring: Int,
    val pending: Int,
    val dayMarks: Int,
    val deleted: Int,
    val history: Int,
    val groups: Int,
    val trips: Int
)

/** Returns why a restore must stop for a failed encrypted safety backup, or null to continue. */
internal fun restoreSafetyBlocker(
    status: BackupManager.BackupStatus,
    hasFolder: Boolean,
    hasPassphrase: Boolean
): String? {
    if (status == BackupManager.BackupStatus.OK) return null
    if (status == BackupManager.BackupStatus.FAILED) return "Encrypted safety backup failed. Restore cancelled."
    // With no backup configured, the app-private plaintext snapshot is the recovery path.
    if (!hasFolder && !hasPassphrase) return null
    return when (status) {
        BackupManager.BackupStatus.NO_FOLDER ->
            "Encrypted safety backup needs a backup folder. Choose one in Settings or clear the backup passphrase, then restore."
        BackupManager.BackupStatus.NO_PASSPHRASE ->
            "Backup passphrase is missing or could not be unlocked. Set it again in Settings, then restore."
        BackupManager.BackupStatus.FAILED, BackupManager.BackupStatus.OK -> null
    }
}

/** App-created profile photo files that are no longer referenced by any restored person. */
internal fun unreferencedPersonPhotos(fileNames: List<String>, referenced: Set<String>): List<String> =
    fileNames.filter { it.startsWith("pfp_") && it !in referenced }

/** Restore installs only app-created photo names that a restored person still references. */
internal fun shouldInstallRestoredPhoto(name: String, referenced: Set<String>): Boolean =
    name.startsWith("pfp_") && name.length <= 120 &&
        name.matches(Regex("[A-Za-z0-9._-]+")) && !name.contains("..") && name in referenced

internal data class ParsedBackup(
    val exportedAt: Long,
    val accounts: List<Account>,
    val txns: List<Txn>,
    val persons: List<Person>,
    val budgets: List<Budget>,
    val cats: List<Category>,
    val recs: List<Recurring>,
    val pending: List<Pending>,
    val dayMarks: List<DayMark>,
    val deleted: List<DeletedTxn>,
    val history: List<ChangeHistory>,
    val groups: List<OccasionGroup>,
    val groupMembers: List<GroupMember>,
    val groupDebts: List<GroupDebt>,
    val trips: List<Trip>,
    val tripMembers: List<TripMember>,
    val tripDebts: List<TripDebt>,
    /** Optional in schema 8: older backups simply have no card cycle or statement metadata. */
    val cardCycles: List<CardCycleSetting>,
    val statementMetas: List<StatementMeta>,
    /** Optional in schema 9: older backups rebuild commitments from heads on first open. */
    val commitments: List<Commitment>,
    /** Schema 10: chosen heads that count in Safe today. Older backups count all heads. */
    val monthlyOnly: Set<String>,
    /** Schema 11: standing per-head daily targets by month. Older backups have none. */
    val dailyLimits: List<DailyLimit>,
    val photos: Map<String, String>,
    /** Optional in schema 11: older backups have no charts and clear saved chart cards. */
    val charts: Map<String, List<HeadChart>> = emptyMap(),
    /** Optional in schema 11: saved Insights chart board; missing key clears it. */
    val insightCharts: List<HeadChart> = emptyList()
)

/** Full-fidelity local backup, including the local Recycle Bin and change history. */
object BackupManager {
    private const val KDF_ALG = "PBKDF2WithHmacSHA256"
    private const val KDF_ITER = 210_000
    // A stored iteration count is honoured inside this band, so a future cost increase can
    // still read older files without letting an untrusted backup request an absurd work factor.
    private const val MIN_KDF_ITER = 100_000
    private const val MAX_KDF_ITER = 1_000_000
    private const val MIN_EPOCH_MS = 0L
    private const val MAX_EPOCH_MS = 4_102_444_800_000L // 2100-01-01 UTC
    private const val MAX_ACCOUNTS = 500
    private const val MAX_TXNS = 50_000
    private const val MAX_PERSONS = 5_000
    private const val MAX_OTHER = 2_000
    // Generous ceiling: history is pruned to HISTORY_KEEP on device, so this only bounds
    // older or hand-edited files instead of rejecting a legitimate backup.
    private const val MAX_HISTORY = 200_000
    private const val SAFETY_KEEP = 3
    private const val SAFETY_KEEP_DAYS = 7
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private val TXN_TYPES = setOf("EXPENSE", "INCOME", "TRANSFER", "PERSON_OUT", "PERSON_IN", "PERSON_ADJ")
    private val REC_TYPES = setOf("EXPENSE", "INCOME", "TRANSFER")
    private val REC_FREQS = setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")
    private val CAT_KINDS = setOf("EXPENSE", "INCOME")

    private fun deriveKey(passphrase: String, salt: ByteArray, iter: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iter, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance(KDF_ALG).generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun isEncrypted(rawJson: String): Boolean = runCatching {
        val o = JSONObject(rawJson)
        // "M_Tracker" is kept alongside "Arthak" so older backups still restore.
        o.optString("app") in listOf("Arthak", "M_Tracker") && o.optBoolean("encrypted", false)
    }.getOrDefault(false)

    fun encrypt(plainJson: String, passphrase: String): String {
        require(passphrase.isNotBlank()) { "Backup passphrase is required." }
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val key = deriveKey(passphrase, salt, KDF_ITER)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("app", "Arthak")
            .put("encrypted", true)
            .put("v", 1)
            .put("kdf", KDF_ALG)
            .put("iter", KDF_ITER)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
            .toString()
    }

    fun decrypt(envelopeJson: String, passphrase: String): String {
        require(passphrase.isNotBlank()) { "Passphrase required to decrypt this backup." }
        val o = JSONObject(envelopeJson)
        require(o.optString("app") in listOf("Arthak", "M_Tracker") && o.optBoolean("encrypted", false)) { // legacy marker accepted
            "Not an encrypted Arthak backup."
        }
        // Use the cost recorded in the envelope (clamped) so raising KDF_ITER later never
        // makes older backups unreadable, while an untrusted file cannot pick an absurd cost.
        val kdf = o.optString("kdf", KDF_ALG)
        require(kdf == KDF_ALG) { "Unsupported backup encryption." }
        val iter = o.optInt("iter", KDF_ITER).let { if (it in MIN_KDF_ITER..MAX_KDF_ITER) it else KDF_ITER }
        val salt = Base64.decode(o.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(o.getString("iv"), Base64.NO_WRAP)
        val ct = Base64.decode(o.getString("ct"), Base64.NO_WRAP)
        require(salt.size >= 16 && iv.size == 12 && ct.size >= 16) { "Corrupted encrypted backup." }
        val key = deriveKey(passphrase, salt, iter)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    suspend fun toJson(db: AppDatabase, c: Context): String = withContext(Dispatchers.IO) {
        db.withTransaction {
            val d = db.dao()
            val accs = d.allAccounts(); val txns = d.allTxns(); val budgets = d.allBudgets()
            val cats = d.allCategories(); val recs = d.allRecurring(); val persons = d.allPersons()
            val pendings = d.allPending(); val marks = d.allDayMarks()
            val deleted = d.allDeletedTxns(); val history = d.allChangeHistory()
            val groups = d.allGroups(); val groupMembers = d.allGroupMembers(); val groupDebts = d.allGroupDebts()
            val trips = d.allTrips(); val tripMembers = d.allTripMembers(); val tripDebts = d.allTripDebts()
            val cardCycles = d.allCardCycleSettings(); val statementMetas = d.allStatementMetas()
            val commitments = d.allCommitments()
            val dailyLimits = d.allDailyLimits()
            val photos = JSONObject()
            persons.forEach { person ->
                val name = person.photoUri
                if (name.isNotBlank() && name.length <= 120 && name.matches(Regex("[A-Za-z0-9._-]+")) && !name.contains("..")) {
                    runCatching { File(c.filesDir, name).takeIf { it.isFile }?.readBytes() }
                        .getOrNull()?.let { photos.put(name, Base64.encodeToString(it, Base64.NO_WRAP)) }
                }
            }
            JSONObject().apply {
                put("app", "Arthak"); put("schema", 11); put("exportedAt", System.currentTimeMillis())
                put("charts", chartsBackupArray(AppPrefs.get(c).headCharts.value))
                put("insightCharts", insightChartsBackupArray(AppPrefs.get(c).insightCharts.value))
                put("accounts", JSONArray().also { a -> accs.forEach {
                    a.put(JSONObject().put("id", it.id).put("name", it.name).put("type", it.type)
                        .put("opening", it.openingBalance).put("color", it.color)
                        .put("archived", it.archived).put("default", it.isDefault))
                } })
                put("transactions", JSONArray().also { a -> txns.forEach {
                    a.put(JSONObject().put("id", it.id).put("type", it.type).put("amount", it.amount).put("merchant", it.merchant)
                        .put("note", it.note).put("date", it.date).put("category", HeadsMath.cleanName(it.category)).put("account", it.accountId)
                        .put("to", it.toAccountId ?: JSONObject.NULL).put("tag", it.tag).put("exclude", it.excludeFromBudget).put("created", it.createdAt)
                        .put("person", it.personId).put("owed", it.owed).put("from", it.routeFrom).put("toPlace", it.routeTo).put("items", it.items)
                        .put("trip", it.tripId).put("commitment", it.commitmentId)
                        .put("optOut", it.commitmentOptOut).put("refund", it.isRefund))
                } })
                put("persons", JSONArray().also { a -> persons.forEach {
                    a.put(JSONObject().put("id", it.id).put("name", PeopleMath.name(it.name)).put("rel", it.relation).put("phone", it.phone)
                        .put("note", it.note).put("photo", it.photoUri))
                } })
                put("photos", photos)
                put("budgets", JSONArray().also { a ->
                    budgets.filterNot { it.name.startsWith(DAY_PREFIX) }.forEach {
                        a.put(JSONObject().put("name", HeadsMath.cleanName(it.name)).put("amount", it.amount))
                    }
                })
                // Schema 10: daily caps are kept out of budgets, alongside the Safe today heads.
                put("dailyCaps", JSONArray().also { a ->
                    budgets.filter { it.name.startsWith(DAY_PREFIX) }.forEach {
                        a.put(JSONObject().put("name", HeadsMath.cleanName(it.name.removePrefix(DAY_PREFIX))).put("amount", it.amount))
                    }
                })
                put("monthlyOnly", JSONArray().also { a ->
                    AppPrefs.get(c).monthlyOnlyHeads.value.sorted().forEach { a.put(it) }
                })
                put("dailyLimits", JSONArray().also { a ->
                    dailyLimits.forEach {
                        a.put(JSONObject().put("head", HeadsMath.cleanName(it.head))
                            .put("month", it.month).put("amount", it.amount))
                    }
                })
                put("categories", JSONArray().also { a -> cats.forEach {
                    a.put(JSONObject().put("name", HeadsMath.cleanName(it.name)).put("kind", it.kind).put("icon", it.icon)
                        .put("order", it.sortOrder).put("hidden", it.hidden)
                        .put("role", it.budgetRole).put("dueDay", it.dueDay).put("excluded", it.budgetExcluded))
                } })
                put("recurring", JSONArray().also { a -> recs.forEach {
                    a.put(JSONObject().put("id", it.id).put("type", it.type).put("amount", it.amount).put("merchant", it.merchant)
                        .put("note", it.note).put("category", HeadsMath.cleanName(it.category)).put("account", it.accountId)
                        .put("to", it.toAccountId ?: JSONObject.NULL).put("tag", it.tag).put("exclude", it.excludeFromBudget)
                        .put("freq", it.freq).put("nextDue", it.nextDue).put("pausedUntil", it.pausedUntil))
                } })
                put("pending", JSONArray().also { a -> pendings.forEach {
                    a.put(JSONObject().put("id", it.id).put("time", it.time).put("pkg", it.pkg).put("label", it.label)
                        .put("account", it.accountId).put("amount", JSONObject.NULL).put("merchant", JSONObject.NULL))
                } })
                put("daymarks", JSONArray().also { a -> marks.forEach { a.put(JSONObject().put("date", it.date)) } })
                put("deleted", JSONArray().also { a -> deleted.forEach {
                    a.put(JSONObject().put("id", it.id).put("type", it.type).put("amount", it.amount).put("merchant", it.merchant)
                        .put("note", it.note).put("date", it.date).put("category", HeadsMath.cleanName(it.category)).put("account", it.accountId)
                        .put("to", it.toAccountId ?: JSONObject.NULL).put("tag", it.tag).put("exclude", it.excludeFromBudget).put("created", it.createdAt)
                        .put("person", it.personId).put("owed", it.owed).put("from", it.routeFrom).put("toPlace", it.routeTo).put("items", it.items)
                        .put("trip", it.tripId).put("deletedAt", it.deletedAt)
                        .put("commitment", it.commitmentId).put("optOut", it.commitmentOptOut).put("refund", it.isRefund))
                } })
                put("history", JSONArray().also { a -> history.forEach {
                    a.put(JSONObject().put("id", it.id).put("entity", it.entity).put("entityId", it.entityId)
                        .put("action", it.action).put("payload", it.payload).put("changedAt", it.changedAt))
                } })
                put("groups", JSONArray().also { a -> groups.forEach {
                    a.put(JSONObject().put("id", it.id).put("name", it.name).put("note", it.note).put("createdAt", it.createdAt))
                } })
                put("groupMembers", JSONArray().also { a -> groupMembers.forEach {
                    a.put(JSONObject().put("group", it.groupId).put("person", it.personId))
                } })
                put("groupDebts", JSONArray().also { a -> groupDebts.forEach {
                    a.put(JSONObject().put("id", it.id).put("group", it.groupId).put("from", it.fromPersonId)
                        .put("to", it.toPersonId).put("amount", it.amount).put("settled", it.settled))
                } })
                put("trips", JSONArray().also { a -> trips.forEach {
                    a.put(JSONObject().put("id", it.id).put("name", it.name).put("place", it.place)
                        .put("start", it.startDate).put("end", it.endDate).put("budget", it.budget)
                        .put("note", it.note).put("archived", it.archived).put("created", it.createdAt)
                        .put("spent", it.spent))
                } })
                put("tripMembers", JSONArray().also { a -> tripMembers.forEach {
                    a.put(JSONObject().put("trip", it.tripId).put("person", it.personId))
                } })
                put("tripDebts", JSONArray().also { a -> tripDebts.forEach {
                    a.put(JSONObject().put("id", it.id).put("trip", it.tripId).put("from", it.fromPersonId)
                        .put("to", it.toPersonId).put("amount", it.amount).put("settled", it.settled)
                        .put("note", it.note).put("created", it.createdAt))
                } })
                // Optional arrays: a schema-8 backup from before cards still restores cleanly.
                put("cardCycles", JSONArray().also { a -> cardCycles.forEach {
                    a.put(JSONObject().put("account", it.accountId).put("from", it.effectiveFrom)
                        .put("statementDay", it.statementDay).put("dueRule", it.dueRule)
                        .put("dueValue", it.dueValue).put("notify", it.notifyEnabled)
                        .put("notifyDays", it.notifyDaysBefore))
                } })
                put("statementMetas", JSONArray().also { a -> statementMetas.forEach {
                    a.put(JSONObject().put("account", it.accountId).put("end", it.periodEnd)
                        .put("minimum", it.minimumDue ?: JSONObject.NULL))
                } })
                put("commitments", JSONArray().also { a -> commitments.forEach {
                    a.put(JSONObject().put("id", it.id).put("name", HeadsMath.cleanName(it.name))
                        .put("month", it.month).put("amount", it.amount)
                        .put("dueDay", it.dueDay).put("created", it.createdAt))
                } })
            }.toString()
        }
    }

    /** Parses and fully validates a backup without changing the database. */
    internal fun parse(rawJson: String, passphrase: String?): ParsedBackup {
        val json = if (isEncrypted(rawJson)) decrypt(rawJson, passphrase.orEmpty()) else rawJson
        val o = JSONObject(json)
        val schema = o.optInt("schema", 2)
        require(o.optString("app") in listOf("Arthak", "M_Tracker")) { "Not an Arthak backup." } // legacy marker accepted
        require(schema in 2..11) { "Unsupported backup version." }

        fun JSONObject.toOrNull(k: String): Long? = if (isNull(k)) null else getLong(k)
        fun JSONObject.doubleOrNull(k: String): Double? = if (isNull(k)) null else getDouble(k)
        fun requireFinite(v: Double, label: String): Double {
            require(v.isFinite()) { "Invalid $label in backup." }
            return v
        }
        fun accountType(raw: String): String {
            val mapped = if (raw.equals("ASSET", true)) "BANK" else raw.trim().uppercase()
            require(mapped.matches(Regex("[A-Z][A-Z0-9_]{2,23}"))) { "Invalid account type." }
            return mapped
        }

        val accArr = o.getJSONArray("accounts")
        val txnArr = o.getJSONArray("transactions")
        val personArr = o.optJSONArray("persons") ?: JSONArray()
        val budgetArr = o.getJSONArray("budgets")
        val catArr = o.getJSONArray("categories")
        val recArr = o.getJSONArray("recurring")
        val pendingArr = o.optJSONArray("pending") ?: JSONArray()
        val markArr = o.optJSONArray("daymarks") ?: JSONArray()
        val deletedArr = o.optJSONArray("deleted") ?: JSONArray()
        val historyArr = o.optJSONArray("history") ?: JSONArray()
        val groupArr = o.optJSONArray("groups") ?: JSONArray()
        val groupMemberArr = o.optJSONArray("groupMembers") ?: JSONArray()
        val groupDebtArr = o.optJSONArray("groupDebts") ?: JSONArray()
        val tripArr = o.optJSONArray("trips") ?: JSONArray()
        val tripMemberArr = o.optJSONArray("tripMembers") ?: JSONArray()
        val tripDebtArr = o.optJSONArray("tripDebts") ?: JSONArray()
        val cardCycleArr = o.optJSONArray("cardCycles") ?: JSONArray()
        val statementMetaArr = o.optJSONArray("statementMetas") ?: JSONArray()
        val commitmentArr = o.optJSONArray("commitments") ?: JSONArray()
        val dailyCapsArr = if (schema >= 10) o.optJSONArray("dailyCaps") ?: JSONArray() else JSONArray()
        val monthlyOnlyArr = if (schema >= 10) o.optJSONArray("monthlyOnly") ?: JSONArray() else JSONArray()
        val dailyLimitsArr = if (schema >= 11) o.optJSONArray("dailyLimits") ?: JSONArray() else JSONArray()
        val chartArr = o.optJSONArray("charts") ?: JSONArray()
        val insightChartArr = o.optJSONArray("insightCharts") ?: JSONArray()

        require(accArr.length() in 1..MAX_ACCOUNTS) { "Invalid account count in backup." }
        require(txnArr.length() <= MAX_TXNS) { "Backup exceeds maximum transaction count." }
        require(personArr.length() <= MAX_PERSONS) { "Backup exceeds maximum people count." }
        require(budgetArr.length() <= MAX_OTHER && dailyCapsArr.length() <= MAX_OTHER &&
            dailyLimitsArr.length() <= MAX_OTHER && monthlyOnlyArr.length() <= MAX_OTHER &&
            catArr.length() <= MAX_OTHER && recArr.length() <= MAX_OTHER &&
            pendingArr.length() <= MAX_OTHER && markArr.length() <= MAX_PERSONS) { "Backup exceeds allowed metadata limits." }
        require(chartArr.length() <= MAX_BACKUP_CHART_RECORDS) { "Backup exceeds chart limits." }
        require(insightChartArr.length() <= MAX_HEAD_CHARTS) { "Backup exceeds insight chart limits." }
        require(deletedArr.length() <= MAX_TXNS && historyArr.length() <= MAX_HISTORY) { "Backup exceeds local history limits." }
        require(groupArr.length() <= MAX_OTHER && groupMemberArr.length() <= MAX_TXNS && groupDebtArr.length() <= MAX_TXNS) { "Backup exceeds group limits." }
        require(tripArr.length() <= MAX_OTHER && tripMemberArr.length() <= MAX_TXNS && tripDebtArr.length() <= MAX_TXNS) { "Backup exceeds event limits." }
        require(cardCycleArr.length() <= MAX_OTHER && statementMetaArr.length() <= MAX_OTHER) { "Backup exceeds card limits." }
        require(commitmentArr.length() <= MAX_OTHER) { "Backup exceeds commitment limits." }

        val accs = (0 until accArr.length()).map { accArr.getJSONObject(it) }.map {
            val name = it.getString("name").trim()
            require(name.isNotEmpty() && name.length <= 100) { "Invalid account name." }
            Account(
                it.getLong("id"), name, accountType(it.getString("type")),
                requireFinite(it.getDouble("opening"), "openingBalance"), it.optInt("color", 0),
                it.optBoolean("archived", false), it.optBoolean("default", false)
            )
        }
        val accountIds = accs.map { it.id }.toSet()
        require(accs.count { it.isDefault } <= 1) { "Backup has more than one default account." }

        val persons = (0 until personArr.length()).map { personArr.getJSONObject(it) }.map {
            val name = it.getString("name").trim()
            require(name.isNotEmpty() && name.length <= 100) { "Invalid person name." }
            val photo = it.optString("photo", "")
            require(photo.isEmpty() || (photo.length <= 120 && photo.matches(Regex("[A-Za-z0-9._-]+")) && !photo.contains(".."))) {
                "Invalid person photo reference."
            }
            Person(it.getLong("id"), name, it.optString("rel", "").take(50), it.optString("phone", "").take(24),
                it.optString("note", "").take(300), photo)
        }
        val photos = HashMap<String, String>()
        val photoObj = o.optJSONObject("photos") ?: JSONObject()
        photoObj.keys().forEach { name ->
            require(name.length <= 120 && name.matches(Regex("[A-Za-z0-9._-]+")) && !name.contains("..")) {
                "Invalid person photo reference."
            }
            val b64 = photoObj.optString(name, "")
            val bytes = try { Base64.decode(b64, Base64.NO_WRAP) } catch (e: IllegalArgumentException) { null }
            require(bytes != null && bytes.isNotEmpty() && bytes.size <= 8_000_000) { "Invalid person photo in backup." }
            photos[name] = b64
        }
        val knownPersonIds = persons.map { it.id }.toSet()
        // A split share must never resurrect a person who is not in this backup.
        fun cleanItems(raw: String): String {
            val sp = parseSplit(raw) ?: return raw
            val kept = sp.shares.filterKeys { it == 0L || it in knownPersonIds }
            return if (kept.size == sp.shares.size) raw else attachSplit(raw, sp.copy(shares = kept))
        }

        fun stableItems(raw: String): String = try {
            JSONObject(raw).apply { remove("s") }.toString()
        } catch (_: Exception) { "" }

        /** Everything except share metadata must match across rows of one split. */
        fun splitFingerprint(
            type: String, date: Long, merchant: String, note: String, category: String,
            accountId: Long, toAccountId: Long?, tag: String, exclude: Boolean,
            routeFrom: String, routeTo: String, tripId: Long, items: String
        ) = listOf(type, date.toString(), merchant, note, category,
            accountId.toString(), toAccountId.toString(), tag, exclude.toString(),
            routeFrom, routeTo, tripId.toString(), stableItems(items)).joinToString("\u001f")

        val txns = (0 until txnArr.length()).map { txnArr.getJSONObject(it) }.map {
            val type = it.getString("type").trim().uppercase()
            require(type in TXN_TYPES) { "Invalid transaction type." }
            val amt = requireFinite(it.getDouble("amount"), "amount")
            require(amt >= 0.0) { "Negative transaction amount." }
            val owed = requireFinite(it.optDouble("owed", 0.0), "owed")
            require(owed >= 0.0 || (type in setOf("PERSON_IN", "PERSON_ADJ") && owed >= -amt)) { "Invalid owed amount." }
            require(owed <= amt) { "Owed exceeds transaction amount." }
            val date = it.getLong("date")
            require(date in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Transaction date out of valid range." }
            val accId = it.getLong("account")
            require(accId in accountIds || (type == "PERSON_ADJ" && accId == 0L)) { "Transaction references unknown account." }
            val toId = it.toOrNull("to")
            if (toId != null) require(toId in accountIds) { "Transfer references unknown destination account." }
            val pid = it.optLong("person", 0)
            require(pid == 0L || pid in knownPersonIds) { "Transaction references a missing person." }
            Txn(
                it.getLong("id"), type, amt, it.getString("merchant").take(120), it.getString("note").take(500), date,
                HeadsMath.cleanName(it.getString("category")), accId, toId, it.getString("tag").take(60), it.getBoolean("exclude"),
                it.optLong("created", 0).coerceIn(0L, MAX_EPOCH_MS), pid, owed,
                it.optString("from", "").take(100), it.optString("toPlace", "").take(100), cleanItems(it.optString("items", "").take(8_000)),
                it.optLong("trip", 0),
                it.optLong("commitment", 0).coerceAtLeast(0L),
                it.optBoolean("optOut", false),
                it.optBoolean("refund", false)
            )
        }

        // Daily caps never travel in budgets; older backups may still carry D| rows there.
        val budgets0 = (0 until budgetArr.length()).map { budgetArr.getJSONObject(it) }.map {
            val amt = requireFinite(it.getDouble("amount"), "budget")
            require(amt > 0.0) { "Budget amount must be positive." }
            Budget(HeadsMath.cleanName(it.getString("name")), amt)
        }.filterNot { it.name.startsWith(DAY_PREFIX) }

        val catsRaw = (0 until catArr.length()).map { idx -> idx to catArr.getJSONObject(idx) }.map { (idx, it) ->
            val kind = it.getString("kind").trim().uppercase()
            require(kind in CAT_KINDS) { "Invalid category kind." }
            val name = HeadsMath.cleanName(it.getString("name"))
            require(name.isNotEmpty()) { "Invalid head name." }
            // Legacy backups did not store head order, so their file order becomes the order.
            val order = it.optInt("order", idx).coerceIn(0, MAX_OTHER)
            val role = it.optString("role", BudgetRole.OPEN).uppercase()
                .takeIf { r -> r in setOf(BudgetRole.COMMITTED, BudgetRole.PLANNED, BudgetRole.OPEN) } ?: BudgetRole.OPEN
            Category(
                name, kind, it.optString("icon", "").take(32), order, it.optBoolean("hidden", false),
                budgetRole = role, dueDay = it.optInt("dueDay", 0).coerceIn(0, 31),
                budgetExcluded = it.optBoolean("excluded", false)
            )
        }
        // Before schema 9 a monthly cap lived only in budgets, so it becomes Planned again.
        val legacyCapNames = budgets0
            .filter { it.name != OVERALL && !it.name.startsWith(DAY_PREFIX) }
            .map { it.name }.toSet()
        val cats = if (schema >= 9) catsRaw else catsRaw.map { c ->
            if (c.kind == "EXPENSE" && c.name in legacyCapNames) c.copy(budgetRole = BudgetRole.PLANNED) else c
        }
        // A pre-schema-9 backup has no overall value. Seed one exactly like the upgrade does.
        val budgetsBase = if (schema < 9 && budgets0.none { it.name == OVERALL }) {
            val plannedSum = budgets0
                .filter { b -> b.name != OVERALL && !b.name.startsWith(DAY_PREFIX) }
                .sumOf { it.amount }
            val zone = java.time.ZoneId.systemDefault()
            val thisMonth = LocalDate.now().withDayOfMonth(1)
            val from = thisMonth.minusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val to = thisMonth.atStartOfDay(zone).toInstant().toEpochMilli()
            val openNames = cats.asSequence()
                .filter { it.kind == "EXPENSE" && it.budgetRole == BudgetRole.OPEN }
                .map { it.name }.toSet()
            val openSpend = txns.asSequence()
                .filter { it.type == "EXPENSE" && !it.excludeFromBudget && !it.isRefund && it.date in from until to && it.category in openNames }
                .sumOf { it.myAmount }
            val seeded = seedMonthlyBudget(null, plannedSum, openSpend)
            if (seeded > 0.0) budgets0 + Budget(OVERALL, seeded) else budgets0
        } else budgets0

        val expenseNames = cats.asSequence().filter { it.kind == "EXPENSE" }.map { it.name }.toSet()
        // Optional charts may mention a head removed since export; keep only real expense heads.
        val charts = parseBackupCharts(chartArr, expenseNames)
        val insightCharts = parseBackupInsightCharts(insightChartArr)
        // Schema 10 caps and Safe today choices; older backups have none and count every head.
        val dailyCaps = (0 until dailyCapsArr.length()).map { dailyCapsArr.getJSONObject(it) }.mapNotNull {
            val name = HeadsMath.cleanName(it.getString("name"))
            val amt = requireFinite(it.getDouble("amount"), "daily cap")
            require(amt > 0.0) { "Daily cap amount must be positive." }
            if (name in expenseNames) Budget(DAY_PREFIX + name, amt) else null
        }
        val budgets = budgetsBase + dailyCaps
        val monthlyOnly = (0 until monthlyOnlyArr.length())
            .map { monthlyOnlyArr.opt(it)?.toString().orEmpty() }
            .map { HeadsMath.cleanName(it) }
            .filter { it in expenseNames }
            .toSet()
        // Schema 11: per-head daily targets, kept by month so they stand until cleared.
        val dailyLimits = (0 until dailyLimitsArr.length()).map { dailyLimitsArr.getJSONObject(it) }.mapNotNull {
            val head = HeadsMath.cleanName(it.getString("head"))
            val month = it.getString("month")
            val amt = requireFinite(it.getDouble("amount"), "daily target")
            require(validDailyLimitMonth(month)) { "Invalid daily target month." }
            require(amt > 0.0 && amt <= 1_000_000_000.0) { "Daily target amount is out of range." }
            if (head in expenseNames) DailyLimit(head, month, amt) else null
        }.associateBy { it.head to it.month }.values.toList()

        val recs = (0 until recArr.length()).map { recArr.getJSONObject(it) }.map {
            val type = it.getString("type").trim().uppercase()
            val freq = it.getString("freq").trim().uppercase()
            require(type in REC_TYPES) { "Invalid recurring type." }
            require(freq in REC_FREQS) { "Invalid recurring frequency." }
            val amt = requireFinite(it.getDouble("amount"), "recurring amount")
            require(amt > 0.0) { "Recurring amount must be positive." }
            val accId = it.getLong("account")
            require(accId in accountIds) { "Recurring entry references unknown account." }
            val toId = it.toOrNull("to")
            if (toId != null) require(toId in accountIds) { "Recurring transfer references unknown account." }
            val nextDue = it.getLong("nextDue")
            require(nextDue in 946_684_800_000L..MAX_EPOCH_MS) { "Recurring nextDue out of valid range." }
            val pausedUntil = it.optLong("pausedUntil", 0L)
            require(pausedUntil == 0L || pausedUntil in 946_684_800_000L..MAX_EPOCH_MS) { "Recurring pause out of valid range." }
            Recurring(it.getLong("id"), type, amt, it.getString("merchant").take(120), it.getString("note").take(500),
                HeadsMath.cleanName(it.getString("category")), accId, toId, it.getString("tag").take(60), it.getBoolean("exclude"), freq, nextDue, pausedUntil)
        }

        val pending = (0 until pendingArr.length()).map { pendingArr.getJSONObject(it) }.map {
            val time = it.getLong("time")
            require(time in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Pending time out of valid range." }
            val accId = it.getLong("account")
            require(accId == 0L || accId in accountIds) { "Pending prompt references unknown account." }
            // Older backups may contain parsed notification text. Never bring it back.
            Pending(it.getLong("id"), time, it.getString("pkg").take(120), it.getString("label").take(160),
                accId, null, null)
        }

        val marks = (0 until markArr.length()).map { markArr.getJSONObject(it) }.map {
            val date = it.getLong("date")
            require(date in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Day mark out of valid range." }
            DayMark(date)
        }

        val deleted = (0 until deletedArr.length()).map { deletedArr.getJSONObject(it) }.map {
            val type = it.getString("type").trim().uppercase()
            require(type in TXN_TYPES) { "Invalid recycled transaction type." }
            val amt = requireFinite(it.getDouble("amount"), "recycled amount")
            require(amt >= 0.0) { "Negative recycled amount." }
            val owed = requireFinite(it.optDouble("owed", 0.0), "recycled owed")
            require(owed >= 0.0 || (type in setOf("PERSON_IN", "PERSON_ADJ") && owed >= -amt)) { "Invalid recycled owed amount." }
            require(owed <= amt) { "Recycled owed exceeds transaction amount." }
            val date = it.getLong("date")
            require(date in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Recycled transaction date out of range." }
            val accId = it.getLong("account")
            require(accId in accountIds || (type == "PERSON_ADJ" && accId == 0L)) { "Recycled transaction references unknown account." }
            val toId = it.toOrNull("to")
            if (toId != null) require(toId in accountIds) { "Recycled transfer references unknown destination." }
            val deletedAt = it.getLong("deletedAt")
            require(deletedAt in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Recycle timestamp out of range." }
            val pid = it.optLong("person", 0)
            require(pid == 0L || pid in knownPersonIds) { "Recycled transaction references a missing person." }
            DeletedTxn(
                it.getLong("id"), type, amt, it.getString("merchant").take(120), it.getString("note").take(500), date,
                HeadsMath.cleanName(it.getString("category")), accId, toId, it.getString("tag").take(60), it.getBoolean("exclude"),
                it.optLong("created", 0).coerceIn(0L, MAX_EPOCH_MS), pid,
                owed,
                it.optString("from", "").take(100), it.optString("toPlace", "").take(100), cleanItems(it.optString("items", "").take(8_000)), deletedAt,
                it.optLong("trip", 0),
                it.optLong("commitment", 0).coerceAtLeast(0L),
                it.optBoolean("optOut", false),
                it.optBoolean("refund", false)
            )
        }

        val history = (0 until historyArr.length()).map { historyArr.getJSONObject(it) }.map {
            val entity = it.getString("entity").take(30)
            val action = it.getString("action").take(30)
            require(entity.isNotBlank() && action.isNotBlank()) { "Invalid history entry." }
            val changedAt = it.getLong("changedAt")
            require(changedAt in MIN_EPOCH_MS..MAX_EPOCH_MS) { "History timestamp out of range." }
            ChangeHistory(it.getLong("id"), entity, it.getLong("entityId"), action, it.getString("payload").take(8_000), changedAt)
        }

        val personIds = persons.map { it.id }.toSet()
        val groups = (0 until groupArr.length()).map { groupArr.getJSONObject(it) }.map {
            val name = it.getString("name").trim()
            require(name.isNotEmpty() && name.length <= 80) { "Invalid group name." }
            val createdAt = it.getLong("createdAt")
            require(createdAt in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Group date out of range." }
            OccasionGroup(it.getLong("id"), name, it.optString("note", "").take(300), createdAt)
        }
        val groupIds = groups.map { it.id }.toSet()
        val groupMembers = (0 until groupMemberArr.length()).map { groupMemberArr.getJSONObject(it) }.map {
            val gid = it.getLong("group")
            val pid = it.getLong("person")
            require(gid in groupIds && pid in personIds) { "Group member references a missing row." }
            GroupMember(gid, pid)
        }
        val memberPairs = groupMembers.map { it.groupId to it.personId }.toSet()
        val groupDebts = (0 until groupDebtArr.length()).map { groupDebtArr.getJSONObject(it) }.map {
            val gid = it.getLong("group")
            val from = it.getLong("from")
            val to = it.getLong("to")
            require(gid in groupIds) { "Group debt references a missing group." }
            require(from != to && (from == 0L || from in personIds) && (to == 0L || to in personIds)) {
                "Group debt references a missing person."
            }
            if (from != 0L) require((gid to from) in memberPairs) { "Debtor is not in this group." }
            if (to != 0L) require((gid to to) in memberPairs) { "Creditor is not in this group." }
            val amount = requireFinite(it.getDouble("amount"), "group debt amount")
            require(amount > 0.0 && amount <= 1_000_000_000.0) { "Invalid group debt amount." }
            GroupDebt(it.getLong("id"), gid, from, to, amount, it.optBoolean("settled", false))
        }

        val trips = (0 until tripArr.length()).map { tripArr.getJSONObject(it) }.map {
            val name = it.getString("name").trim()
            require(name.isNotEmpty() && name.length <= 80) { "Invalid event name." }
            val start = it.getLong("start")
            val end = it.getLong("end")
            require(start in MIN_EPOCH_MS..MAX_EPOCH_MS && end in start..MAX_EPOCH_MS) { "Event dates out of range." }
            val budget = requireFinite(it.optDouble("budget", 0.0), "event budget")
            require(budget >= 0.0 && budget <= 1_000_000_000.0) { "Invalid event budget." }
            val spent = requireFinite(it.optDouble("spent", 0.0), "event spent")
            require(spent >= 0.0 && spent <= 1_000_000_000.0) { "Invalid event spent." }
            Trip(it.getLong("id"), name, it.optString("place", "").take(80), start, end, budget,
                it.optString("note", "").take(300), it.optBoolean("archived", false),
                it.optLong("created", 0L).coerceIn(0L, MAX_EPOCH_MS), spent)
        }
        val tripIds = trips.map { it.id }.toSet()
        val tripMembers = (0 until tripMemberArr.length()).map { tripMemberArr.getJSONObject(it) }.map {
            val tid = it.getLong("trip")
            val pid = it.getLong("person")
            require(tid in tripIds && (pid == 0L || pid in personIds)) { "Event member references a missing row." }
            TripMember(tid, pid)
        }
        val tripMemberPairs = tripMembers.map { it.tripId to it.personId }.toSet()
        val tripDebts = (0 until tripDebtArr.length()).map { tripDebtArr.getJSONObject(it) }.map {
            val tid = it.getLong("trip")
            val from = it.getLong("from")
            val to = it.getLong("to")
            require(tid in tripIds) { "Event debt references a missing event." }
            require(from != to && (from == 0L || from in personIds) && (to == 0L || to in personIds)) {
                "Event debt references a missing person."
            }
            if (from != 0L) require((tid to from) in tripMemberPairs) { "Event debtor is not in this event." }
            if (to != 0L) require((tid to to) in tripMemberPairs) { "Event creditor is not in this event." }
            val amount = requireFinite(it.getDouble("amount"), "event debt amount")
            require(amount > 0.0 && amount <= 1_000_000_000.0) { "Invalid event debt amount." }
            TripDebt(it.getLong("id"), tid, from, to, amount, it.optBoolean("settled", false),
                it.optString("note", "").take(200), it.optLong("created", 0L).coerceIn(0L, MAX_EPOCH_MS))
        }
        // Older backups have no trips, so every legacy link is zero and passes this check.
        require(txns.all { it.tripId == 0L || it.tripId in tripIds }) { "Transaction references a missing event." }
        require(deleted.all { it.tripId == 0L || it.tripId in tripIds }) { "Recycled transaction references a missing event." }

        val cardIds = accs.filter { it.type == "CARD" }.map { it.id }.toSet()
        val cardCycles = (0 until cardCycleArr.length()).map { cardCycleArr.getJSONObject(it) }.map {
            val account = it.getLong("account")
            require(account in cardIds) { "Card cycle references a missing card." }
            val from = it.getLong("from")
            require(from in MIN_EPOCH_MS..MAX_EPOCH_MS) { "Card cycle date out of range." }
            val day = it.getInt("statementDay")
            require(day in 1..31) { "Invalid statement day." }
            val rule = it.optString("dueRule", CardCycleMath.DAYS_AFTER)
            require(rule == CardCycleMath.DAY_OF_MONTH || rule == CardCycleMath.DAYS_AFTER) { "Invalid due rule." }
            val value = it.optInt("dueValue", 20)
            require(value in (if (rule == CardCycleMath.DAY_OF_MONTH) 1 else 0)..(if (rule == CardCycleMath.DAY_OF_MONTH) 31 else 60)) {
                "Invalid due value."
            }
            CardCycleSetting(
                account, from, day, rule, value,
                it.optBoolean("notify", false), it.optInt("notifyDays", 3).coerceIn(0, 60)
            )
        }
        val statementMetas = (0 until statementMetaArr.length()).map { statementMetaArr.getJSONObject(it) }.map {
            val account = it.getLong("account")
            require(account in cardIds) { "Statement metadata references a missing card." }
            val end = it.getLong("end")
            require(end in 1..MAX_EPOCH_MS) { "Statement date out of range." }
            val minimum = if (it.isNull("minimum")) null else {
                val v = requireFinite(it.getDouble("minimum"), "minimum due")
                require(v > 0.0 && v <= 1_000_000_000.0) { "Invalid minimum due." }
                v
            }
            StatementMeta(account, end, minimum)
        }
        val commitments = (0 until commitmentArr.length()).map { commitmentArr.getJSONObject(it) }.map {
            val name = HeadsMath.cleanName(it.getString("name"))
            require(name.isNotEmpty()) { "Invalid commitment head." }
            val month = it.optString("month", "")
            require(month.matches(Regex("\\d{4}-\\d{2}"))) { "Invalid commitment month." }
            val amount = requireFinite(it.getDouble("amount"), "commitment amount")
            require(amount > 0.0 && amount <= 1_000_000_000.0) { "Invalid commitment amount." }
            Commitment(
                it.getLong("id"), name, month, amount,
                it.optInt("dueDay", 0).coerceIn(0, 31),
                it.optLong("created", 0L).coerceIn(0L, MAX_EPOCH_MS)
            )
        }

        fun requireUnique(ids: List<Long>, label: String) {
            require(ids.size == ids.toSet().size) { "Duplicate $label id in backup." }
        }
        requireUnique(accs.map { it.id }, "account")
        requireUnique(txns.map { it.id }, "transaction")
        requireUnique(persons.map { it.id }, "person")
        requireUnique(recs.map { it.id }, "recurring")
        requireUnique(pending.map { it.id }, "pending")
        requireUnique(deleted.map { it.id }, "recycled transaction")
        requireUnique(history.map { it.id }, "history")
        requireUnique(groups.map { it.id }, "group")
        requireUnique(groupDebts.map { it.id }, "group debt")
        requireUnique(trips.map { it.id }, "event")
        requireUnique(tripDebts.map { it.id }, "event debt")
        require(groupMembers.map { it.groupId to it.personId }.toSet().size == groupMembers.size) { "Duplicate group member in backup." }
        require(tripMemberPairs.size == tripMembers.size) { "Duplicate event member in backup." }
        require(budgets.map { it.name }.toSet().size == budgets.size) { "Duplicate budget name in backup." }
        require(cats.map { it.name to it.kind }.toSet().size == cats.size) { "Duplicate head in backup." }
        require(marks.map { it.date }.toSet().size == marks.size) { "Duplicate day mark in backup." }
        require(cardCycles.map { it.accountId to it.effectiveFrom }.toSet().size == cardCycles.size) { "Duplicate card cycle in backup." }
        require(statementMetas.map { it.accountId to it.periodEnd }.toSet().size == statementMetas.size) { "Duplicate statement metadata in backup." }
        requireUnique(commitments.map { it.id }, "commitment")
        require(commitments.map { it.name to it.month }.toSet().size == commitments.size) { "Duplicate commitment in backup." }
        require((txns.map { it.id }.toSet() intersect deleted.map { it.id }.toSet()).isEmpty()) {
            "Transaction id is also used in the recycle bin."
        }

        fun fp(t: Txn) = splitFingerprint(t.type, t.date, t.merchant, t.note, t.category,
            t.accountId, t.toAccountId, t.tag, t.excludeFromBudget, t.routeFrom, t.routeTo, t.tripId, t.items)
        fun fp(t: DeletedTxn) = splitFingerprint(t.type, t.date, t.merchant, t.note, t.category,
            t.accountId, t.toAccountId, t.tag, t.excludeFromBudget, t.routeFrom, t.routeTo, t.tripId, t.items)
        /** Each row is (group id, row id, person id); named people must be unique. Multiple You rows are valid after a person is removed. */
        fun validateSplits(rows: List<Triple<Long, Long, Long>>, fingerprint: (Long) -> String, label: String): Set<Long> {
            val byGroup = rows.groupBy { it.first }
            byGroup.forEach { (_, members) ->
                val named = members.map { it.third }.filter { it != 0L }
                require(named.toSet().size == named.size) {
                    "Duplicate person in $label split."
                }
                val first = fingerprint(members.first().second)
                require(members.all { fingerprint(it.second) == first }) {
                    "$label split rows do not describe the same bill."
                }
            }
            return byGroup.keys
        }
        val txnById = txns.associateBy { it.id }
        val deletedById = deleted.associateBy { it.id }
        val liveSplitIds = validateSplits(
            txns.mapNotNull { t -> parseSplit(t.items)?.let { Triple(it.groupId, t.id, t.personId) } },
            { id -> fp(txnById.getValue(id)) }, "ledger"
        )
        val binnedSplitIds = validateSplits(
            deleted.mapNotNull { t -> parseSplit(t.items)?.let { Triple(it.groupId, t.id, t.personId) } },
            { id -> fp(deletedById.getValue(id)) }, "recycled"
        )
        require((liveSplitIds intersect binnedSplitIds).isEmpty()) {
            "A split exists in both the ledger and the recycle bin."
        }
        // A live consolidated row may supersede an old group, but that old group must not
        // also still be live. Recycled old rows are allowed; restore clears them safely.
        val liveSuperseded = txns.mapNotNull { parseSplit(it.items)?.supersedes?.takeIf { it != 0L } }.toSet()
        require((liveSplitIds intersect liveSuperseded).isEmpty()) {
            "A superseded split is still in the ledger."
        }

        return ParsedBackup(o.optLong("exportedAt", 0L), accs, txns, persons, budgets, cats, recs, pending, marks,
            deleted, history, groups, groupMembers, groupDebts, trips, tripMembers, tripDebts,
            cardCycles, statementMetas, commitments, monthlyOnly, dailyLimits, photos, charts, insightCharts)
    }

    /** Validate and summarise before asking the user to confirm a restore. */
    fun preview(rawJson: String, passphrase: String? = null): BackupPreview {
        val b = parse(rawJson, passphrase)
        return BackupPreview(b.exportedAt, b.accounts.size, b.txns.size, b.persons.size,
            b.budgets.size, b.cats.size, b.recs.size, b.pending.size, b.dayMarks.size,
            b.deleted.size, b.history.size, b.groups.size, b.trips.size)
    }

    /** Replaces everything with the backup's contents. Supports encrypted and legacy plaintext backups. */
    suspend fun restore(db: AppDatabase, rawJson: String, passphrase: String? = null, c: Context? = null): Int = withContext(Dispatchers.IO) {
        val b = parse(rawJson, passphrase)
        val d = db.dao()
        val referencedPhotos = b.persons.map { it.photoUri }.filter { it.isNotBlank() }.toSet()
        // Decode and stage photos before touching the database, then install only after the
        // replacement commits. A failed restore leaves the old data and old photos untouched.
        val stageDir = c?.let { File(it.cacheDir, "restore-photos").apply { deleteRecursively(); mkdirs() } }
        val stagedNames = mutableListOf<String>()
        try {
            if (stageDir != null) {
                b.photos.forEach { (name, b64) ->
                    if (shouldInstallRestoredPhoto(name, referencedPhotos)) {
                        val bytes = Base64.decode(b64, Base64.NO_WRAP)
                        File(stageDir, name).writeBytes(bytes)
                        stagedNames += name
                    }
                }
            }
            db.withTransaction {
                d.clearTxns(); d.clearPersons(); d.clearRecurring(); d.clearAccounts(); d.clearBudgets()
                d.clearCategories(); d.clearPending(); d.clearDayMarks(); d.clearDeletedTxnsAll(); d.clearHistory()
                d.clearGroupDebts(); d.clearGroupMembers(); d.clearGroups()
                d.clearTripDebts(); d.clearTripMembers(); d.clearTrips()
                d.clearAllCardCycleSettings(); d.clearAllStatementMetas(); d.clearCommitments()
                d.clearDailyLimits()
                b.accounts.forEach { d.insertAccount(it) }
                b.txns.forEach { d.insert(it) }
                b.budgets.forEach { d.upsertBudget(it) }
                b.cats.forEach { d.insertCategory(it) }
                b.recs.forEach { d.insertRecurring(it) }
                b.persons.forEach { d.insertPerson(it) }
                b.pending.forEach { d.insertPending(it) }
                b.dayMarks.forEach { d.insertMark(it) }
                b.deleted.forEach { d.insertDeletedTxn(it) }
                b.history.forEach { d.insertChange(it) }
                d.pruneHistory(HISTORY_KEEP)
                b.groups.forEach { d.insertGroup(it) }
                b.groupMembers.forEach { d.insertGroupMember(it) }
                b.groupDebts.forEach { d.insertGroupDebt(it) }
                b.trips.forEach { d.insertTrip(it) }
                b.tripMembers.forEach { d.insertTripMember(it) }
                b.tripDebts.forEach { d.insertTripDebt(it) }
                b.cardCycles.forEach { d.upsertCardCycleSetting(it) }
                b.statementMetas.forEach { d.upsertStatementMeta(it) }
                b.commitments.forEach {
                    runCatching { d.insertCommitment(it) }
                        .onFailure { _ -> d.upsertCommitment(it) }
                }
                b.dailyLimits.forEach { d.upsertDailyLimit(it) }
            }
            if (c != null && stageDir != null) {
                stagedNames.forEach { name ->
                    runCatching {
                        val src = File(stageDir, name)
                        val dst = File(c.filesDir, name)
                        if (!src.renameTo(dst)) src.copyTo(dst, overwrite = true)
                    }
                }
                runCatching {
                    val oldFiles = c.filesDir.listFiles().orEmpty().filter { it.isFile }.map { it.name }
                    unreferencedPersonPhotos(oldFiles, referencedPhotos)
                        .forEach { File(c.filesDir, it).delete() }
                }
            }
            if (c != null) {
                ReminderNotifier.cancelAllPromptNotices(c)
                AppPrefs.get(c).reconcileAfterRestore(
                    monthlyOnly = b.monthlyOnly,
                    accountIds = b.accounts.map { it.id }.toSet(),
                    txnIds = b.txns.map { it.id }.toSet(),
                    insightKeys = b.txns.map { insightHideKey(it) }.toSet(),
                    charts = b.charts,
                    insightCharts = b.insightCharts
                )
            }
        } finally {
            stageDir?.deleteRecursively()
        }
        b.txns.size
    }

    /**
     * App-private snapshot taken before every restore. It does not depend on a folder or
     * passphrase, so a restore can never replace data without leaving a recovery path.
     * The snapshot is plaintext, so it expires: the newest [SAFETY_KEEP] copies are kept for
     * at most [SAFETY_KEEP_DAYS] days, and anything older is deleted.
     */
    suspend fun makeSafetyCopy(c: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(c.filesDir, "restore-safety").apply { mkdirs() }
            val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").format(LocalDateTime.now())
            val file = File(dir, "before_restore_${stamp}_${System.currentTimeMillis() % 1000}.json")
            try {
                file.writeText(toJson(AppDatabase.get(c), c), Charsets.UTF_8)
            } catch (e: Exception) {
                runCatching { file.delete() }
                throw e
            }
            runCatching { pruneSafetyCopiesNow(dir) } // cleanup must never block a restore
            true
        }.getOrDefault(false)
    }

    /** Deletes expired or surplus plaintext pre-restore snapshots. Returns the number removed. */
    suspend fun pruneSafetyCopies(c: Context): Int = withContext(Dispatchers.IO) {
        runCatching { pruneSafetyCopiesNow(File(c.filesDir, "restore-safety")) }.getOrDefault(0)
    }

    private fun pruneSafetyCopiesNow(dir: File): Int {
        if (!dir.isDirectory) return 0
        val cutoff = System.currentTimeMillis() - SAFETY_KEEP_DAYS * DAY_MS
        val snapshots = dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith("before_restore_") && it.name.endsWith(".json") }
            .sortedByDescending { it.lastModified() }
        var removed = 0
        snapshots.forEachIndexed { index, f ->
            if ((index >= SAFETY_KEEP || f.lastModified() < cutoff) && f.delete()) removed++
        }
        return removed
    }

    enum class BackupStatus { OK, NO_FOLDER, NO_PASSPHRASE, FAILED }

    suspend fun backupToFolder(c: Context): BackupStatus = withContext(Dispatchers.IO) {
        val p = AppPrefs.get(c)
        val uriS = p.backupUri.value
        if (uriS.isBlank()) return@withContext BackupStatus.NO_FOLDER
        val pass = p.getBackupPassphrase() ?: return@withContext BackupStatus.NO_PASSPHRASE
        try {
            val dir = DocumentFile.fromTreeUri(c, Uri.parse(uriS)) ?: return@withContext BackupStatus.FAILED
            val plainJson = toJson(AppDatabase.get(c), c)
            val encryptedJson = encrypt(plainJson, pass)
            val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").format(LocalDateTime.now())
            val name = "arthak_backup_${stamp}_${System.currentTimeMillis() % 1000}.json"
            val f = dir.createFile("application/json", name) ?: return@withContext BackupStatus.FAILED
            try {
                c.contentResolver.openOutputStream(f.uri, "w")?.use { it.write(encryptedJson.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("Could not open backup file for writing.")
            } catch (e: Exception) {
                runCatching { f.delete() }
                throw e
            }
            // Only prune files this app created and tracked - never touch unrelated user files.
            p.addBackupFile(f.uri.toString())
            p.pruneBackupFiles().forEach { tracked ->
                DocumentFile.fromSingleUri(c, Uri.parse(tracked))?.delete()
            }
            p.setLastBackup(System.currentTimeMillis())
            BackupStatus.OK
        } catch (e: Exception) {
            BackupStatus.FAILED
        }
    }
}

class BackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val status = BackupManager.backupToFolder(applicationContext)
        if (status != BackupManager.BackupStatus.OK) ReminderNotifier.backupFailed(applicationContext)
        return if (status == BackupManager.BackupStatus.OK) Result.success() else Result.failure()
    }
}

object BackupScheduler {
    private const val NAME = "auto-backup"
    fun sync(c: Context) {
        val wm = WorkManager.getInstance(c)
        val p = AppPrefs.get(c)
        if (p.autoBackup.value && p.backupUri.value.isNotBlank() && p.hasBackupPassphrase.value) {
            wm.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).build()
            )
        } else wm.cancelUniqueWork(NAME)
    }
}
