package com.shatheitguy.launcher.data

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import android.util.Log
import com.shatheitguy.launcher.core.AppFilter
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** An installed third-party icon pack (the widely used appfilter.xml format). */
class IconPack private constructor(
    val packageName: String,
    private val res: Resources,
    private val index: AppFilter.Index,
) {
    @SuppressLint("DiscouragedApi")
    fun drawableFor(component: ComponentName): Drawable? {
        val name = index.lookup(component.packageName, component.className) ?: return null
        val id = res.getIdentifier(name, "drawable", packageName).takeIf { it != 0 }
            ?: res.getIdentifier(name, "mipmap", packageName).takeIf { it != 0 }
            ?: return null
        return try { res.getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null) } catch (_: Exception) { null }
    }

    companion object {
        private val ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.anddoes.launcher.THEME",
            "com.teslacoilsw.launcher.THEME",
        )

        /** Installed packs as package name to label. */
        fun installed(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            return ACTIONS.flatMap { action ->
                @Suppress("DEPRECATION")
                runCatching { pm.queryIntentActivities(Intent(action), 0) }.getOrDefault(emptyList())
            }.map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }
                .filter { it.first != context.packageName }
                .sortedBy { it.second.lowercase() }
        }

        @SuppressLint("DiscouragedApi")
        fun load(context: Context, pkg: String): IconPack? = try {
            val res = context.packageManager.getResourcesForApplication(pkg)
            val entries = ArrayList<Pair<String, String>>()
            val xmlId = res.getIdentifier("appfilter", "xml", pkg)
            var stream: java.io.InputStream? = null
            val parser: XmlPullParser? = if (xmlId != 0) res.getXml(xmlId) else {
                runCatching {
                    stream = context.createPackageContext(pkg, 0).assets.open("appfilter.xml")
                    XmlPullParserFactory.newInstance().newPullParser().apply { setInput(stream, "UTF-8") }
                }.getOrNull()
            }
            // Both the resource parser and the asset stream hold native handles: always close them.
            if (parser != null) try {
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                        val comp = parser.getAttributeValue(null, "component")
                        val draw = parser.getAttributeValue(null, "drawable")
                        if (comp != null && draw != null) entries += comp to draw
                    }
                    ev = parser.next()
                }
            } finally {
                (parser as? android.content.res.XmlResourceParser)?.close()
                runCatching { stream?.close() }
            }
            else runCatching { stream?.close() }
            val index = AppFilter.Index(entries)
            if (index.size == 0) null else IconPack(pkg, res, index)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        } catch (e: Exception) {
            Log.w("IconPack", "could not load $pkg", e); null
        }
    }
}
