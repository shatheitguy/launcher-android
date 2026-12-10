package com.shatheitguy.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shatheitguy.launcher.core.AppItem
import com.shatheitguy.launcher.core.FolderItem
import com.shatheitguy.launcher.core.GridPacker
import com.shatheitguy.launcher.core.PageOps
import com.shatheitguy.launcher.core.WidgetItem

// ---------------------------------------------------------------------------------------------
// The + menu in edit mode, like iOS's Edit menu

@Composable
fun EditMenu(ui: UiState, m: Metrics) {
    val p = palette()
    if (ui.editMenu) {
        Box(Modifier.fillMaxSize().clickable(remember0(), null) { ui.editMenu = false })
    }
    AnimatedVisibility(
        ui.editMenu,
        enter = fadeIn(tween(140)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.6f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)),
        exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.8f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)),
        modifier = Modifier.padding(top = ((m.topInset - 32.dp) / 2 + 2.dp).coerceAtLeast(4.dp) + 40.dp, start = 14.dp),
    ) {
        Column(
            Modifier.width(214.dp).clip(RoundedCornerShape(22.dp))
                .background(if (p.dark) Color(0xE6252527) else Color(0xEBF6F6F8))
                .padding(vertical = 6.dp),
        ) {
            fun go(action: () -> Unit) { ui.editMenu = false; action() }
            MenuItem("Add Widget", Icons.Filled.Add) { go { ui.widgetPicker = true } }
            MenuItem("Customize", Icons.Filled.Face) { go { ui.settingsPage = SettingsPage.ICONS; ui.settingsOpen = true } }
            MenuItem("Edit Wallpaper", Icons.Filled.Star) { go { ui.settingsPage = SettingsPage.WALLPAPER; ui.settingsOpen = true } }
            MenuItem("Edit Pages", Icons.Filled.List) { go { ui.editPages = true } }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().height(0.5.dp).background(p.separator))
            MenuItem("Settings", Icons.Filled.Settings) { go { ui.settingsPage = SettingsPage.MAIN; ui.settingsOpen = true } }
        }
    }
}

@Composable
private fun remember0() = androidx.compose.runtime.remember { MutableInteractionSource() }

@Composable
private fun MenuItem(title: String, icon: ImageVector, onClick: () -> Unit) {
    val p = palette()
    // iOS 26 menus: symbol first, then the label; compact rows.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.menuText, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        BasicText(title, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 15.sp))
    }
}

@Composable
private fun MenuLine() = Box(Modifier.fillMaxWidth().height(0.5.dp).background(palette().separator))

// ---------------------------------------------------------------------------------------------
// Edit Pages: every Home Screen page as a card; move it, or remove it (apps stay in the App Library)

