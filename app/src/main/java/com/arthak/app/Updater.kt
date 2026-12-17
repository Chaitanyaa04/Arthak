package com.arthak.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val tag: String, val notes: String, val apkUrl: String, val size: Long,
    val prerelease: Boolean = false
)

sealed class UpdState {
    object Idle : UpdState()
    object Checking : UpdState()
    object UpToDate : UpdState()
    data class Available(val info: UpdateInfo) : UpdState()
    data class Downloading(val pct: Int) : UpdState()
    object Installing : UpdState()
    data class Error(val msg: String) : UpdState()
}

/**
 * Checks the GitHub Releases of your repo and installs the new APK through Android's own installer.
 * The ONLY network use in the app. Nothing about you or your data is ever sent.
 */
object Updater {
    val state = MutableStateFlow<UpdState>(UpdState.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkJob: Job? = null

    private const val MAX_API_BYTES = 2 * 1024 * 1024
    private const val MAX_APK_BYTES = 100L * 1024 * 1024
    private const val MAX_REDIRECTS = 5

    /** Only strict owner/name strings (without path traversal segments) are accepted. */
    private val REPO_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,99}/[A-Za-z0-9][A-Za-z0-9_.-]{0,99}$")

    fun isValidRepo(r: String): Boolean {
        val t = r.trim()
        if (!REPO_REGEX.matches(t) || t.contains("..")) return false
        val parts = t.split("/")
        return parts.size == 2 && parts.none { it == "." || it == ".." || it.endsWith(".") }
    }

    /** Pinned to the repository this build came from; a saved preference can never redirect code updates. */
    fun repo(): String = BuildConfig.GITHUB_REPO.trim().let { r ->
        if (isValidRepo(r) && !r.startsWith("YOUR_USER")) r else ""
    }

    fun isNewer(tag: String, current: String): Boolean = Version.isNewer(tag, current)

    /** The fixed-name "latest" asset is for friends; updates always use the tag-matched APK. */
    private fun expectedAssetName(tag: String): String? {
        val t = tag.trim()
        val core = when {
            t.startsWith("dev-", true) -> t.substring(4)
            t.startsWith("v", true) -> t.substring(1)
            else -> return null
        }
        if (!core.matches(Regex("^\\d+\\.\\d+\\.\\d+$"))) return null
        return "Arthak-$core.apk"
    }

