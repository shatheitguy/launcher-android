package com.shatheitguy.launcher.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.core.AppItem
import com.shatheitguy.launcher.core.AppKey
import com.shatheitguy.launcher.core.LibraryGroup
import com.shatheitguy.launcher.core.SearchRanker
import com.shatheitguy.launcher.data.AppInfo
import kotlinx.coroutines.launch

/** The last page: every app, grouped automatically, with search and an A–Z list. */
@Composable
fun AppLibraryPage(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, pager: PagerState, page: Int) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val onPage = pager.currentPage == page
    LaunchedEffect(onPage) {
        if (!onPage) { ui.librarySearch = false; query = "" }
    }
    LaunchedEffect(ui.librarySearch) {
        if (ui.librarySearch) runCatching { focus.requestFocus() } else { query = ""; focusManager.clearFocus() }
    }
    // Tablets: as on iPad, a block of folders centred on the screen (four a row in landscape,
    // three larger ones in portrait).
    val hPad = if (m.isTablet) (m.screenW - tabletCard(m) * tabletCols(m) - tabletGap(m) * (tabletCols(m) - 1)) / 2 else 20.dp

    // Darker than the Home Screen, so the wallpaper's own text and pictures stay in the background
    // (they're also blurred where Android allows it).
    // Without Android's blur (some phones, battery saver) the wallpaper would show through sharp:
    // a much darker backing instead. Searching, the list needs it darker still, as on iOS.
    val scrim by androidx.compose.animation.core.animateFloatAsState(
        when {
            ui.librarySearch -> if (ui.blurAvailable) 0.62f else 0.82f
            else -> if (ui.blurAvailable) 0.42f else 0.66f
        },
        androidx.compose.animation.core.tween(220), label = "libraryScrim",
    )
    // In edit mode the + and Done buttons sit at the top; the search field moves down under them.
    val editShift by androidx.compose.animation.core.animateDpAsState(if (ui.jiggle) 44.dp else 0.dp, label = "editShift")
    // Drawn by the Home Screen over the whole screen, fading in with the swipe (see LauncherRoot):
    // on the page itself its edge slid in as a dark band.
    ui.libraryScrim = scrim
    Box(Modifier.fillMaxSize()) {
        // The top of the page (status bar and search field) on a calmer, darker band that fades
        // into the page, so wallpaper text up there doesn't sit around the field: one surface, as on iOS.
        Box(
            Modifier.fillMaxWidth().height(m.topInset + 10.dp + editShift + 40.dp + 44.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = if (ui.blurAvailable) 0.30f else 0.55f),
                        0.62f to Color.Black.copy(alpha = if (ui.blurAvailable) 0.22f else 0.42f),
                        1f to Color.Transparent,
                    )
                )
        )
        // The folders scroll up underneath the search field and fade out as they pass under it,
        // as on iOS: one page, not a bar sitting on top of a separate list.
        val fieldTop = m.topInset + editShift + if (m.isTablet) 30.dp else 10.dp
        val fieldH = if (m.isTablet) 40.dp else 44.dp
        val gridTop = fieldTop + fieldH + if (m.isTablet) 44.dp else 24.dp
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val clear = (fieldTop + fieldH * 0.5f).toPx()
                    val solid = gridTop.toPx()
                    drawRect(
                        androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = clear, endY = solid),
                        size = androidx.compose.ui.geometry.Size(size.width, solid),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                },
        ) {
            if (ui.librarySearch) {
                AlphabeticalList(vm, ui, host, m, query, hPad, gridTop)
            } else {
                LibraryGrid(vm, ui, host, m, hPad, gridTop)
            }
        }
        // On tablets the field is centred and kept to a comfortable width, as on iPad; on phones it
        // runs across the page, as on iPhone.
        Row(
            Modifier.fillMaxWidth().padding(top = fieldTop).padding(horizontal = hPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "App Library",
                active = ui.librarySearch,
                onActivate = { ui.librarySearch = true },
                onSubmit = {
                    rankApps(vm, query).firstOrNull()?.let { host.launch(it, null) }
                },
                focus = focus,
                // A pill: on tablets a short one about two folders wide, as on iPad; on phones it
                // runs across the page, as on iPhone.
                modifier = if (m.isTablet) Modifier.width(tabletCard(m) * 2 + tabletGap(m) * 1.4f) else Modifier.weight(1f),
                centeredPlaceholder = !ui.librarySearch,
                pill = true,
                height = fieldH,
            )
            if (ui.librarySearch) {
                BasicText(
                    "Cancel",
                    style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 17.sp),
                    modifier = Modifier.clickable { ui.librarySearch = false }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}

/** Folders a row in a tablet's App Library: four in landscape, three in portrait. */
private fun tabletCols(m: Metrics): Int = if (m.spec.isLandscape) 4 else 3

/**
 * A folder's size in a tablet's App Library, as on iPad: compact in landscape (about 136 dp on an
 * 800 dp tall screen); larger in portrait, so the page fills like a portrait page (about 176 dp
 * on an 800 dp wide one).
 */
private fun tabletCard(m: Metrics): Dp =
    if (m.spec.isLandscape) (m.screenH.value * 0.17f).coerceIn(110f, 150f).dp
    else (m.screenW.value * 0.22f).coerceIn(140f, 190f).dp

private fun tabletGap(m: Metrics): Dp = tabletCard(m) * 0.24f

private fun rankApps(vm: LauncherViewModel, query: String): List<AppInfo> =
    SearchRanker.rank(vm.apps, query, { it.label }, { vm.usageOf(it.key) })

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    active: Boolean,
    onActivate: () -> Unit,
    onSubmit: () -> Unit,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    centeredPlaceholder: Boolean = false,
    pill: Boolean = false,
    height: Dp = 40.dp,
) {
    val p = palette()
    Box(
        modifier
            .height(height)
            // A darker frosted backing first, so busy wallpapers don't show through the text.
            // iOS's search field: a soft grey pill that belongs to the page, not a separate dark block.
            // The same frosted glass as the folders below it, so the field and the folders read as
            // one surface.
            .glass(if (pill) RoundedCornerShape(50) else RoundedCornerShape(12.dp), p.glass, p.glassBorder)
            .clickable(remember { MutableInteractionSource() }, null) { onActivate() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (centeredPlaceholder && value.isEmpty()) Arrangement.Center else Arrangement.Start,
        ) {
            Icon(Icons.Filled.Search, null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(6.dp))
            if (active) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) BasicText(placeholder, style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.6f), fontSize = 17.sp))
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 17.sp),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
            } else {
                BasicText(placeholder, style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.75f), fontSize = 17.sp))
            }
        }
    }
}

