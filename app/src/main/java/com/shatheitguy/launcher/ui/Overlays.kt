package com.shatheitguy.launcher.ui

import android.content.pm.ShortcutInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.shatheitguy.launcher.core.AppItem
import com.shatheitguy.launcher.core.FolderItem
import com.shatheitguy.launcher.core.WidgetItem
import com.shatheitguy.launcher.core.builtin
import com.shatheitguy.launcher.core.WidgetSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt

private val noRipple @Composable get() = remember { MutableInteractionSource() }

/** Remembers the last non-null value so an overlay can animate out after its state is cleared. */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val holder = remember { mutableStateOf(value) }
    if (value != null) holder.value = value
    return holder.value
}

fun originOf(bounds: Rect?, m: Metrics, density: Float): TransformOrigin {
    if (bounds == null) return TransformOrigin.Center
    val w = m.screenW.value * density
    val h = m.screenH.value * density
    return TransformOrigin((bounds.center.x / w).coerceIn(0f, 1f), (bounds.center.y / h).coerceIn(0f, 1f))
}

// ---------------------------------------------------------------------------------------------
// Folder

@Composable
fun FolderOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, jiggleTime: State<Float>?) {
    val density = LocalDensity.current
    val fid = ui.openFolderId
    val live = fid?.let { (ui.previewLayout ?: vm.layout)?.folder(it) }
    // A folder emptied by dragging its last app out simply closes.
    LaunchedEffect(fid, live == null) { if (fid != null && live == null && ui.drag == null) ui.closeFolder() }
    val folder = rememberLast(live)
    val origin = originOf(ui.folderOrigin, m, density.density)
    AnimatedVisibility(
        visible = live != null,
        enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.78f, stiffness = 420f), initialScale = 0.18f, transformOrigin = origin),
        exit = fadeOut(tween(200)) + scaleOut(spring(dampingRatio = 1f, stiffness = 520f), targetScale = 0.18f, transformOrigin = origin),
    ) {
        if (folder != null) FolderContent(vm, ui, host, m, folder, jiggleTime)
    }
}

