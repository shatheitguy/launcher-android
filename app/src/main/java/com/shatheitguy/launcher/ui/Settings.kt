package com.shatheitguy.launcher.ui

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.data.ICONS_BUILTIN
import com.shatheitguy.launcher.data.ICONS_SYSTEM
import com.shatheitguy.launcher.data.ICON_LOOK_AUTO
import com.shatheitguy.launcher.data.ICON_LOOK_DARK
import com.shatheitguy.launcher.data.ICON_LOOK_LIGHT
import com.shatheitguy.launcher.data.IconPack
import com.shatheitguy.launcher.data.SwipeDownAction
import com.shatheitguy.launcher.data.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pages of Home's settings, iOS Settings style. */
object SettingsPage {
    const val MAIN = "main"
    const val ICONS = "icons"
    const val HOME_SCREEN = "home"
    const val WALLPAPER = "wallpaper"
    const val UPDATE = "update"
    const val ABOUT = "about"
    const val LOCK = "lock"
}

private val Green = Color(0xFF34C759)

@Composable
fun SettingsScreen(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val p = palette()
    val bg = if (p.dark) Color.Black else Color(0xFFF2F2F7)
    // An alert shown over Settings (Reset Home Screen?) closes first.
    BackHandler { if (ui.alert != null) ui.alert = null else if (ui.settingsPage != SettingsPage.MAIN) ui.settingsPage = SettingsPage.MAIN else ui.settingsOpen = false }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(remember { MutableInteractionSource() }, null) { ui.settingsOpen = false },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .background(bg)
                .clickable(remember { MutableInteractionSource() }, null) {}
                // Full height, under the status bar, with the content starting below it: no strip
                // of the Home Screen showing above Settings.
                // (the status bar's height even while it's hidden, so titles never sit under the camera)
                .padding(top = m.topInset),
        ) {
            AnimatedContent(
                ui.settingsPage,
                transitionSpec = {
                    val forward = targetState != SettingsPage.MAIN
                    (slideInHorizontally(tween(280)) { if (forward) it else -it / 3 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(280)) { if (forward) -it / 3 else it } + fadeOut(tween(200)))
                },
                label = "settings",
            ) { page ->
                when (page) {
                    SettingsPage.ICONS -> IconsPage(vm, ui, m)
                    SettingsPage.HOME_SCREEN -> HomeScreenPage(vm, ui, m)
                    SettingsPage.WALLPAPER -> WallpaperPage(ui, host, m)
                    SettingsPage.UPDATE -> UpdatePage(vm, ui, m)
                    SettingsPage.ABOUT -> AboutPage(ui, m)
                    SettingsPage.LOCK -> LockScreenPage(vm, ui, m)
                    else -> MainPage(vm, ui, host, m)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pages

@Composable
private fun MainPage(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val context = LocalContext.current
    val updates = vm.updates
    val isDefault = host.isDefaultHome
    val gesturesOn = remember(ui.resumeCount) { com.shatheitguy.launcher.nav.NavGestureService.isEnabled(context) }
    val navMode = remember(ui.resumeCount) { Actions.navigationMode(context) }
    LaunchedEffect(Unit) { if (updates.release == null && !updates.checking) updates.check() }
    Page("Settings", m, onBack = null, onDone = { ui.settingsOpen = false }) {
        item {
            Group {
                Row(
                    Modifier.fillMaxWidth().clickable { if (!isDefault) host.requestDefaultHome() }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeAppIcon(60.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText("Home", style = text(22.sp, FontWeight.SemiBold))
                        BasicText(
                            if (isDefault) "Your home app · Version ${updates.installed}" else "Tap to make Home your home app",
                            style = text(14.sp, color = if (isDefault) secondary() else palette().accent),
                        )
                    }
                    if (!isDefault) Chevron()
                }
                if (updates.hasUpdate) {
                    Divider(16.dp)
                    SettingRow(Icons.Filled.Refresh, Color(0xFFAEAEB2), "Software Update Available", badge = true) {
                        ui.settingsPage = SettingsPage.UPDATE
                    }
                }
            }
        }
        item {
            Group(footer = "Home handles navigation itself. With gestures: swipe up from the bottom edge for Home, swipe up and pause for Recent apps, swipe sideways for the previous app. With buttons: Home draws Back, Home and Recents.") {
                SettingRow(Icons.Filled.Home, Color(0xFF0A84FF), "Default Home App", if (isDefault) "Home" else "Choose") {
                    if (!isDefault) host.requestDefaultHome() else Actions.start(context, android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS))
                }
                Divider()
                SettingRow(Icons.Filled.Edit, Color(0xFF5E5CE6), "Home Gestures", if (gesturesOn) "On" else "Off") {
                    Actions.start(context, android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                Divider()
                SettingRow(Icons.Filled.Menu, Color(0xFF636366), "Navigation", navMode.ifEmpty { null }, last = true) {
                    Actions.openNavigationSettings(context)
                }
            }
        }
        item {
            Group {
                SettingRow(Icons.Filled.Star, Color(0xFF30B0C7), "Wallpaper") { ui.settingsPage = SettingsPage.WALLPAPER }
                Divider()
                SettingRow(Icons.Filled.Face, Color(0xFFAF52DE), "App Icons") { ui.settingsPage = SettingsPage.ICONS }
                Divider()
                SettingRow(Icons.Filled.Home, Color(0xFF007AFF), "Home Screen") { ui.settingsPage = SettingsPage.HOME_SCREEN }
                Divider()
                val lockOn by vm.prefs.lockScreen.collectAsState()
                SettingRow(Icons.Filled.Lock, Color(0xFF5856D6), "Lock Screen", if (lockOn) "On" else "Off") { ui.settingsPage = SettingsPage.LOCK }
                Divider()
                SettingRow(Icons.Filled.Notifications, Color(0xFFFF3B30), "Notification Badges", if (host.badgeAccess) "On" else "Off", last = true) {
                    Actions.openBadgeAccess(context)
                }
            }
        }
        item {
            Group {
                SettingRow(Icons.Filled.Add, Green, "Add Widget", chevron = false) { ui.settingsOpen = false; ui.widgetPicker = true }
                Divider()
                SettingRow(Icons.Filled.List, Color(0xFFFF9500), "Edit Pages", chevron = false) { ui.settingsOpen = false; ui.editPages = true }
                Divider()
                SettingRow(Icons.Filled.Build, Color(0xFFFF9F0A), "Group Apps into Folders", chevron = false, last = true) {
                    ui.alert = AlertState.ArrangeByCategory
                }
            }
        }
        item {
            Group {
                SettingRow(Icons.Filled.Refresh, Color(0xFFAEAEB2), "Software Update", if (updates.hasUpdate) "1 update" else null, badge = updates.hasUpdate) {
                    ui.settingsPage = SettingsPage.UPDATE
                }
                Divider()
                SettingRow(Icons.Filled.Info, Color(0xFFAEAEB2), "About", last = true) { ui.settingsPage = SettingsPage.ABOUT }
            }
        }
        item {
            Group {
                BasicText(
                    "Reset Home Screen…",
                    style = text(17.sp, color = palette().destructive).copy(textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth().clickable { ui.alert = AlertState.ResetLayout }.padding(vertical = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun IconsPage(vm: LauncherViewModel, ui: UiState, m: Metrics) {
    val context = LocalContext.current
    val packs by produceState(emptyList<Pair<String, String>>()) { value = withContext(Dispatchers.IO) { IconPack.installed(context) } }
    val source by vm.prefs.iconSource.collectAsState()
    val look by vm.prefs.iconLook.collectAsState()
    Page("App Icons", m, onBack = { ui.settingsPage = SettingsPage.MAIN }) {
        item {
            Group(header = "Appearance", footer = "Dark puts every icon on the same dark tile and keeps each app's logo. Automatic follows your device's dark theme.") {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(ICON_LOOK_AUTO to "Automatic", ICON_LOOK_LIGHT to "Light", ICON_LOOK_DARK to "Dark").forEach { (id, label) ->
                        AppearanceChoice(label, id, look == id, Modifier.weight(1f)) { vm.setIconLook(id) }
                    }
                }
            }
        }
        // Apps always keep their own icons (darkened with the rest in dark mode); an installed
        // icon pack can still replace them.
        if (packs.isNotEmpty()) item {
            Group(header = "Icon Pack", footer = "Icon packs from the Play Store replace apps' icons. None keeps each app's own icon.") {
                CheckRow("None", source == ICONS_SYSTEM || source == ICONS_BUILTIN) { vm.setIconSource(ICONS_SYSTEM) }
                packs.forEachIndexed { i, (pkg, label) ->
                    Divider(16.dp)
                    CheckRow(label, source == pkg, last = i == packs.lastIndex) { vm.setIconSource(pkg) }
                }
            }
        }
    }
}

@Composable
private fun HomeScreenPage(vm: LauncherViewModel, ui: UiState, m: Metrics) {
    val names by vm.prefs.showNames.collectAsState()
    val search by vm.prefs.showSearch.collectAsState()
    val lock by vm.prefs.lockLayout.collectAsState()
    val addNew by vm.prefs.addNewToHome.collectAsState()
    val swipe by vm.prefs.swipeDown.collectAsState()
    val rotate by vm.prefs.autoRotate.collectAsState()
    Page("Home Screen", m, onBack = { ui.settingsPage = SettingsPage.MAIN }) {
        item {
            Group(header = "Layout", footer = "When the layout is locked, touching and holding won't start editing or moving icons.") {
                Toggle("Show App Names", names) { vm.prefs.setShowNames(it) }
                Divider(16.dp)
                Toggle("Show Search Button", search) { vm.prefs.setShowSearch(it) }
                Divider(16.dp)
                Toggle("Lock Home Screen Layout", lock, last = true) { vm.prefs.setLockLayout(it) }
            }
        }
        item {
            Group(header = "Rotation", footer = "The Home Screen turns with your device. Apps keep following Android's own Auto-rotate setting.") {
                Toggle("Auto-Rotate Home Screen", rotate, last = true) { vm.prefs.setAutoRotate(it) }
            }
        }
        item {
            val level by vm.prefs.glassLevel.collectAsState()
            Group(header = "Glass", footer = "Clear is more transparent and Tinted increases opacity, adding contrast to the dock, folders, widgets and App Library.") {
                GlassPreview()
                GlassSlider(level) { vm.prefs.setGlassLevel(it) }
            }
        }
        item {
            Group(header = "Newly Downloaded Apps") {
                CheckRow("Add to Home Screen", addNew) { vm.prefs.setAddNewToHome(true) }
                Divider(16.dp)
                CheckRow("App Library Only", !addNew, last = true) { vm.prefs.setAddNewToHome(false) }
            }
        }
        item {
            Group(header = "Swipe Down on the Home Screen") {
                CheckRow("Search", swipe == SwipeDownAction.SEARCH) { vm.prefs.setSwipeDown(SwipeDownAction.SEARCH) }
                Divider(16.dp)
                CheckRow("Notifications", swipe == SwipeDownAction.NOTIFICATIONS, last = true) { vm.prefs.setSwipeDown(SwipeDownAction.NOTIFICATIONS) }
            }
        }
    }
}

@Composable
private fun WallpaperPage(ui: UiState, host: LauncherHost, m: Metrics) {
    val context = LocalContext.current
    Page("Wallpaper", m, onBack = { ui.settingsPage = SettingsPage.MAIN }) {
        item {
            Group(header = "Home's Wallpapers", footer = "Drawn on your device and set only for the Home Screen.") {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Wallpapers.presets.forEach { preset ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Box(
                                Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp))
                                    .background(Brush.linearGradient(preset.colors.map { Color(it) }))
                                    .clickable { host.applyWallpaper(preset) },
                            )
                            Spacer(Modifier.height(6.dp))
                            BasicText(preset.name, style = text(13.sp, color = secondary()))
                        }
                    }
                }
            }
        }
        item {
            Group {
                SettingRow(null, Color.Transparent, "Choose a Photo or Live Wallpaper…", accent = true, chevron = false, last = true) {
                    Actions.openWallpaperPicker(context)
                }
            }
        }
    }
}

@Composable
private fun UpdatePage(vm: LauncherViewModel, ui: UiState, m: Metrics) {
    val u = vm.updates
    val auto by vm.prefs.autoUpdate.collectAsState()
    val r = u.release
    LaunchedEffect(Unit) { if (!u.checking) u.check() }
    Page("Software Update", m, onBack = { ui.settingsPage = SettingsPage.MAIN }) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                HomeAppIcon(84.dp)
                Spacer(Modifier.height(12.dp))
                BasicText(
                    when {
                        u.checking -> "Checking for Updates…"
                        u.hasUpdate -> "Home ${r?.version} Is Available"
                        u.error != null -> "Couldn't Check for Updates"
                        r != null -> "Home Is Up to Date"
                        else -> "Home ${u.installed}"
                    },
                    style = text(20.sp, FontWeight.SemiBold),
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    u.error ?: "You have Home ${u.installed}.",
                    style = text(14.sp, color = if (u.error != null) palette().destructive else secondary()).copy(textAlign = TextAlign.Center),
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }
        item {
            Group(footer = "Updates download from Home's GitHub releases, and Android asks you to confirm the install.") {
                val progress = u.progress
                SettingRow(
                    null, Color.Transparent,
                    when {
                        progress != null -> "Downloading… ${(progress * 100).toInt()}%"
                        u.hasUpdate -> "Download and Install"
                        u.checking -> "Checking…"
                        else -> "Check for Updates"
                    },
                    accent = true, chevron = false,
                ) { if (u.hasUpdate) u.getUpdate() else u.check() }
                Divider(16.dp)
                Toggle("Check Automatically", auto, last = true) { vm.prefs.setAutoUpdate(it) }
            }
        }
        val notes = r?.takeIf { u.hasUpdate }?.notes?.let(::noteLines).orEmpty()
        if (notes.isNotEmpty()) item {
            Group(header = "What's New in ${r?.version}") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    notes.take(14).forEach { n ->
                        Row {
                            Box(Modifier.padding(top = 7.dp).size(5.dp).clip(CircleShape).background(palette().accent))
                            Spacer(Modifier.width(10.dp))
                            BasicText(n, style = text(14.sp, color = secondary()))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutPage(ui: UiState, m: Metrics) {
    val context = LocalContext.current
    Page("About", m, onBack = { ui.settingsPage = SettingsPage.MAIN }) {
        item {
            Group {
                SettingRow(null, Color.Transparent, "Version", com.shatheitguy.launcher.BuildConfig.VERSION_NAME, chevron = false)
                Divider(16.dp)
                SettingRow(null, Color.Transparent, "Website") { Updater.openUrl(context, Updater.WEBSITE) }
                Divider(16.dp)
                SettingRow(null, Color.Transparent, "Source Code") { Updater.openUrl(context, Updater.SOURCE) }
                Divider(16.dp)
                SettingRow(null, Color.Transparent, "Release Notes", last = true) { Updater.openUrl(context, "${Updater.SOURCE}/releases") }
            }
        }
        item {
            Group(header = "Privacy") {
                BasicText(
                    "Home has no account, ads or analytics. The Weather widget asks Open-Meteo for the forecast only after you allow location. Home gestures look at which app is in front and whether a keyboard is open; they never read text on screen. Pictures of apps for Recent apps stay in memory and are gone when Home restarts.",
                    style = text(14.sp, color = secondary()),
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        item {
            Group(header = "Credits", footer = "Not affiliated with Apple; no Apple artwork, icons or fonts are used.") {
                BasicText(
                    "Text is set in Inter by Rasmus Andersson, under the SIL Open Font License 1.1.",
                    style = text(14.sp, color = secondary()),
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Building blocks

@Composable
private fun Page(title: String, m: Metrics, onBack: (() -> Unit)?, onDone: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val p = palette()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp)) {
            if (onBack != null) {
                Row(
                    Modifier.align(Alignment.CenterStart).clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack).padding(end = 10.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.KeyboardArrowLeft, "Back", tint = p.accent, modifier = Modifier.size(30.dp))
                    BasicText("Settings", style = text(17.sp, color = p.accent))
                }
                BasicText(title, style = text(17.sp, FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
            }
            if (onDone != null) {
                BasicText(
                    "Done", style = text(17.sp, FontWeight.SemiBold, p.accent),
                    modifier = Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(10.dp)).clickable(onClick = onDone).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = m.bottomInset + 32.dp)) {
            if (onBack == null) item {
                BasicText(title, style = text(34.sp, FontWeight.Bold).copy(letterSpacing = (-0.5).sp), modifier = Modifier.padding(start = 20.dp, top = 2.dp, bottom = 4.dp))
            }
            content()
        }
    }
}

@Composable
private fun Group(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = palette()
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        if (header != null) BasicText(header.uppercase(), style = text(13.sp, color = secondary()), modifier = Modifier.padding(start = 36.dp, bottom = 6.dp))
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(if (p.dark) Color(0xFF1C1C1E) else Color.White),
            content = content,
        )
        if (footer != null) BasicText(footer, style = text(13.sp, color = secondary()), modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 6.dp))
    }
}

@Composable
private fun Divider(inset: Dp = 64.dp) {
    Box(Modifier.fillMaxWidth().padding(start = inset).height(0.5.dp).background(palette().separator))
}

@Composable
private fun SettingRow(
    icon: ImageVector?, tint: Color, title: String, value: String? = null,
    accent: Boolean = false, chevron: Boolean = true, badge: Boolean = false, last: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val p = palette()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            val tile = if (p.dark) Color(0xFF151517) else tint
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(tile)
                    .then(if (p.dark) Modifier.background(Color.White.copy(alpha = 0.04f)) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = if (p.dark) tint else Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(16.dp))
        }
        BasicText(title, style = text(17.sp, color = if (accent) p.accent else p.menuText), modifier = Modifier.weight(1f))
        if (badge) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFFF3B30)), contentAlignment = Alignment.Center) {
                BasicText("1", style = text(13.sp, FontWeight.SemiBold, Color.White))
            }
            Spacer(Modifier.width(6.dp))
        }
        if (value != null) BasicText(value, style = text(17.sp, color = secondary()), maxLines = 1)
        if (chevron && onClick != null) { Spacer(Modifier.width(6.dp)); Chevron() }
    }
}

@Composable
private fun Chevron() = Icon(Icons.Filled.KeyboardArrowRight, null, tint = secondary().copy(alpha = 0.6f), modifier = Modifier.size(22.dp))

@Composable
private fun CheckRow(title: String, selected: Boolean, last: Boolean = false, onClick: () -> Unit) {
    val p = palette()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(title, style = text(17.sp), modifier = Modifier.weight(1f))
        if (selected) BasicText("✓", style = text(18.sp, FontWeight.SemiBold, p.accent))
    }
}

/** An iOS-style switch: green when on, the knob slides across. */
@Composable
private fun Toggle(title: String, checked: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit) {
    val p = palette()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable { onChange(!checked) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(title, style = text(17.sp), modifier = Modifier.weight(1f))
        val x by androidx.compose.animation.core.animateDpAsState(if (checked) 20.dp else 0.dp, tween(180), label = "knob")
        val track by androidx.compose.animation.animateColorAsState(
            if (checked) Green else if (p.dark) Color(0xFF39393D) else Color(0xFFE9E9EA), tween(180), label = "track",
        )
        Box(Modifier.size(width = 62.dp, height = 28.dp).clip(CircleShape).background(track).padding(2.dp)) {
            Box(Modifier.offset(x = x).size(width = 38.dp, height = 24.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun AppearanceChoice(label: String, id: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = palette()
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) p.accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val (left, right) = when (id) {
            ICON_LOOK_LIGHT -> Color.White to Color.White
            ICON_LOOK_DARK -> Color(0xFF1C1C1E) to Color(0xFF1C1C1E)
            else -> Color.White to Color(0xFF1C1C1E)
        }
        Box(
            Modifier.size(width = 50.dp, height = 50.dp).clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(0.5f to left, 0.5f to right)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color(0xFF8E5BFF)))
        }
        Spacer(Modifier.height(8.dp))
        BasicText(label, style = text(14.sp, if (selected) FontWeight.SemiBold else FontWeight.Normal))
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.size(20.dp).clip(CircleShape).background(if (selected) p.accent else Color.Transparent)
                .then(if (!selected) Modifier.background(secondary().copy(alpha = 0.25f), CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) { if (selected) BasicText("✓", style = text(12.sp, FontWeight.Bold, Color.White)) }
    }
}

/** A slice of wallpaper with a glass dock and folder on it, so the sliders show their effect. */
@Composable
private fun GlassPreview() {
    val p = palette()
    Box(
        Modifier.fillMaxWidth().padding(14.dp).height(220.dp).clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E3C72), Color(0xFF8E5BFF), Color(0xFFFF6FA8), Color(0xFFFFB86B)))),
    ) {
        // Text behind the glass, so you can see how much shows through.
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            BasicText("Your Home Screen", style = text(24.sp, FontWeight.Bold, Color.White))
            BasicText("Glass on the dock, folders and widgets", style = text(15.sp, color = Color.White.copy(alpha = 0.85f)))
            Spacer(Modifier.height(22.dp))
        }
        Box(Modifier.align(Alignment.TopStart).padding(16.dp).size(64.dp).glass(RoundedCornerShape(16.dp), p.glass, p.glassBorder))
        Box(Modifier.align(Alignment.TopEnd).padding(16.dp).size(width = 140.dp, height = 64.dp).glass(RoundedCornerShape(20.dp), p.glass, p.glassBorder))
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp).fillMaxWidth(0.8f).height(42.dp)
                .glass(CircleShape, p.glassStrong, p.glassBorder).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            BasicText("Search", style = text(16.sp, color = Color.White))
        }
    }
}

/**
 * iOS's Liquid Glass slider: a dark capsule with a clear-glass symbol at one end and a filled one
 * at the other, a thin track with a few dots, and a white pill knob. Drag it or tap anywhere.
 */
@Composable
private fun GlassSlider(value: Float, onChange: (Float) -> Unit) {
    val p = palette()
    val sym = if (p.dark) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.55f)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp).clip(CircleShape)
            .background(if (p.dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassSymbol(filled = false, color = sym)
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).height(30.dp)) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val mw = maxWidth
            val knobW = 52.dp
            val travel = with(density) { (mw - knobW).toPx() }
            val knobWpx = with(density) { knobW.toPx() }
            fun at(x: Float) = ((x - knobWpx / 2) / travel).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(travel) { detectTapGestures { onChange(at(it.x)) } }
                    .pointerInput(travel) { detectHorizontalDragGestures { ch, _ -> ch.consume(); onChange(at(ch.position.x)) } },
            ) {
                Box(
                    Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = knobW / 2).height(5.dp).clip(CircleShape)
                        .background(if (p.dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)),
                )
                listOf(0.5f, 0.85f).forEach { t ->
                    Box(
                        Modifier.align(Alignment.CenterStart).offset(x = knobW / 2 + (mw - knobW) * t - 1.5.dp)
                            .size(3.dp).clip(CircleShape).background(sym.copy(alpha = 0.4f)),
                    )
                }
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = (mw - knobW) * value)
                        .size(knobW, 30.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        GlassSymbol(filled = true, color = sym)
    }
}

