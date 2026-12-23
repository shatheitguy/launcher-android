package com.shatheitguy.launcher.data

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Pictures of apps' last screens for the App Switcher cards, taken by Home gestures as you use
 * and leave apps. They're kept in memory and in Home's private cache (so they survive Home
 * restarting); which apps were closed (and "Clear all") is remembered. Touch [shots] from the
 * main thread.
 */
object Snapshots {
    val shots = mutableStateMapOf<String, ImageBitmap>()

    /** Most pictures kept; the switcher never shows more cards than this, so older ones only cost memory. */
    private const val MAX_SHOTS = 12
    /** Packages in [shots], least recently pictured first. Main thread only, like [shots]. */
    private val order = LinkedHashSet<String>()

    /** Stores [pkg]'s picture and drops the oldest ones past [MAX_SHOTS]. Main thread only. */
    fun put(pkg: String, image: ImageBitmap) {
        order.remove(pkg)
        order.add(pkg)
        shots[pkg] = image
        while (order.size > MAX_SHOTS) {
            val oldest = order.first()
            order.remove(oldest)
            shots.remove(oldest)
        }
    }

    /** Frees every picture (memory is short); cards fall back to icons until apps are pictured again. */
    fun trim() {
        order.clear()
        shots.clear()
    }

    /** Apps closed from the switcher, and when; they come back once used again. */
    val dismissed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Goes up with every app closed: lists of recent apps read before that are out of date. */
    @Volatile var closings = 0
        private set

    /** "Clear all": every app used before this moment stays out until used again. */
    @Volatile var clearedAt = 0L
        private set

    @Volatile private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("switcher", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        val p = prefs(context)
        clearedAt = p.getLong("cleared_at", 0L)
        p.all.forEach { (k, v) -> if (k.startsWith("closed:") && v is Long) dismissed[k.removePrefix("closed:")] = v }
        loaded = true
    }

    private fun dir(c: Context) = java.io.File(c.cacheDir, "shots")
    private fun file(c: Context, pkg: String) = java.io.File(dir(c), "$pkg.webp")

    /** Writes [pkg]'s picture to the private cache. Any thread; [bmp] must stay valid meanwhile. */
    fun saveToDisk(context: Context, pkg: String, bmp: android.graphics.Bitmap) {
        runCatching {
            dir(context).mkdirs()
            val tmp = java.io.File(dir(context), "$pkg.tmp")
            tmp.outputStream().use {
                @Suppress("DEPRECATION")
                val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) android.graphics.Bitmap.CompressFormat.WEBP_LOSSY else android.graphics.Bitmap.CompressFormat.WEBP
                bmp.compress(fmt, 82, it)
            }
            tmp.renameTo(file(context, pkg))
        }
    }

    /** Reads saved pictures for [pkgs] not already in memory. Off the main thread; hand the result to [put]. */
    fun readFromDisk(context: Context, pkgs: List<String>): Map<String, ImageBitmap> {
        val out = HashMap<String, ImageBitmap>()
        for (pkg in pkgs) {
            val f = file(context, pkg)
            if (!f.exists()) continue
            runCatching { android.graphics.BitmapFactory.decodeFile(f.path) }.getOrNull()
                ?.let { out[pkg] = it.asImageBitmap() }
        }
        return out
    }

    /**
     * Apps closed from Recent apps and not opened since. Android keeps a closed app's screens, and
     * only the phone's own launcher may remove them, so the app came back on the page it was left
     * on: Home opens these from their first screen instead. Kept across Home restarting.
     */
    private const val FRESH = "fresh:"
    fun startFreshNext(context: Context, pkg: String) = prefs(context).edit().putBoolean(FRESH + pkg, true).apply()

    /** [pkg] was closed and is being opened now: true once, then it opens as usual again. */
    fun takeFresh(context: Context, pkg: String): Boolean {
        val p = prefs(context)
        if (!p.contains(FRESH + pkg)) return false
        p.edit().remove(FRESH + pkg).apply()
        return true
    }

    fun clearAll(context: Context) {
        clearedAt = System.currentTimeMillis()
        dismissed.clear()
        trim()
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
        prefs(context).edit().clear().putLong("cleared_at", clearedAt).apply()
    }

    fun dismiss(context: Context, pkg: String) {
        val now = System.currentTimeMillis()
        dismissed[pkg] = now
        closings++
        order.remove(pkg)
        shots.remove(pkg)
        val f = file(context, pkg)
        Thread { runCatching { f.delete() } }.start()
        prefs(context).edit().putLong("closed:$pkg", now).apply()
    }
}