    private fun parseRelease(o: JSONObject): UpdateInfo? {
        if (o.optBoolean("draft", false)) return null
        val tag = o.optString("tag_name")
        val assetName = expectedAssetName(tag) ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        var url = ""; var size = 0L
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (!a.optString("name").equals(assetName, true)) continue
            val dl = a.optString("browser_download_url")
            // Only ever download from GitHub's own hosts, over HTTPS.
            if (!isTrustedDownloadUrl(dl)) continue
            url = dl; size = a.optLong("size"); break
        }
        return if (url.isEmpty()) null
        else UpdateInfo(tag, o.optString("body"), url, size, o.optBoolean("prerelease", false))
    }

    /** GitHub answers a renamed repository with a 301 to its numeric id; follow only safe API hops. */
    private fun isTrustedApiUrl(u: String): Boolean = runCatching {
        val uri = URI(u)
        uri.scheme == "https" && uri.userInfo == null && uri.host?.lowercase() == "api.github.com"
    }.getOrDefault(false)

    private fun readJsonBody(initialUrl: String): String {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            if (!isTrustedApiUrl(currentUrl)) throw SecurityException("Update source is not a trusted GitHub API host.")
            val conn = URL(currentUrl).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000; conn.readTimeout = 15_000
                conn.instanceFollowRedirects = false   // follow only validated api.github.com hops
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "Arthak")
                val code = conn.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                    if (loc.isNullOrBlank()) throw IllegalStateException("GitHub API redirect missing Location header.")
                    currentUrl = URI(currentUrl).resolve(loc).toString()
                } else if (code == HttpURLConnection.HTTP_OK) {
                    return conn.inputStream.use { readTextBounded(it, MAX_API_BYTES) }
                } else {
                    throw IllegalStateException("GitHub answered $code. Is the repository public and does it have a release?")
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects while checking for updates.")
    }

    /** Developer channel sees tagged dev builds and stable releases, ordered by version not publish time. */
    suspend fun fetchReleases(c: Context, channel: String = Version.CHANNEL_NORMAL, max: Int = 20): List<UpdateInfo> = withContext(Dispatchers.IO) {
        val r = repo()
        if (!isValidRepo(r) || r.startsWith("YOUR_USER")) return@withContext emptyList()
        val limit = max.coerceIn(1, 100)
        val releases = JSONArray(readJsonBody("https://api.github.com/repos/$r/releases?per_page=$limit"))
        val out = ArrayList<UpdateInfo>(releases.length())
        for (i in 0 until releases.length()) {
            val info = parseRelease(releases.getJSONObject(i)) ?: continue
            if (channel != Version.CHANNEL_DEVELOPER && !Version.isStableRelease(info.tag, info.prerelease)) continue
            out.add(info)
        }
        out.sortWith { a, b -> when {
            Version.isNewer(a.tag, b.tag) -> -1
            Version.isNewer(b.tag, a.tag) -> 1
            else -> 0
        } }
        out
    }

    /**
     * Normal users must not miss a stable release just because many dev builds fill the list.
     * GitHub's /releases/latest endpoint ignores prereleases, so it is the reliable source.
     */
    suspend fun fetchLatest(c: Context, channel: String = Version.CHANNEL_NORMAL): UpdateInfo? = withContext(Dispatchers.IO) {
        val r = repo()
        if (!isValidRepo(r) || r.startsWith("YOUR_USER")) return@withContext null
        if (channel == Version.CHANNEL_DEVELOPER) {
            return@withContext fetchReleases(c, channel, 20).firstOrNull()
        }
        val info = parseRelease(JSONObject(readJsonBody("https://api.github.com/repos/$r/releases/latest")))
            ?: return@withContext null
        if (Version.isStableRelease(info.tag, info.prerelease)) info else null
    }

    fun canOffer(info: UpdateInfo?, channel: String, current: String): Boolean =
        info != null && isNewer(info.tag, current) &&
            (channel == Version.CHANNEL_DEVELOPER || Version.isStableRelease(info.tag, info.prerelease))

    private val TRUSTED_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    internal fun isTrustedDownloadUrl(u: String): Boolean = runCatching {
        val uri = URI(u)
        uri.scheme == "https" && uri.userInfo == null && uri.host?.lowercase() in TRUSTED_HOSTS
    }.getOrDefault(false)

    /** Opens an HTTPS connection to a trusted GitHub host, validating every redirect hop against the allowlist. */
    private fun openTrustedDownload(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            if (!isTrustedDownloadUrl(currentUrl)) throw SecurityException("Update source is not a trusted GitHub host.")
            val conn = URL(currentUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Arthak")
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header.")
                currentUrl = URI(currentUrl).resolve(loc).toString()
            } else if (code == HttpURLConnection.HTTP_OK) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("Download failed with HTTP $code.")
            }
        }
        throw IllegalStateException("Too many redirects while downloading update.")
    }

    /** Checks and updates app state + the cached "latest version". Safe to call often. */
    fun check(c: Context, manual: Boolean = false) {
        checkJob?.cancel()
        val app = c.applicationContext
        checkJob = scope.launch {
            val p = AppPrefs.get(app)
            if (manual) state.value = UpdState.Checking
            try {
                val channel = p.updateChannel.value
                val info = fetchLatest(app, channel)
                if (p.updateChannel.value != channel) return@launch   // a newer check superseded this one
                p.setLastUpdateCheck(System.currentTimeMillis())
                if (info != null && canOffer(info, channel, BuildConfig.VERSION_NAME)) {
                    p.setLatestTag(info.tag); state.value = UpdState.Available(info)
                } else {
                    p.setLatestTag(""); state.value = if (manual) UpdState.UpToDate else UpdState.Idle
                }
            } catch (e: Exception) {
                if (manual) state.value = UpdState.Error(e.message ?: "Couldn't check for updates")
                else { p.setLatestTag(""); state.value = UpdState.Idle }
            }
        }
    }

    fun downloadAndInstall(c: Context, info: UpdateInfo) {
        val app = c.applicationContext
        if (!Perms.canInstallApps(app)) {
            val opened = app.openSafely(Perms.installSettings(app)) { msg -> state.value = UpdState.Error(msg) }
            if (!opened) return
            state.value = UpdState.Error("Allow “Install unknown apps” for Arthak, then tap Update again.")
            return
        }
        scope.launch {
            var file: File? = null
            var conn: HttpURLConnection? = null
            try {
                state.value = UpdState.Downloading(0)
                val dir = File(app.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                // Use a fixed local filename so remote tag strings can never influence filesystem paths.
                file = File(dir, "update.apk")
                if (!isTrustedDownloadUrl(info.apkUrl)) {
                    state.value = UpdState.Error("Update source is not a trusted GitHub host.")
                    return@launch
                }
                conn = openTrustedDownload(info.apkUrl)
                val declared = conn.contentLengthLong
                if (declared > MAX_APK_BYTES) {
                    state.value = UpdState.Error("Update file is larger than allowed.")
                    return@launch
                }
                val total = declared.takeIf { it > 0 } ?: info.size
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var last = -1
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            done += n
                            if (done > MAX_APK_BYTES) throw IllegalStateException("Update exceeds maximum allowed size.")
                            out.write(buf, 0, n)
                            if (total > 0) {
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != last) { last = pct; state.value = UpdState.Downloading(pct) }
                            }
                        }
                    }
                }
                state.value = UpdState.Installing
                if (!signerMatchesInstalled(app, file)) {
                    state.value = UpdState.Error("This update does not match Arthak's package or signing key. Refusing to install.")
                    file.delete()
                    return@launch
                }
                install(app, file)
            } catch (e: Exception) {
                file?.delete()
                state.value = UpdState.Error("Download failed: ${e.message}")
            } finally {
                // Bytes are already inside the installer session; never leave a stale APK in cache.
                file?.delete()
                conn?.disconnect()
            }
        }
    }

    private fun certDigests(info: android.content.pm.PackageInfo?): Set<String>? {
        val signers = info?.signingInfo?.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: return null
        val md = MessageDigest.getInstance("SHA-256")
        return signers.map { s ->
            md.reset()
            md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /**
     * Strict package + certificate pinning plus a version-code floor: the downloaded APK must
     * have the same package, identical SHA-256 signing certificates and a HIGHER Android
     * version code than the installed app. A fake release tag can never roll back code.
     * Always fails CLOSED on any read error across all supported Android versions (API 30+).
     */
    private fun signerMatchesInstalled(c: Context, apk: File): Boolean {
        val pm = c.packageManager
        val currentInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(c.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }
        }.getOrNull() ?: return false

        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            }
        }.getOrNull() ?: return false

        if (archiveInfo.packageName != c.packageName) return false
        if (archiveInfo.longVersionCode <= currentInfo.longVersionCode) return false

        val currentCerts = certDigests(currentInfo) ?: return false
        val newCerts = certDigests(archiveInfo) ?: return false
        return currentCerts.isNotEmpty() && currentCerts == newCerts
    }

    private fun install(c: Context, file: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        // USER_ACTION_REQUIRED (the default): Android always shows its confirmation screen before installing.
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            file.inputStream().use { input -> s.openWrite("update", 0, file.length()).use { out -> input.copyTo(out); s.fsync(out) } }
            val cb = PendingIntent.getBroadcast(
                c, id, Intent(c, InstallResultReceiver::class.java).setPackage(c.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            s.commit(cb.intentSender)
        }
    }
}