/** Two overlapping rounded squares: outlined for Clear, filled for Tinted. */
@Composable
private fun GlassSymbol(filled: Boolean, color: Color) {
    Canvas(Modifier.size(width = 26.dp, height = 22.dp)) {
        val r = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
        val s = androidx.compose.ui.geometry.Size(size.width * 0.72f, size.height * 0.72f)
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx())
        drawRoundRect(color, Offset.Zero, s, r, style = stroke)
        val o = Offset(size.width - s.width, size.height - s.height)
        if (filled) drawRoundRect(color, o, s, r) else drawRoundRect(color, o, s, r, style = stroke)
    }
}

/** Home's own icon, as on the website: soft tiles on a blue-to-pink gradient. */
@Composable
fun HomeAppIcon(size: Dp) {
    Canvas(Modifier.size(size).clip(RoundedCornerShape(size * 0.23f))) {
        drawRect(Brush.linearGradient(listOf(Color(0xFF5B8CFF), Color(0xFF8E5BFF), Color(0xFFFF6FA8)), Offset.Zero, Offset(this.size.width, this.size.height)))
        val u = this.size.width / 72f
        fun tile(x: Float, y: Float, w: Float, h: Float, a: Float) = drawRoundRect(
            Color.White.copy(alpha = a), Offset((x - 18) * u, (y - 18) * u),
            androidx.compose.ui.geometry.Size(w * u, h * u), androidx.compose.ui.geometry.CornerRadius(4 * u),
        )
        tile(33f, 33f, 20f, 20f, 0.95f); tile(55f, 33f, 20f, 20f, 0.78f)
        tile(33f, 55f, 20f, 12f, 0.78f); tile(55f, 55f, 20f, 12f, 0.95f)
        tile(33f, 70f, 42f, 8f, 0.5f)
    }
}

