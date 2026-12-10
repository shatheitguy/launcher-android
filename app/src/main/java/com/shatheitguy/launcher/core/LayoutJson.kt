package com.shatheitguy.launcher.core

import org.json.JSONArray
import org.json.JSONObject

/** Saves a [HomeLayout] as JSON. Unknown or broken entries are skipped instead of failing the load. */
object LayoutJson {
    private const val VERSION = 1

    fun encode(layout: HomeLayout): String = JSONObject().apply {
        put("v", VERSION)
        put("pages", JSONArray().apply { layout.pages.forEach { put(items(it)) } })
        put("dock", items(layout.dock))
        put("known", JSONArray().apply { layout.known.sorted().forEach { put(it) } })
    }.toString()

    fun decode(text: String): HomeLayout? = try {
        val o = JSONObject(text)
        val pagesJson = o.optJSONArray("pages") ?: JSONArray()
        val pages = (0 until pagesJson.length()).map { readItems(pagesJson.optJSONArray(it)) }
        val knownJson = o.optJSONArray("known") ?: JSONArray()
        HomeLayout(
            pages = pages.ifEmpty { listOf(emptyList()) },
            dock = readItems(o.optJSONArray("dock")),
            known = (0 until knownJson.length()).mapNotNull { knownJson.optString(it).ifBlank { null } }.toSet(),
        )
    } catch (_: Exception) {
        null
    }

    private fun items(list: List<HomeItem>) = JSONArray().apply {
        list.forEach { item ->
            put(
                when (item) {
                    is AppItem -> JSONObject().put("t", "app").put("k", item.key)
                    is FolderItem -> JSONObject().put("t", "folder").put("id", item.folderId).put("n", item.name)
                        .put("apps", JSONArray().apply { item.apps.forEach { put(it) } })
                    is WidgetItem -> JSONObject().put("t", "widget").put("wid", item.widgetId)
                        .put("p", item.provider).put("s", item.size.name)
                    is GapItem -> JSONObject().put("t", "gap").put("id", item.gapId)
                }
            )
        }
    }

    private fun readItems(arr: JSONArray?): List<HomeItem> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            when (o.optString("t")) {
                "app" -> o.optString("k").takeIf { it.isNotBlank() }?.let(::AppItem)
                "gap" -> o.optString("id").takeIf { it.isNotBlank() }?.let(::GapItem)
                "folder" -> {
                    val apps = o.optJSONArray("apps") ?: JSONArray()
                    val keys = (0 until apps.length()).mapNotNull { apps.optString(it).ifBlank { null } }
                    val id = o.optString("id")
                    if (id.isBlank() || keys.isEmpty()) null else FolderItem(id, o.optString("n"), keys)
                }
                "widget" -> {
                    val wid = o.optInt("wid", Int.MIN_VALUE)
                    val provider = o.optString("p")
                    val size = WidgetSize.entries.firstOrNull { it.name == o.optString("s") } ?: WidgetSize.SMALL
                    val ok = if (BuiltinWidgets.kindOf(provider) != null) wid < 0 && wid != Int.MIN_VALUE else wid >= 0
                    if (!ok) null else WidgetItem(wid, provider, size)
                }
                else -> null
            }
        }
    }
}