@Composable
fun EditPagesSheet(vm: LauncherViewModel, ui: UiState, m: Metrics) {
    val layout = vm.layout ?: return
    val grid = vm.spec?.grid ?: return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pages = layout.pages
    val count = pages.size + 1 // the pages, then the Add Page tile
    val cols = when {
        m.isTablet -> if (count <= 4) count.coerceAtLeast(2) else 4
        count <= 4 -> 2
        else -> 3
    }
    val gap = 22.dp
    val side = 28.dp
    val tileW = ((m.screenW - side * 2 - gap * (cols - 1)) / cols).coerceAtMost(210.dp)
    val tileH = tileW * (m.screenH / m.screenW)
    val rowH = tileH + 18.dp
    // Touch and hold a page, then drag it to a new place; it moves when you let go.
    var dragFrom by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    var dragOffset by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    val stepX = with(density) { (tileW + gap).toPx() }
    val stepY = with(density) { (rowH + gap).toPx() }
    fun hovered(): Int {
        if (dragFrom < 0) return -1
        val c = (dragFrom % cols + (dragOffset.x / stepX).let { kotlin.math.round(it).toInt() }).coerceIn(0, cols - 1)
        val r = (dragFrom / cols + (dragOffset.y / stepY).let { kotlin.math.round(it).toInt() }).coerceAtLeast(0)
        return (r * cols + c).coerceIn(0, pages.lastIndex)
    }
    val target = hovered()
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f)).clickable(remember0(), null) { ui.editPages = false },
    ) {
        Box(Modifier.align(Alignment.TopEnd).padding(top = ((m.topInset - 32.dp) / 2 + 2.dp).coerceAtLeast(4.dp), end = 14.dp)) {
            Pill(onClick = { ui.editPages = false }) {
                BasicText("Done", style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            }
        }
        Column(
            Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(vertical = m.topInset + 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val rows = (count + cols - 1) / cols
            for (r in 0 until rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (c in 0 until cols) {
                        val i = r * cols + c
                        when {
                            i < pages.size -> {
                                // Where this page shows while another is dragged over the grid.
                                val shownAt = when {
                                    dragFrom < 0 || i == dragFrom -> i
                                    dragFrom < target && i in (dragFrom + 1)..target -> i - 1
                                    dragFrom > target && i in target until dragFrom -> i + 1
                                    else -> i
                                }
                                val dx = with(density) { ((tileW + gap) * (shownAt % cols - c).toFloat()).toPx() }
                                val dy = with(density) { ((rowH + gap) * (shownAt / cols - r).toFloat()).toPx() }
                                val ax by androidx.compose.animation.core.animateFloatAsState(dx, androidx.compose.animation.core.spring<Float>(dampingRatio = 0.8f, stiffness = 500f), label = "x")
                                val ay by androidx.compose.animation.core.animateFloatAsState(dy, androidx.compose.animation.core.spring<Float>(dampingRatio = 0.8f, stiffness = 500f), label = "y")
                                val dragging = i == dragFrom
                                PageTile(
                                    vm, pages[i], grid, tileW, tileH,
                                    removable = PageOps.canRemove(layout, i) && pages.size > 1,
                                    hasWidgets = !PageOps.canRemove(layout, i),
                                    modifier = Modifier
                                        .graphicsLayer {
                                            translationX = if (dragging) dragOffset.x else ax
                                            translationY = if (dragging) dragOffset.y else ay
                                            val k = if (dragging) 1.06f else 1f
                                            scaleX = k; scaleY = k
                                        }
                                        .then(if (dragging) Modifier.zIndex(1f) else Modifier)
                                        .pointerInput(i, pages.size) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { dragFrom = i; dragOffset = Offset.Zero },
                                                onDrag = { ch, d -> ch.consume(); dragOffset += d },
                                                onDragEnd = {
                                                    val to = hovered()
                                                    if (to >= 0 && to != dragFrom) { val f = dragFrom; vm.edit { l, _ -> PageOps.move(l, f, to) } }
                                                    dragFrom = -1; dragOffset = Offset.Zero
                                                },
                                                onDragCancel = { dragFrom = -1; dragOffset = Offset.Zero },
                                            )
                                        },
                                    onRemove = { vm.edit { l, _ -> PageOps.remove(l, i) } },
                                )
                            }
                            i == pages.size -> AddPageTile(tileW, tileH) { vm.edit { l, _ -> PageOps.add(l) } }
                            else -> Spacer(Modifier.width(tileW))
                        }
                    }
                }
                if (r < rows - 1) Spacer(Modifier.height(gap))
            }
            Spacer(Modifier.height(18.dp))
            BasicText(
                "Touch and hold a page to move it.",
                style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, textAlign = TextAlign.Center),
            )
        }
    }
}

@Composable
private fun PageTile(
    vm: LauncherViewModel, page: List<com.shatheitguy.launcher.core.HomeItem>, grid: com.shatheitguy.launcher.core.GridSize,
    w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, removable: Boolean, hasWidgets: Boolean,
    modifier: Modifier, onRemove: () -> Unit,
) {
    val p = palette()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(w, h)) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(w * 0.12f))
                    .glass(RoundedCornerShape(w * 0.12f), p.glass, p.glassBorder)
                    .clickable(remember0(), null) {},
            ) { PageThumb(vm, page, grid, w) }
            // iOS's minus badge, sitting half off the corner.
            if (removable) Box(
                Modifier.offset((-8).dp, (-8).dp).size(26.dp).clip(CircleShape).background(Color(0xFFE5E5EA))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(width = 11.dp, height = 2.dp).background(Color.Black.copy(alpha = 0.8f))) }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            if (hasWidgets) "Has widgets" else if (page.none { it !is com.shatheitguy.launcher.core.GapItem }) "Empty" else " ",
            style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp),
        )
    }
}

@Composable
private fun AddPageTile(w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(w, h).clip(RoundedCornerShape(w * 0.12f)).background(Color.White.copy(alpha = 0.10f))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.height(8.dp))
                BasicText("Add Page", style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
            }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(" ", style = TextStyle(fontFamily = Inter, fontSize = 11.sp))
    }
}

