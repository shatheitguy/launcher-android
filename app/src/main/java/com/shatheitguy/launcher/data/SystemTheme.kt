package com.shatheitguy.launcher.data

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import org.json.JSONObject

/**
 * Android's own icon shape (the shape of icons in notifications, quick settings and Settings),
 * which phones normally set from their launcher's "Personalize" screen. Android keeps it in a
 * secure setting that it watches and applies by itself; writing it needs WRITE_SECURE_SETTINGS,
 * which Android only lets you grant over USB (adb).
 */
object SystemTheme {
    private const val KEY = "theme_customization_overlay_packages"
    private const val SHAPE = "android.theme.customization.adaptive_icon_shape"

    /** The shapes Android ships with: null is the phone's default. */
    private val ALL = listOf(
        null to "Default",
        "com.android.theme.icon.round" to "Circle",
        "com.android.theme.icon.roundedrect" to "Rounded Square",
        "com.android.theme.icon.squircle" to "Squircle",
        "com.android.theme.icon.pebble" to "Pebble",
        "com.android.theme.icon.teardrop" to "Teardrop",
        "com.android.theme.icon.vessel" to "Vessel",
        "com.android.theme.icon.taperedrect" to "Tapered Square",
    )

    /** The shapes this phone has. */
    fun shapes(context: Context): List<Pair<String?, String>> = ALL.filter { (pkg, _) ->
        pkg == null || runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

    fun canChange(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun read(context: Context): JSONObject =
        runCatching { JSONObject(Settings.Secure.getString(context.contentResolver, KEY) ?: "{}") }.getOrElse { JSONObject() }

    fun currentShape(context: Context): String? = read(context).optString(SHAPE).ifEmpty { null }

    /** Sets the shape; Android redraws its own icons with it within a moment. */
    fun setShape(context: Context, pkg: String?): Boolean = runCatching {
        val j = read(context)
        if (pkg == null) j.remove(SHAPE) else j.put(SHAPE, pkg)
        j.put("_applied_timestamp", System.currentTimeMillis())
        Settings.Secure.putString(context.contentResolver, KEY, j.toString())
    }.getOrDefault(false)
}