@Composable
private fun FolderContent(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, folder: FolderItem, jiggleTime: State<Float>?) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val p = palette()
    val cols = if (m.isTablet) 4 else 3
    val perPage = cols * cols
    val panelW = minOf(m.screenW.value * 0.84f, if (m.isTablet) 560f else 350f).dp
    val pad = if (m.isTablet) 26.dp else 18.dp
    val cellW = (panelW - pad * 2) / cols
    val labelH = 20.dp
    val cellH = m.icon + labelH + if (m.isTablet) 22.dp else 16.dp
    val panelH = cellH * cols + pad * 2
    val pages = ceil(folder.apps.size / perPage.toFloat()).toInt().coerceAtLeast(1)
    val pager = rememberPagerState { pages }
    var name by remember(folder.folderId) { mutableStateOf(folder.name) }
    val editing = ui.jiggle || ui.renamingFolder

    fun commitName() {
        val n = name.trim()
        if (n != folder.name) vm.renameFolder(folder.folderId, n)
    }

    Box(
        Modifier
            .fillMaxSize()
            .clickable(noRipple, null) { commitName(); ui.closeFolder() },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.offset(y = (-24).dp)) {
            if (editing) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(ui.renamingFolder) { if (ui.renamingFolder) runCatching { focus.requestFocus() } }
                Box(
                    Modifier
                        .width(panelW)
                        .glass(RoundedCornerShape(14.dp), p.glassStrong, p.glassBorder)
                        .clickable(noRipple, null) {}
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        singleLine = true,
                        textStyle = LauncherText.folderTitle.copy(fontSize = 24.sp, textAlign = TextAlign.Center, shadow = null),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commitName(); ui.renamingFolder = false }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
            } else {
                BasicText(
                    folder.name.ifBlank { " " },
                    style = LauncherText.folderTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = panelW),
                )
            }
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .width(panelW)
                    .height(panelH)
                    .glass(RoundedCornerShape(if (m.isTablet) 44.dp else 38.dp), p.glass, p.glassBorder)
                    .clickable(noRipple, null) {}
                    .onGloballyPositioned { c ->
                        val r = c.boundsInRoot()
                        with(density) {
                            ui.folderGeometry = FolderGeometry(
                                folderId = folder.folderId,
                                panel = r,
                                gridLeft = r.left + pad.toPx(),
                                gridTop = r.top + pad.toPx(),
                                cellW = cellW.toPx(),
                                cellH = cellH.toPx(),
                                cols = cols,
                                perPage = perPage,
                                page = pager.currentPage,
                            )
                        }
                    }
            ) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        folder.apps.drop(page * perPage).take(perPage).forEachIndexed { i, key ->
                            val c = i % cols
                            val r = i / cols
                            Box(Modifier.offset(x = cellW * c, y = cellH * r)) {
                                FolderApp(vm, ui, host, m, folder, key, cellW, cellH, jiggleTime, haptic)
                            }
                        }
                    }
                }
            }
            if (pages > 1) {
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(pages) { i ->
                        Box(Modifier.size(7.dp).background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else 0.4f), CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderApp(
    vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, folder: FolderItem, key: String,
    cellW: Dp, cellH: Dp, jiggleTime: State<Float>?, haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
) {
    val density = LocalDensity.current
    val item = AppItem(key)
    val app = vm.appsByKey[key]
    val coords = rememberCoords()
    val iconTop = 8.dp
    val iconLeftPx = with(density) { ((cellW - m.icon) / 2).toPx() }
    val iconTopPx = with(density) { iconTop.toPx() }
    val iconPx = with(density) { m.icon.toPx() }
    var pressed by remember { mutableStateOf(false) }
    val landing = ui.landing
    if (landing != null && !landing.merge && landing.item.id == item.id) LaunchedEffect(landing) {
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        landing.target = coords.value?.boundsInRootSafe()
    }
    Box(
        Modifier
            .width(cellW)
            .height(cellH)
            .alpha(if (ui.drag?.item?.id == item.id || ui.landing?.let { !it.merge && it.item.id == item.id } == true) 0f else 1f)
            .launcherPress(
                ui, ui.jiggle, haptic, { coords.value },
                onPress = { pressed = it && !ui.jiggle },
                onTap = { local ->
                    if (ui.jiggle) {
                        if (minusHit(local, iconLeftPx, iconTopPx, iconPx)) ui.alert = AlertState.RemoveApp(item, inFolder = true, onHome = true)
                    } else if (app != null) {
                        coords.value?.boundsInRootSafe()?.let { host.launch(app, it) }
                    }
                },
                onLongPress = { b -> ui.menu = MenuState(item, b, MenuSource.FOLDER) },
                onDragStart = { pos, b -> ui.startDrag(item, pos, b, fromLibrary = false) },
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        IconWithLabel(
            icon = { IconImage(vm.repo.icons[key], m.icon) },
            label = app?.label ?: "",
            iconSize = m.icon,
            showLabel = true,
            labelStyle = m.labelStyle.copy(fontSize = if (m.isTablet) 13.sp else 11.5.sp),
            badge = vm.badgeFor(key),
            showMinus = ui.jiggle,
            cellWidth = cellW,
            modifier = Modifier.padding(top = iconTop),
            iconModifier = Modifier.trackCoords(coords).jiggle(ui.jiggle, jiggleTime, key.hashCode()),
            pressed = pressed,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Quick-action menu (touch and hold)

private data class MenuRow(
    val title: String,
    val icon: ImageVector? = null,
    val bitmap: ImageBitmap? = null,
    val destructive: Boolean = false,
    val checked: Boolean = false,
    val action: () -> Unit,
)

@Composable
fun ContextMenuOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val density = LocalDensity.current
    val live = ui.menu
    val menu = rememberLast(live)
    AnimatedVisibility(
        visible = live != null,
        enter = fadeIn(tween(140)) + scaleIn(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium), initialScale = 0.85f, transformOrigin = originOf(menu?.bounds, m, density.density)),
        exit = fadeOut(tween(120)),
    ) {
        if (menu != null) MenuContent(vm, ui, host, m, menu)
    }
}

@Composable
private fun MenuContent(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, menu: MenuState) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val p = palette()
    val item = menu.item
    var shortcuts by remember(menu) { mutableStateOf<List<Pair<ShortcutInfo, ImageBitmap?>>>(emptyList()) }
    val app = (item as? AppItem)?.let { vm.appsByKey[it.key] }
    LaunchedEffect(menu) {
        if (app != null) {
            shortcuts = withContext(Dispatchers.IO) {
                Actions.shortcuts(context, app).map { s ->
                    s to runCatching { Actions.shortcutIcon(context, s)?.toBitmap(64, 64)?.asImageBitmap() }.getOrNull()
                }
            }
        }
    }
    fun close() { ui.menu = null }

    val actions = ArrayList<MenuRow>()
    val system = ArrayList<MenuRow>()
    when (item) {
        is com.shatheitguy.launcher.core.GapItem -> Unit
        is AppItem -> {
            shortcuts.forEach { (s, icon) ->
                actions += MenuRow((s.shortLabel ?: s.longLabel ?: "").toString(), bitmap = icon) {
                    close(); host.startShortcut(s, menu.bounds)
                }
            }
            if (menu.source == MenuSource.LIBRARY) {
                if (item.key !in (vm.layout?.placedApps() ?: emptySet())) {
                    system += MenuRow("Add to Home Screen", Icons.Filled.Add) { close(); vm.addToHome(item.key, ui.currentPage.coerceAtMost((vm.layout?.pages?.size ?: 1) - 1)) }
                }
                if (app != null) system += MenuRow("App Info", Icons.Filled.Info) { close(); host.appInfo(app, menu.bounds) }
                if (app?.canUninstall == true) system += MenuRow("Delete App", Icons.Filled.Delete, destructive = true) { close(); host.uninstall(app) }
            } else {
                if (!ui.locked) system += MenuRow("Edit Home Screen", Icons.Filled.Edit) { close(); ui.jiggle = true }
                if (app != null) system += MenuRow("App Info", Icons.Filled.Info) { close(); host.appInfo(app, menu.bounds) }
                system += MenuRow("Remove App", Icons.Filled.Close, destructive = true) {
                    close(); ui.alert = AlertState.RemoveApp(item, inFolder = menu.source == MenuSource.FOLDER, onHome = true)
                }
            }
        }
        is FolderItem -> {
            system += MenuRow("Rename", Icons.Filled.Create) { close(); ui.openFolder(item, menu.bounds); ui.renamingFolder = true }
            if (!ui.locked) system += MenuRow("Edit Home Screen", Icons.Filled.Edit) { close(); ui.jiggle = true }
        }
        is WidgetItem -> {
            if (!ui.locked) system += MenuRow("Edit Home Screen", Icons.Filled.Edit) { close(); ui.jiggle = true }
            system += MenuRow("Remove Widget", Icons.Filled.Close, destructive = true) { close(); vm.removeFromHome(item.id) }
        }
    }
    // A widget's sizes: a row of little shapes across the top, as on iOS, the current one lit.
    val sizes = (item as? WidgetItem)?.let { w ->
        val grid = vm.spec?.grid
        WidgetSize.entries.filter { grid == null || (it.cols <= grid.cols && it.rows <= grid.rows) }
    }.orEmpty()

    val b = menu.bounds
    val margin = with(density) { 12.dp.toPx() }
    val gap = with(density) { 12.dp.toPx() }
    Box(Modifier.fillMaxSize().clickable(noRipple, null) { close() }) {
        // The item, lifted.
        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset(b.left.roundToInt(), b.top.roundToInt()) }
                .size(with(density) { b.width.toDp() }, with(density) { b.height.toDp() })
                .graphicsLayer { scaleX = 1.06f; scaleY = 1.06f }
        ) {
            when (item) {
        is com.shatheitguy.launcher.core.GapItem -> Unit
                is AppItem -> IconImage(vm.repo.icons[item.key], with(density) { b.width.toDp() })
                is FolderItem -> FolderTile(item, vm.repo.icons, with(density) { b.width.toDp() })
                is WidgetItem -> item.builtin?.let {
                    BuiltinWidgetView(it, item.size, vm.weather.now.value, vm.weather.allowed.value, Modifier.fillMaxSize())
                } ?: Box(Modifier.fillMaxSize().glass(smoothRect(22.dp), p.glassStrong, p.glassBorder))
            }
        }
        Layout(
            content = {
                // As on iOS: one rounded frosted card, icons before the words, no lines between
                // rows; shortcuts and Home's own actions apart, with a thin gap between.
                Column(
                    Modifier
                        .width(260.dp)
                        .glass(RoundedCornerShape(26.dp), p.menu, p.glassBorder)
                        .clickable(noRipple, null) {}
                        .padding(vertical = 6.dp),
                ) {
                    if (sizes.isNotEmpty()) {
                        val w = item as WidgetItem
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            sizes.forEach { size ->
                                SizeButton(size, selected = w.size == size) { close(); vm.resizeWidget(w.widgetId, size) }
                            }
                        }
                        if (actions.isNotEmpty() || system.isNotEmpty()) MenuGap()
                    }
                    actions.forEach { MenuRowView(it) }
                    if (actions.isNotEmpty() && system.isNotEmpty()) MenuGap()
                    system.forEach { MenuRowView(it) }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val card = measurables.first().measure(Constraints())
            layout(constraints.maxWidth, constraints.maxHeight) {
                val below = b.bottom + gap + card.height < constraints.maxHeight - margin * 2
                val y = if (below) b.bottom + gap else (b.top - gap - card.height).coerceAtLeast(margin)
                val x = if (b.center.x < constraints.maxWidth / 2f) b.left else b.right - card.width
                card.place(
                    x.coerceIn(margin, maxOf(margin, constraints.maxWidth - card.width - margin)).roundToInt(),
                    y.roundToInt(),
                )
            }
        }
    }
}

@Composable
private fun MenuRowView(row: MenuRow) {
    val p = palette()
    val color = if (row.destructive) p.destructive else p.menuText
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = row.action)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when {
                row.bitmap != null -> Image(row.bitmap, null, Modifier.size(24.dp))
                row.icon != null -> Icon(row.icon, null, tint = color, modifier = Modifier.size(21.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        BasicText(
            row.title,
            style = TextStyle(fontFamily = Inter, color = color, fontSize = 17.sp, letterSpacing = (-0.2).sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The thin gap between a menu's groups. */
@Composable
private fun MenuGap() = Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(0.5.dp).background(palette().separator.copy(alpha = 0.35f)))

/** One of a widget's sizes, drawn as its shape (a square, a wide bar, a big square); the current one lit. */
@Composable
private fun SizeButton(size: WidgetSize, selected: Boolean, onClick: () -> Unit) {
    val p = palette()
    Box(
        Modifier
            .size(52.dp, 44.dp)
            .background(if (selected) p.menuText.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(30.dp, 26.dp)) {
            // Each size's shape at a fixed glyph size: square, wide, big square.
            val (gw, gh) = when (size) {
                WidgetSize.SMALL -> 15.dp to 15.dp
                WidgetSize.MEDIUM -> 28.dp to 15.dp
                WidgetSize.LARGE -> 24.dp to 24.dp
            }
            val w = gw.toPx()
            val h = gh.toPx()
            val tl = androidx.compose.ui.geometry.Offset((this.size.width - w) / 2f, (this.size.height - h) / 2f)
            drawRoundRect(
                p.menuText, tl, androidx.compose.ui.geometry.Size(w, h),
                androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx()),
            )
            // A line of "content", as iOS's glyphs have.
            val inset = 4.dp.toPx()
            drawLine(
                p.menuText,
                androidx.compose.ui.geometry.Offset(tl.x + inset, tl.y + inset + 1.dp.toPx()),
                androidx.compose.ui.geometry.Offset(tl.x + w - inset, tl.y + inset + 1.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Alerts

@Composable
fun AlertOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val live = ui.alert
    val alert = rememberLast(live)
    AnimatedVisibility(
        visible = live != null,
        enter = fadeIn(tween(120)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), initialScale = 1.15f),
        exit = fadeOut(tween(120)),
    ) {
        if (alert == null) return@AnimatedVisibility
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).clickable(noRipple, null) { },
            contentAlignment = Alignment.Center,
        ) {
            when (alert) {
                is AlertState.RemoveApp -> {
                    val app = vm.appsByKey[alert.item.key]
                    val label = app?.label ?: "App"
                    val buttons = buildList {
                        if (app?.canUninstall == true) add(Triple("Delete App", true, false) to {
                            ui.alert = null; host.uninstall(app)
                        })
                        add(Triple("Remove from Home Screen", false, false) to {
                            ui.alert = null; vm.removeFromHome(alert.item.id)
                        })
                        add(Triple("Cancel", false, true) to { ui.alert = null })
                    }
                    IosAlert(
                        title = "Remove “$label”?",
                        message = if (app?.canUninstall == true)
                            "Removing from Home Screen will keep the app in your App Library. Deleting it uninstalls it."
                        else "Removing from Home Screen will keep the app in your App Library.",
                        buttons = buttons,
                    )
                }
                AlertState.ArrangeByCategory -> IosAlert(
                    title = "Group apps into folders?",
                    message = "Everyday apps stay as icons; every other app goes into a folder for its category. Your dock and widgets stay.",
                    buttons = listOf(
                        Triple("Group Apps", false, true) to { ui.alert = null; ui.settingsOpen = false; vm.arrangeByCategory() },
                        Triple("Cancel", false, false) to { ui.alert = null },
                    ),
                )
                AlertState.ResetLayout -> IosAlert(
                    title = "Reset Home Screen?",
                    message = "Your Home Screen goes back to the starting layout, with every app as its own icon. Widgets are removed; apps stay in the App Library.",
                    buttons = listOf(
                        Triple("Reset", true, false) to { ui.alert = null; ui.settingsOpen = false; vm.resetLayout() },
                        Triple("Cancel", false, true) to { ui.alert = null },
                    ),
                )
            }
        }
    }
}

/** Buttons: (title, destructive, bold) to action. */
@Composable
fun IosAlert(title: String, message: String, buttons: List<Pair<Triple<String, Boolean, Boolean>, () -> Unit>>) {
    val p = palette()
    Column(
        Modifier
            .width(280.dp)
            .background(p.menu, RoundedCornerShape(16.dp))
            .clickable(noRipple, null) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(18.dp))
        BasicText(title, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center), modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(4.dp))
        BasicText(message, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 13.sp, textAlign = TextAlign.Center), modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(18.dp))
        buttons.forEach { (spec, action) ->
            val (label, destructive, bold) = spec
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.separator))
            Box(
                Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    label,
                    style = TextStyle(fontFamily = Inter, 
                        color = if (destructive) p.destructive else p.accent,
                        fontSize = 17.sp,
                        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                )
            }
        }
    }
}