/** A miniature of one page: its icons, folders and widgets where they sit. */
@Composable
private fun PageThumb(vm: LauncherViewModel, page: List<com.shatheitguy.launcher.core.HomeItem>, grid: com.shatheitguy.launcher.core.GridSize, w: androidx.compose.ui.unit.Dp) {
    val cell = w / (grid.cols + 0.6f)
    val pad = cell * 0.3f
    val placed = GridPacker.pack(page, grid).placed
    Box(Modifier.fillMaxSize().padding(start = pad, top = pad * 2)) {
        placed.forEach { pl ->
            val x = cell * pl.col
            val y = cell * 1.15f * pl.row
            val icon = cell * 0.72f
            Box(Modifier.offset(x + (cell - icon) / 2, y)) {
                when (val it = pl.item) {
                    is AppItem -> IconImage(vm.repo.icons[it.key], icon)
                    is FolderItem -> FolderTile(it, vm.repo.icons, icon)
                    is WidgetItem -> Box(
                        Modifier.size(cell * it.cols - (cell - icon), cell * 1.15f * it.rows - cell * 0.4f)
                            .clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.35f)),
                    )
                    else -> Unit
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The update card, as in the Files and Photos apps

@Composable
fun UpdateCard(vm: LauncherViewModel) {
    val u = vm.updates
    val r = u.prompt ?: return
    val p = palette()
    val raw = u.progress
    val downloading = raw != null
    val ready = u.ready != null
    val progress by animateFloatAsState(raw ?: if (ready) 1f else 0f, tween(260), label = "dl")
    val pulse = rememberInfiniteTransition(label = "pulse")
    val breathe by pulse.animateFloat(1f, 1.06f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
    val spin by pulse.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "s")
    val gradient = listOf(Color(0xFF5B8CFF), Color(0xFF8E5BFF), Color(0xFFFF6FA8), Color(0xFF5B8CFF))
    val cardBg = if (p.dark) Color(0xFF1C1C1E) else Color.White
    val size = r.apk?.size ?: 0L
    Dialog(onDismissRequest = { if (!downloading) u.prompt = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 28.dp).widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(cardBg)
                .padding(horizontal = 22.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(120.dp).graphicsLayer { alpha = if (downloading) 0.55f else 0.3f; scaleX = breathe; scaleY = breathe }
                        .clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF8E5BFF).copy(alpha = 0.6f), Color.Transparent))),
                )
                Canvas(Modifier.size(124.dp)) {
                    val stroke = 6.dp.toPx()
                    val inset = stroke / 2
                    val arc = Size(this.size.width - stroke, this.size.height - stroke)
                    drawArc(if (p.dark) Color(0xFF2C2C2E) else Color(0xFFEDEDF0), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                    if (downloading || ready) rotate(if (downloading && progress < 0.02f) spin else 0f) {
                        drawArc(
                            Brush.sweepGradient(gradient), -90f, if (downloading && progress < 0.02f) 60f else 360f * progress, false,
                            Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                    }
                }
                Box(Modifier.graphicsLayer { val k = if (downloading) breathe else 1f; scaleX = k; scaleY = k }) { HomeAppIcon(84.dp) }
            }
            Spacer(Modifier.height(14.dp))
            BasicText(
                when { ready -> "Ready to Install"; downloading -> "Downloading…"; else -> "Update Available" },
                style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 22.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("Home ${u.installed}  →  ", style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 14.sp))
                Box(Modifier.clip(CircleShape).background(p.accent.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 2.dp)) {
                    BasicText(r.version, style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                }
                if (size > 0) BasicText("  ·  ${fmtBytes(size)}", style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 14.sp))
            }
            val notes = noteLines(r.notes)
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 160.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (p.dark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                        .verticalScroll(rememberScrollState()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText("What's New", style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                    notes.take(12).forEach { n ->
                        Row {
                            Box(Modifier.padding(top = 7.dp).size(5.dp).clip(CircleShape).background(p.accent))
                            Spacer(Modifier.width(8.dp))
                            BasicText(n, style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 13.sp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(CircleShape)
                    .background(if (downloading) (if (p.dark) Color(0xFF2C2C2E) else Color(0xFFEDEDF0)) else Color.Transparent)
                    .clickable(enabled = !downloading) { u.getUpdate() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.align(Alignment.CenterStart).fillMaxHeight()
                        .fillMaxWidth(if (downloading) progress.coerceIn(0.04f, 1f) else 1f)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF5B8CFF), Color(0xFF8E5BFF), Color(0xFFFF6FA8)))),
                )
                BasicText(
                    when {
                        downloading -> "${(progress * 100).toInt()}%" + if (size > 0) "  ·  ${fmtBytes((size * progress).toLong())} of ${fmtBytes(size)}" else ""
                        ready -> "Install Now"
                        else -> "Update Now"
                    },
                    style = TextStyle(fontFamily = Inter, color = if (downloading && progress < 0.45f) p.menuText else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (downloading) "You can keep using Home" else "Later",
                style = TextStyle(fontFamily = Inter, color = if (downloading) p.menuSecondary else p.menuText, fontSize = 16.sp),
                modifier = Modifier.clip(CircleShape).clickable { u.prompt = null }.padding(10.dp),
            )
        }
    }
}

private fun fmtBytes(b: Long): String = when {
    b >= 1_000_000 -> "%.1f MB".format(b / 1_000_000.0)
    b >= 1_000 -> "%.0f KB".format(b / 1_000.0)
    else -> "$b bytes"
}