@Composable
private fun LibraryGrid(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, hPad: Dp, top: Dp) {
    val cols = if (m.isTablet) tabletCols(m) else 2
    val gap = if (m.isTablet) tabletGap(m) else 20.dp
    val card = if (m.isTablet) tabletCard(m) else (m.screenW - hPad * 2 - gap * (cols - 1)) / cols
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(start = hPad, end = hPad, top = top, bottom = m.bottomInset + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(if (m.isTablet) 24.dp else 14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(vm.libraryGroups, key = { it.title }) { group ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GroupCard(vm, ui, host, m, group, card)
                Spacer(Modifier.height(6.dp))
                BasicText(group.title, style = LauncherText.groupLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun GroupCard(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, group: LibraryGroup, size: Dp) {
    val p = palette()
    val inner = size * 0.085f
    val big = (size - inner * 3) / 2
    val showCluster = group.apps.size > 4
    val bigApps = group.apps.take(if (showCluster) 3 else 4)
    Box(Modifier.size(size).glass(RoundedCornerShape(size * 0.2f), p.glass, p.glassBorder)) {
        bigApps.forEachIndexed { i, key ->
            val c = i % 2
            val r = i / 2
            Box(Modifier.offset(x = inner + (big + inner) * c, y = inner + (big + inner) * r)) {
                LibraryIcon(vm, ui, host, key, big)
            }
        }
        if (showCluster) {
            val small = (big - inner * 0.6f) / 2
            Box(
                Modifier
                    .offset(x = inner * 2 + big, y = inner * 2 + big)
                    .size(big)
                    .clickable(remember { MutableInteractionSource() }, null) { ui.libraryGroup = group.title }
            ) {
                group.apps.drop(3).take(4).forEachIndexed { i, key ->
                    IconImage(
                        vm.repo.icons[key], small,
                        Modifier.offset(x = (small + inner * 0.6f) * (i % 2), y = (small + inner * 0.6f) * (i / 2)),
                    )
                }
            }
        }
    }
}

/** An app icon in the App Library: tap to open, hold for actions, hold and move to place it on a page. */
@Composable
fun LibraryIcon(vm: LauncherViewModel, ui: UiState, host: LauncherHost, key: AppKey, size: Dp, label: Boolean = false, labelWidth: Dp = size * 1.3f) {
    val haptic = LocalHapticFeedback.current
    val coords = rememberCoords()
    val app = vm.appsByKey[key]
    val item = AppItem(key)
    Box(
        Modifier.launcherPress(
            ui, jiggle = false, haptic = haptic, coords = { coords.value },
            onTap = { if (app != null) host.launch(app, coords.value?.boundsInRootSafe()) },
            onLongPress = { b -> ui.menu = MenuState(item, b, MenuSource.LIBRARY) },
            onDragStart = { pos, b -> ui.startDrag(item, pos, b, fromLibrary = true) },
        )
    ) {
        if (label) {
            IconWithLabel(
                icon = { IconImage(vm.repo.icons[key], size) },
                label = app?.label ?: "",
                iconSize = size,
                showLabel = true,
                labelStyle = LauncherText.iconLabel,
                badge = vm.badgeFor(key),
                showMinus = false,
                cellWidth = labelWidth,
                iconModifier = Modifier.trackCoords(coords),
            )
        } else {
            Box(Modifier.trackCoords(coords)) {
                IconImage(vm.repo.icons[key], size)
                Badge(vm.badgeFor(key), size, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp))
            }
        }
    }
}

@Composable
private fun AlphabeticalList(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, query: String, hPad: Dp, top: Dp) {
    val apps = if (query.isBlank()) vm.apps else rankApps(vm, query)
    val sections = remember(apps, query) {
        if (query.isNotBlank()) listOf(' ' to apps)
        else apps.groupBy { SearchRanker.sectionLetter(it.label) }.toSortedMap(compareBy { if (it == '#') '~' else it }).toList()
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val headerIndex = remember(sections) {
        var i = 0
        sections.associate { (letter, list) -> (letter to i).also { i += list.size + 1 } }
    }
    val p = palette()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = hPad, end = hPad + 18.dp, top = top, bottom = m.bottomInset + 24.dp),
            modifier = Modifier.fillMaxSize().imePadding(),
        ) {
            sections.forEach { (letter, list) ->
                item(key = "h$letter") {
                    if (letter != ' ') BasicText(
                        letter.toString(),
                        style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.key }) { app ->
                    // The whole row opens the app, as on iOS, not only its icon.
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(remember { MutableInteractionSource() }, null) { host.launch(app, null) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LibraryIcon(vm, ui, host, app.key, 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(app.label, style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (app.isWorkProfile) BasicText("Work", style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp))
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(start = 54.dp).height(0.5.dp).background(Color.White.copy(alpha = 0.15f)))
                }
            }
        }
        if (query.isBlank() && sections.size > 3) {
            // A–Z scrubber
            val letters = sections.map { it.first }
            var height by remember { mutableStateOf(1) }
            fun jump(y: Float) {
                val i = (y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)
                headerIndex[letters[i]]?.let { scope.launch { listState.scrollToItem(it) } }
            }
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, top = top, bottom = m.bottomInset)
                    .onSizeChanged { height = it.height.coerceAtLeast(1) }
                    .pointerInput(letters) {
                        detectTapGestures { jump(it.y) }
                    }
                    .pointerInput(letters) {
                        detectVerticalDragGestures { change, _ -> change.consume(); jump(change.position.y) }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                letters.forEach {
                    BasicText(it.toString(), style = TextStyle(fontFamily = Inter, color = p.accent.copy(alpha = 0.95f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// A whole App Library group, opened from its small-icon cluster

@Composable
fun LibraryGroupOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val live = ui.libraryGroup?.let { t -> vm.libraryGroups.firstOrNull { it.title == t } }
    val group = rememberLast(live)
    LaunchedEffect(ui.libraryGroup, live == null) { if (ui.libraryGroup != null && live == null) ui.libraryGroup = null }
    AnimatedVisibility(
        visible = live != null,
        enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.4f),
        exit = fadeOut(tween(140)) + scaleOut(tween(200), targetScale = 0.4f),
    ) {
        if (group == null) return@AnimatedVisibility
        val p = palette()
        val panelW = minOf(m.screenW.value * 0.86f, if (m.isTablet) 620f else 360f).dp
        val cols = if (m.isTablet) 5 else 4
        val pad = 16.dp
        val cell = (panelW - pad * 2) / cols
        val icon = minOf(m.icon.value, cell.value * 0.7f).dp
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { ui.libraryGroup = null },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(group.title, style = LauncherText.folderTitle)
                Spacer(Modifier.height(16.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(pad),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .width(panelW)
                        .heightIn(max = m.screenH * 0.66f)
                        .glass(RoundedCornerShape(34.dp), p.glass, p.glassBorder)
                        .clickable(remember { MutableInteractionSource() }, null) {},
                ) {
                    items(group.apps, key = { it }) { key ->
                        Box(contentAlignment = Alignment.TopCenter) {
                            LibraryIcon(vm, ui, host, key, icon, label = true, labelWidth = cell)
                        }
                    }
                }
            }
        }
    }
}