/** Receives the installer's verdict; shows Android's confirmation screen when it asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.let { prompt ->
                    runCatching { c.startActivity(prompt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { Updater.state.value = UpdState.Error("Couldn't open Android's install confirmation.") }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.state.value = UpdState.Idle
            else -> Updater.state.value = UpdState.Error(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed")
        }
    }
}

class UpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val p = AppPrefs.get(applicationContext)
        if (!p.updateCheck.value) return Result.success()
        try {
            val channel = p.updateChannel.value
            val offered = if (channel == Version.CHANNEL_DEVELOPER) {
                Updater.fetchReleases(applicationContext, channel, 20)
                    .filter { Updater.canOffer(it, channel, BuildConfig.VERSION_NAME) }
            } else {
                listOfNotNull(Updater.fetchLatest(applicationContext, channel))
                    .filter { Updater.canOffer(it, channel, BuildConfig.VERSION_NAME) }
            }
            p.setLastUpdateCheck(System.currentTimeMillis())
            if (offered.isEmpty()) {
                p.setLatestTag("")
            } else {
                p.setLatestTag(offered.first().tag)
                val seen = p.seenUpdateTags.value + setOfNotNull(p.notifiedTag.value.takeIf { it.isNotBlank() })
                val unseen = offered.filterNot { it.tag in seen }
                // Oldest first, so the newest announcement stays on top of the shade.
                unseen.asReversed().forEach { info ->
                    ReminderNotifier.updateAvailable(applicationContext, info.tag)
                }
                if (unseen.isNotEmpty()) {
                    p.setNotifiedTag(offered.first().tag)
                    p.markUpdateSeen(unseen.map { it.tag }.toSet())
                }
            }
        } catch (e: Exception) { return Result.retry() }
        return Result.success()
    }
}

object UpdateScheduler {
    fun sync(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (AppPrefs.get(c).updateCheck.value)
            wm.enqueueUniquePeriodicWork("update-check", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS).build())
        else wm.cancelUniqueWork("update-check")
    }
}
