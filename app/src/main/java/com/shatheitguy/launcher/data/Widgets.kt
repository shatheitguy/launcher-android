package com.shatheitguy.launcher.data

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.ViewGroup
import android.widget.TextView
import com.shatheitguy.launcher.core.WidgetSize
import kotlin.math.ceil

/** Hosts other apps' widgets. One host for the life of the process; views are reused across recomposition. */
class Widgets(private val context: Context) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    val host = AppWidgetHost(context, HOST_ID)
    private val views = HashMap<Int, AppWidgetHostView>()
    /** The light/dark mode the cached views were made in. */
    private var viewsUiMode = -1

    /**
     * Drops the cached views when light/dark mode has changed since they were made: a widget's
     * colours are fixed when its view is built, so old ones would stay light (or dark). Call from
     * the main thread before [view]. Returns true when views were dropped.
     */
    fun matchTheme(uiModeNight: Int): Boolean {
        if (viewsUiMode == uiModeNight) return false
        val had = viewsUiMode != -1
        viewsUiMode = uiModeNight
        if (!had) return false
        views.values.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        views.clear()
        return true
    }

    fun startListening() = runCatching { host.startListening() }.onFailure { Log.w(TAG, "startListening", it) }
    fun stopListening() = runCatching { host.stopListening() }

    fun providers(): List<AppWidgetProviderInfo> {
        val profiles = context.getSystemService(android.os.UserManager::class.java).userProfiles
        return profiles.flatMap { runCatching { manager.getInstalledProvidersForProfile(it) }.getOrDefault(emptyList()) }
    }

    fun allocate(): Int = host.allocateAppWidgetId()

    fun bindIfAllowed(id: Int, info: AppWidgetProviderInfo): Boolean =
        runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)

    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun delete(id: Int) {
        views.remove(id)?.let { (it.parent as? ViewGroup)?.removeView(it) }
        runCatching { host.deleteAppWidgetId(id) }
    }

    /** Frees widget ids the host still holds but the layout no longer uses (left over from a crash or a cancelled add). */
    fun deleteOrphans(used: Set<Int>) {
        val ids = runCatching { host.appWidgetIds }.getOrNull() ?: return
        ids.filter { it !in used }.forEach { delete(it) }
    }

    /** The view for widget [id]; the same instance every time, detached from any old parent. */
    fun view(id: Int): android.view.View {
        views[id]?.let { v ->
            (v.parent as? ViewGroup)?.removeView(v)
            return v
        }
        val info = info(id) ?: return placeholder()
        return try {
            host.createView(context, id, info).also { views[id] = it }
        } catch (e: Exception) {
            Log.w(TAG, "createView $id", e); placeholder()
        }
    }

    private fun placeholder() = TextView(context).apply {
        text = "Widget unavailable"
        setTextColor(0xCCFFFFFF.toInt())
        gravity = android.view.Gravity.CENTER
    }

    fun updateSize(id: Int, widthDp: Float, heightDp: Float) {
        val v = views[id] ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                v.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
            } else {
                @Suppress("DEPRECATION")
                v.updateAppWidgetSize(null, widthDp.toInt(), heightDp.toInt(), widthDp.toInt(), heightDp.toInt())
            }
        } catch (_: Exception) { }
    }

    companion object {
        const val HOST_ID = 0x4c41
        private const val TAG = "Widgets"

        /** Home Screen size for a provider, from how many cells it asks for. */
        fun defaultSize(info: AppWidgetProviderInfo, density: Float): WidgetSize {
            var cols = 0
            var rows = 0
            if (Build.VERSION.SDK_INT >= 31) { cols = info.targetCellWidth; rows = info.targetCellHeight }
            if (cols <= 0 || rows <= 0) {
                // Android's formula: n cells = 70n - 30 dp
                cols = ceil((info.minWidth / density + 30f) / 70f).toInt()
                rows = ceil((info.minHeight / density + 30f) / 70f).toInt()
            }
            return com.shatheitguy.launcher.core.WidgetSizing.forCells(cols, rows)
        }
    }
}
