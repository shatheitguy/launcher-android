package com.shatheitguy.launcher.ui

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.shatheitguy.launcher.BuildConfig
import com.shatheitguy.launcher.core.WidgetSize
import com.shatheitguy.launcher.data.Badges
import com.shatheitguy.launcher.data.ICONS_BUILTIN
import com.shatheitguy.launcher.data.ICON_LOOK_AUTO
import com.shatheitguy.launcher.data.ICON_LOOK_DARK
import com.shatheitguy.launcher.data.ICON_LOOK_LIGHT
import com.shatheitguy.launcher.data.ICONS_SYSTEM
import com.shatheitguy.launcher.data.IconPack
import com.shatheitguy.launcher.data.SwipeDownAction
import com.shatheitguy.launcher.data.Widgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A card that slides up over the Home Screen, like a system sheet. */
@Composable
private fun Sheet(m: Metrics, title: String, onDone: () -> Unit, content: @Composable () -> Unit) {
    val p = palette()
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)).clickable(remember { MutableInteractionSource() }, null) { onDone() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .background(if (p.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7), RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(bottom = m.bottomInset),
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                BasicText(title, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
                BasicText("Done", style = TextStyle(fontFamily = Inter, color = p.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.CenterEnd).clickable { onDone() }.padding(4.dp))
            }
            content()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Widget gallery

private data class ProviderEntry(val info: AppWidgetProviderInfo, val label: String, val appLabel: String, val size: WidgetSize)

@Composable
fun WidgetPicker(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val context = LocalContext.current
    val p = palette()
    var entries by remember { mutableStateOf<List<Pair<String, List<ProviderEntry>>>?>(null) }
    val previews = remember { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(Unit) {
        entries = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val density = context.resources.displayMetrics.density
            vm.widgets.providers().map { info ->
                @Suppress("DEPRECATION")
                val appLabel = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
                }.getOrDefault(info.provider.packageName)
                ProviderEntry(info, info.loadLabel(pm) ?: appLabel, appLabel, Widgets.defaultSize(info, density))
            }.groupBy { it.appLabel }.toSortedMap(String.CASE_INSENSITIVE_ORDER).toList()
        }
        withContext(Dispatchers.IO) {
            val dpi = context.resources.displayMetrics.densityDpi
            entries?.flatMap { it.second }?.forEach { e ->
                val d = runCatching { e.info.loadPreviewImage(context, dpi) ?: e.info.loadIcon(context, dpi) }.getOrNull() ?: return@forEach
                val w = d.intrinsicWidth.coerceIn(48, 480)
                val h = d.intrinsicHeight.coerceIn(48, 480)
                runCatching { d.toBitmap(w, h).asImageBitmap() }.getOrNull()?.let { previews[e.info.provider.flattenToString()] = it }
            }
        }
    }
    Sheet(m, "Widgets", onDone = { ui.widgetPicker = false }) {
        val list = entries
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText("Loading…", style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 15.sp))
            }
            return@Sheet
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText("No widgets installed", style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 15.sp))
            }
            return@Sheet
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item(key = "home-builtin") { BuiltinWidgetRow(vm, ui, host, p) }
            items(list, key = { it.first }) { (app, providers) ->
                Column {
                    BasicText(app, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 20.sp, fontWeight = FontWeight.Bold))
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(providers, key = { it.info.provider.flattenToString() + it.info.profile.hashCode() }) { e ->
                            Column(
                                Modifier
                                    .width(170.dp)
                                    .background(if (p.dark) Color(0xFF2C2C2E) else Color.White, RoundedCornerShape(16.dp))
                                    .clickable { ui.widgetPicker = false; ui.jiggle = false; host.addWidget(e.info, e.size) }
                                    .padding(12.dp),
                            ) {
                                Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
                                    previews[e.info.provider.flattenToString()]?.let {
                                        Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                BasicText(e.label, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    WidgetSize.entries.forEach { size ->
                                        val selected = size == e.size
                                        BasicText(
                                            size.name.first().toString(),
                                            style = TextStyle(fontFamily = Inter, color = if (selected) Color.White else p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                            modifier = Modifier
                                                .background(if (selected) p.accent else Color.Transparent, CircleShape)
                                                .border(1.dp, p.accent, CircleShape)
                                                .clickable { ui.widgetPicker = false; ui.jiggle = false; host.addWidget(e.info, size) }
                                                .padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Home's own widgets, first in the gallery: a live preview of each, with size choices. */
@Composable
private fun BuiltinWidgetRow(vm: LauncherViewModel, ui: UiState, host: LauncherHost, p: Palette) {
    val weather by vm.weather.now.collectAsState()
    val allowed by vm.weather.allowed.collectAsState()
    Column {
        BasicText("Home", style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 20.sp, fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(com.shatheitguy.launcher.core.BuiltinWidget.entries.toList(), key = { it.name }) { kind ->
                Column(
                    Modifier
                        .width(170.dp)
                        .background(if (p.dark) Color(0xFF2C2C2E) else Color.White, RoundedCornerShape(16.dp))
                        .clickable { ui.widgetPicker = false; ui.jiggle = false; host.addBuiltinWidget(kind, WidgetSize.SMALL) }
                        .padding(12.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
                        BuiltinWidgetView(kind, WidgetSize.SMALL, weather, allowed, Modifier.size(110.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    BasicText(kind.title, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                    BasicText(kind.blurb, style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(WidgetSize.SMALL, WidgetSize.MEDIUM).forEach { size ->
                            BasicText(
                                size.name.first().toString(),
                                style = TextStyle(fontFamily = Inter, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                modifier = Modifier
                                    .border(1.dp, p.accent, CircleShape)
                                    .clickable { ui.widgetPicker = false; ui.jiggle = false; host.addBuiltinWidget(kind, size) }
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Settings

@Composable
fun SettingsSheet(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val context = LocalContext.current
    val p = palette()
    val addNew by vm.prefs.addNewToHome.collectAsStateCompat()
    val swipe by vm.prefs.swipeDown.collectAsStateCompat()
    val badgesOn = host.badgeAccess
    val isDefault = host.isDefaultHome
    Sheet(m, "Home Screen", onDone = { ui.settingsOpen = false }) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            item {
                Group("Home app", footer = if (isDefault) "Pressing Home brings you here." else "Android asks you to pick the home app; nothing changes until you choose.") {
                    Row(isDefault.let { if (it) "Home is your home app" else "Use Home as your home app" }, value = if (isDefault) "✓" else "Choose…", accent = !isDefault) {
                        if (!isDefault) host.requestDefaultHome()
                    }
                }
            }
            item {
                Group("Notification badges", footer = "Badges need notification access. Home only counts notifications; it never reads them aloud, shows or dismisses them.") {
                    Row("Badges", value = if (badgesOn) "On" else "Turn On…", accent = !badgesOn) { Actions.openBadgeAccess(context) }
                }
            }
            item {
                val packs by produceState(emptyList<Pair<String, String>>()) {
                    value = withContext(Dispatchers.IO) { IconPack.installed(context) }
                }
                val source by vm.prefs.iconSource.collectAsStateCompat()
                Group(
                    "App icons",
                    footer = "Home icons are Home's own original designs for common apps like Phone, Messages, Camera, Settings, Calendar and Weather; other apps keep their icons. Every icon is shaped to the same rounded square. Icon packs from the Play Store also work.",
                ) {
                    Choice("Home icons", source == ICONS_BUILTIN) { vm.setIconSource(ICONS_BUILTIN) }
                    Divider()
                    Choice("Apps' own icons", source == ICONS_SYSTEM) { vm.setIconSource(ICONS_SYSTEM) }
                    packs.forEach { (pkg, label) ->
                        Divider()
                        Choice(label, source == pkg) { vm.setIconSource(pkg) }
                    }
                }
            }
            item {
                val look by vm.prefs.iconLook.collectAsStateCompat()
                Group(
                    "Icon appearance",
                    footer = "Dark puts icons on a dark tile and keeps each app's logo. Automatic switches with your device's dark theme.",
                ) {
                    Choice("Automatic", look == ICON_LOOK_AUTO) { vm.setIconLook(ICON_LOOK_AUTO) }
                    Divider()
                    Choice("Light", look == ICON_LOOK_LIGHT) { vm.setIconLook(ICON_LOOK_LIGHT) }
                    Divider()
                    Choice("Dark", look == ICON_LOOK_DARK) { vm.setIconLook(ICON_LOOK_DARK) }
                }
            }
            item {
                Group("Newly downloaded apps") {
                    Choice("Add to Home Screen", addNew) { vm.prefs.setAddNewToHome(true) }
                    Divider()
                    Choice("App Library only", !addNew) { vm.prefs.setAddNewToHome(false) }
                }
            }
            item {
                val navMode = remember(ui.resumeCount) { Actions.navigationMode(context) }
                Group(
                    "Navigation",
                    footer = "Home handles navigation itself; turn Home gestures on in Accessibility (Installed apps → Home gestures). With gestures: swipe up from the bottom edge to go Home, swipe up and hold for recent apps, swipe sideways for the previous app, and swipe in from a side edge to go back. With buttons: Home shows Back, Home and Recents along the bottom, and pressing Home twice also opens recent apps. Choose gestures or buttons in Android's navigation settings.",
                ) {
                    val gesturesOn = remember(ui.resumeCount) { com.shatheitguy.launcher.nav.NavGestureService.isEnabled(context) }
                    Row("Home gestures", value = if (gesturesOn) "On" else "Turn On…", accent = !gesturesOn) {
                        Actions.start(context, android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    Divider()
                    Row("Gestures or buttons", value = navMode.ifEmpty { "Open" }, accent = true) { Actions.openNavigationSettings(context) }
                }
            }
            item {
                Group("Swipe down on the Home Screen") {
                    Choice("Search", swipe == SwipeDownAction.SEARCH) { vm.prefs.setSwipeDown(SwipeDownAction.SEARCH) }
                    Divider()
                    Choice("Notifications", swipe == SwipeDownAction.NOTIFICATIONS) { vm.prefs.setSwipeDown(SwipeDownAction.NOTIFICATIONS) }
                }
            }
            item {
                Group("Wallpaper", footer = "Built-in wallpapers are drawn on your device and set only for the Home Screen.") {
                    Row("Choose wallpaper…", value = "", accent = true) { Actions.openWallpaperPicker(context) }
                    Divider()
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Wallpapers.presets.forEach { preset ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(86.dp)
                                        .background(Brush.linearGradient(preset.colors.map { Color(it) }), RoundedCornerShape(12.dp))
                                        .clickable { host.applyWallpaper(preset) }
                                )
                                Spacer(Modifier.height(4.dp))
                                BasicText(preset.name, style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 12.sp))
                            }
                        }
                    }
                }
            }
            item {
                Group("Layout") {
                    Row("Add a widget", value = "", accent = true) { ui.settingsOpen = false; ui.widgetPicker = true }
                    Divider()
                    Row("Group apps into folders…", value = "", accent = true) { ui.alert = AlertState.ArrangeByCategory }
                    Divider()
                    Row("Reset Home Screen…", value = "", destructive = true) { ui.alert = AlertState.ResetLayout }
                }
            }
            item {
                BasicText("Home ${BuildConfig.VERSION_NAME}", style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 12.sp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateCompat(): androidx.compose.runtime.State<T> = collectAsState()

@Composable
private fun Group(title: String, footer: String? = null, content: @Composable () -> Unit) {
    val p = palette()
    Column {
        BasicText(title.uppercase(), style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 12.sp), modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().background(if (p.dark) Color(0xFF2C2C2E) else Color.White, RoundedCornerShape(12.dp))) { content() }
        if (footer != null) BasicText(footer, style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 12.sp), modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp))
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(start = 14.dp).height(0.5.dp).background(palette().separator))
}

@Composable
private fun Row(title: String, value: String, accent: Boolean = false, destructive: Boolean = false, onClick: () -> Unit) {
    val p = palette()
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            title,
            style = TextStyle(fontFamily = Inter, color = if (destructive) p.destructive else if (accent && value.isEmpty()) p.accent else p.menuText, fontSize = 17.sp),
            modifier = Modifier.weight(1f),
        )
        if (value.isNotEmpty()) BasicText(value, style = TextStyle(fontFamily = Inter, color = if (accent) p.accent else p.menuSecondary, fontSize = 17.sp))
    }
}

@Composable
private fun Choice(title: String, selected: Boolean, onClick: () -> Unit) {
    val p = palette()
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(title, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 17.sp), modifier = Modifier.weight(1f))
        if (selected) BasicText("✓", style = TextStyle(fontFamily = Inter, color = p.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
    }
}