/** Release notes as plain lines: Markdown bullets and bold marks dropped, headings skipped. */
fun noteLines(notes: String): List<String> = notes.lines()
    .map { it.trim().removePrefix("-").removePrefix("*").trim().replace("**", "").replace("`", "") }
    .filter { it.isNotBlank() && !it.endsWith(":") && !it.startsWith("Website") && !it.startsWith("Install") && !it.startsWith("On Android") && it != "New" && it != "Fixed" }

@Composable
private fun secondary() = palette().menuSecondary

@Composable
private fun text(size: androidx.compose.ui.unit.TextUnit, weight: FontWeight = FontWeight.Normal, color: Color? = null) =
    TextStyle(fontFamily = Inter, color = color ?: palette().menuText, fontSize = size, fontWeight = weight)

// ---------------------------------------------------------------------------------------------
// Lock Screen

@Composable
private fun LockScreenPage(vm: LauncherViewModel, ui: UiState, m: Metrics) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val p = palette()
    val on by vm.prefs.lockScreen.collectAsState()
    val look = rememberLockLook(vm.prefs)
    Page("Lock Screen", m, onBack = { ui.settingsPage = SettingsPage.MAIN }) {
        item {
            Group(footer = "Home's lock screen shows over Android's when the screen turns on. Swipe up to unlock with your PIN, pattern or fingerprint: your passcode stays with Android. Touch and hold the clock there to customise it.") {
                Toggle("Home Lock Screen", on, last = true) { vm.prefs.setLockScreen(it) }
            }
        }
        item {
            Group(header = "Preview") {
                Box(
                    Modifier.fillMaxWidth().height(250.dp).padding(12.dp).clip(RoundedCornerShape(22.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF1B2A4A), Color(0xFF3A1D3F), Color(0xFF0E0E14)))),
                ) {
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText(lockDate(), style = TextStyle(fontFamily = Inter, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.9f)))
                        LockClock(look, lockTime(context), Modifier.padding(horizontal = 24.dp), clockMaxHeight = 170.dp)
                    }
                }
                Divider(16.dp)
                SettingRow(null, p.accent, "Show Lock Screen", accent = true, chevron = false, last = true) {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(context, LockScreenActivity::class.java)
                                .putExtra(LockScreenActivity.EXTRA_PREVIEW, true)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }
        }
        item {
            Group(header = "Font & Color") {
                // The four typefaces, each showing "12" in itself.
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    LockFonts.forEachIndexed { i, f ->
                        val sel = look.font == i
                        Column(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .background(if (sel) p.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { vm.prefs.setLockFont(i) }.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(
                                "12",
                                style = TextStyle(fontFamily = f.family, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = p.menuText),
                                modifier = Modifier.graphicsLayer { scaleY = f.stretch.coerceAtMost(1.3f) },
                            )
                            BasicText(f.name, style = text(12.sp, color = if (sel) p.accent else secondary()))
                        }
                    }
                }
                LockSlider(look.weight, "Thin", "Heavy") { vm.prefs.setLockWeight(it) }
                Divider(16.dp)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LockColors.forEachIndexed { i, c ->
                        val sel = look.color == i
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(if (sel) p.menuText else Color.Transparent).padding(3.dp)
                                .clip(CircleShape).background(if (p.dark) Color.Black else Color.White).padding(2.dp)
                                .clip(CircleShape).background(c).clickable { vm.prefs.setLockColor(i) },
                        )
                    }
                }
                LockSlider(look.tint, "Faint", "Strong") { vm.prefs.setLockTint(it) }
                Divider(16.dp)
                // Glass or Solid, as iOS's segmented control.
                Row(
                    Modifier.fillMaxWidth().padding(14.dp).clip(CircleShape)
                        .background(if (p.dark) Color(0xFF2C2C2E) else Color(0xFFE9E9EE)).padding(3.dp),
                ) {
                    listOf(true to "Glass", false to "Solid").forEach { (glass, label) ->
                        val sel = look.glass == glass
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(CircleShape)
                                .background(if (sel) (if (p.dark) Color(0xFF636366) else Color.White) else Color.Transparent)
                                .clickable { vm.prefs.setLockGlass(glass) },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(label, style = text(15.sp, if (sel) FontWeight.SemiBold else FontWeight.Normal)) }
                    }
                }
            }
        }
    }
}

/** A plain iOS-style slider with a word at each end. */
@Composable
private fun LockSlider(value: Float, start: String, end: String, onChange: (Float) -> Unit) {
    val p = palette()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(start, style = text(13.sp, color = secondary()))
        Spacer(Modifier.width(10.dp))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).height(30.dp)) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val mw = maxWidth
            val knob = 28.dp
            val travel = with(density) { (mw - knob).toPx() }
            val knobPx = with(density) { knob.toPx() }
            fun at(x: Float) = ((x - knobPx / 2) / travel).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(travel) { detectTapGestures { onChange(at(it.x)) } }
                    .pointerInput(travel) { detectHorizontalDragGestures { ch, _ -> ch.consume(); onChange(at(ch.position.x)) } },
            ) {
                Box(
                    Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = knob / 2).height(4.dp).clip(CircleShape)
                        .background(if (p.dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)),
                )
                Box(Modifier.align(Alignment.CenterStart).offset(x = (mw - knob) * value).size(knob).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White))
            }
        }
        Spacer(Modifier.width(10.dp))
        BasicText(end, style = text(13.sp, color = secondary()))
    }
}
