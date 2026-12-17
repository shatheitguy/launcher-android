package com.shatheitguy.launcher.data

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.pm.PackageInstaller
import android.os.Build
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.shatheitguy.launcher.BuildConfig
import com.shatheitguy.launcher.core.Versions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Software Update: Home's releases come from its own GitHub repository; the APK downloads into
 * Home's cache and Home installs it itself. On Android 12 and later no confirmation is needed once
 * Home has installed itself one time; before that (or on older Android) Android asks you to confirm.
 * Nothing is sent but the requests to GitHub.
 */
object Updater {
    const val REPO = "shatheitguy/launcher-android"
    const val WEBSITE = "https://shatheitguy.github.io/launcher-android/"
    const val SOURCE = "https://github.com/$REPO"

    data class Asset(val name: String, val url: String, val size: Long)
    data class Release(val version: String, val notes: String, val apk: Asset?, val page: String)

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HomeLauncher-Updater")
            setRequestProperty("Accept", "application/vnd.github+json")
        }

    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        val api = runCatching { fromApi() }
        api.getOrNull() ?: runCatching { fromWeb() }.getOrElse { throw friendly(api.exceptionOrNull() ?: it) }
    }

    private fun fromApi(): Release {
        val c = open("https://api.github.com/repos/$REPO/releases/latest")
        try {
            if (c.responseCode != 200) error("GitHub returned ${c.responseCode}.")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val arr = o.optJSONArray("assets")
            var apk: Asset? = null
            if (arr != null) for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                val name = a.getString("name")
                if (apk == null && name.endsWith(".apk")) apk = Asset(name, a.getString("browser_download_url"), a.optLong("size"))
            }
            return Release(o.optString("tag_name").removePrefix("v"), o.optString("body"), apk, o.optString("html_url"))
        } finally {
            c.disconnect()
        }
    }

    /** When api.github.com is blocked (some networks and DNS filters do), read the release page's redirect. */
    private fun fromWeb(): Release {
        val c = open("https://github.com/$REPO/releases/latest")
        c.instanceFollowRedirects = false
        c.requestMethod = "HEAD"
        val location = try { c.responseCode; c.getHeaderField("Location") ?: error("No release found.") } finally { c.disconnect() }
        val tag = location.substringAfterLast("/tag/", "").ifBlank { error("No release found.") }
        val version = tag.removePrefix("v")
        val name = "Home-$version.apk"
        val url = "https://github.com/$REPO/releases/download/$tag/$name"
        val h = open(url)
        h.requestMethod = "HEAD"
        val size = try { if (h.responseCode !in 200..299) error("The update file is missing."); h.contentLengthLong } finally { h.disconnect() }
        return Release(version, "", Asset(name, url, size.coerceAtLeast(0)), location)
    }

    fun friendly(e: Throwable): Exception = Exception(
        when (e) {
            is java.net.UnknownHostException -> "Can't reach GitHub. Check that you're online. If you use Private DNS or an ad blocker, allow github.com."
            is java.net.SocketTimeoutException -> "GitHub took too long to answer. Try again."
            is javax.net.ssl.SSLException -> "A secure connection to GitHub couldn't be made. Check the date and time."
            else -> e.message ?: "Couldn't check for updates."
        },
        e,
    )

    suspend fun download(ctx: Context, asset: Asset, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "${asset.name}.part")
        val c = open(asset.url)
        c.setRequestProperty("Accept", "application/octet-stream")
        try {
            if (c.responseCode !in 200..299) error("Download failed (${c.responseCode}).")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: asset.size
            c.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0 && done - last > 96 * 1024) {
                            last = done
                            val f = (done.toFloat() / total).coerceIn(0f, 1f)
                            withContext(Dispatchers.Main) { progress(f) }
                        }
                    }
                }
            }
            if (asset.size > 0 && part.length() != asset.size) error("The download was incomplete. Try again.")
            val apk = File(dir, asset.name)
            check(part.renameTo(apk)) { "Couldn't save the update." }
            apk
        } finally {
            c.disconnect()
        }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun askInstallPermission(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Installs the update through Android's package installer, asking for no confirmation where
     * Android allows it. Slow (copies the file): call off the main thread. Falls back to
     * Android's install screen if a session can't be made.
     */
    fun install(ctx: Context, apk: File) {
        val viaSession = runCatching { installSession(ctx, apk) }.isSuccess
        if (!viaSession) android.os.Handler(android.os.Looper.getMainLooper()).post { installWithScreen(ctx, apk) }
    }

    private fun installSession(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { s ->
                s.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    s.fsync(out)
                }
                // Mutable: Android fills in the result.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val done = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateResultReceiver::class.java), flags)
                s.commit(done.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    private fun installWithScreen(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", apk)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "Couldn't open the installer.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openUrl(ctx: Context, url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(ctx, "No browser found.", Toast.LENGTH_SHORT).show() }
    }
}

/** The last update check and any download in progress, shared by Settings and the update card. */
class UpdateCenter(private val ctx: Context, private val scope: CoroutineScope, private val prefs: Prefs) {
    val installed: String = BuildConfig.VERSION_NAME
    var release by mutableStateOf<Updater.Release?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Download progress 0..1 while downloading, else null. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var ready by mutableStateOf<File?>(null)
        private set
    /** The update card, when shown. */
    var prompt by mutableStateOf<Updater.Release?>(null)

    val hasUpdate: Boolean get() = release?.let { it.apk != null && Versions.isNewer(it.version, installed) } == true

    fun check(then: (Updater.Release) -> Unit = {}) {
        if (checking) return
        checking = true
        error = null
        scope.launch {
            runCatching { Updater.latest() }
                .onSuccess { release = it; prefs.lastUpdateCheck = System.currentTimeMillis(); then(it) }
                .onFailure { error = it.message ?: "Couldn't check for updates." }
            checking = false
        }
    }

    /**
     * When Home starts: at most once a day, quietly. A new version downloads and installs by
     * itself; only if Home isn't allowed to install apps yet does the update card ask.
     */
    fun autoCheck() {
        if (!prefs.autoUpdate.value) return
        if (System.currentTimeMillis() - prefs.lastUpdateCheck < 20 * 60 * 60 * 1000L) return
        check {
            if (!hasUpdate) return@check
            if (Updater.canInstall(ctx)) getUpdate() else prompt = it
        }
    }

    /** Downloads the update and opens Android's installer. */
    fun getUpdate() {
        val asset = release?.apk ?: return
        if (progress != null) return
        if (!Updater.canInstall(ctx)) {
            Toast.makeText(ctx, "Allow Home to install apps, then tap again.", Toast.LENGTH_LONG).show()
            Updater.askInstallPermission(ctx)
            return
        }
        ready?.let { f ->
            if (f.exists() && (asset.size <= 0 || f.length() == asset.size)) { scope.launch(Dispatchers.IO) { Updater.install(ctx, f) }; return }
        }
        progress = 0f
        scope.launch {
            runCatching { Updater.download(ctx, asset) { progress = it } }
                .onSuccess { ready = it; progress = 1f; kotlinx.coroutines.delay(350); withContext(Dispatchers.IO) { Updater.install(ctx, it) } }
                .onFailure { Toast.makeText(ctx, Updater.friendly(it).message ?: "Download failed.", Toast.LENGTH_LONG).show() }
            progress = null
        }
    }
}

/**
 * The installer's answer. Where Android still wants a confirmation (Home's first install of
 * itself, or Android before 12) its screen opens; a signing conflict gets a plain explanation.
 */
class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Toast.makeText(
                    context,
                    "This copy of Home was installed from a different build, so Android won't update it. " +
                        "Uninstall Home once, then install it from the website; later updates install by themselves.",
                    Toast.LENGTH_LONG,
                ).show()
            PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Toast.makeText(
                context,
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { "Update failed: $it" } ?: "Update failed.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}
