package com.shatheitguy.launcher.ui

import android.app.WallpaperManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.core.AppItem
import com.shatheitguy.launcher.core.FolderItem
import com.shatheitguy.launcher.core.GridPacker
import com.shatheitguy.launcher.core.GridSpec
import com.shatheitguy.launcher.core.HomeItem
import com.shatheitguy.launcher.core.WidgetItem
import com.shatheitguy.launcher.core.builtin
import androidx.compose.runtime.collectAsState
import com.shatheitguy.launcher.data.SwipeDownAction
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

/** Sizes for the current screen, worked out once per size change. */
data class Metrics(
    val spec: GridSpec,
    val screenW: Dp,
    val screenH: Dp,
    val topInset: Dp,
    val bottomInset: Dp,
    val icon: Dp,
    val cellW: Dp,
    val cellH: Dp,
    val gridLeft: Dp,
    val gridTop: Dp,
    val iconTop: Dp,
    val labelStyle: TextStyle,
    val dockTop: Dp,
    val dockH: Dp,
    val dockSlotW: Dp,
    val dockSideMargin: Dp,
    val pillY: Dp,
) {
    val isTablet get() = spec.isTablet
}

private fun computeMetrics(spec: GridSpec, w: Dp, h: Dp, top: Dp, bottom: Dp): Metrics {
    val tablet = spec.isTablet
    val labelStyle = if (tablet) LauncherText.tabletIconLabel else LauncherText.iconLabel
    val labelH = if (tablet) 22.dp else 20.dp
    val hPad = when {
        tablet -> w * 0.07f
        spec.isLandscape -> 36.dp
        else -> 14.dp
    }
    val cols = spec.grid.cols
    val rows = spec.grid.rows
    val cellW = (w - hPad * 2) / cols
    val gridTop = top + if (tablet) 30.dp else 14.dp
    val dockPad = if (tablet) 14.dp else 13.dp
    val dockMarginBottom = bottom + if (tablet) 16.dp else 8.dp
    val iconCap = if (tablet) 80.dp else 64.dp
    val iconGuess = min(cellW.value * 0.66f, iconCap.value).dp
    val pillArea = if (tablet) 46.dp else 40.dp
    val dockH0 = iconGuess + dockPad * 2
    val gridBottom0 = h - dockMarginBottom - dockH0 - pillArea
    val cellH0 = (gridBottom0 - gridTop) / rows
    val icon = min(iconGuess.value, GridSpec.iconSizeDp(cellW.value, (cellH0 - labelH * 0.4f).value, tablet)).dp
    val dockH = icon + dockPad * 2
    val dockTop = h - dockMarginBottom - dockH
    val gridBottom = dockTop - pillArea
    val cellH = (gridBottom - gridTop) / rows
    val showLabel = cellH > icon + 14.dp
    val iconTop = ((cellH - icon - if (showLabel) labelH else 0.dp) / 2).coerceAtLeast(0.dp)
    val dockSideMargin = if (tablet) 0.dp else 10.dp
    val dockSlotW = if (tablet) icon + 24.dp else (w - dockSideMargin * 2 - 16.dp) / spec.dockCapacity
    return Metrics(
        spec, w, h, top, bottom, icon, cellW, cellH, hPad, gridTop, iconTop,
        if (showLabel) labelStyle else labelStyle.copy(fontSize = 0.sp),
        dockTop, dockH, dockSlotW, dockSideMargin, gridBottom + pillArea / 2,
    )
}

@Composable
fun LauncherRoot(vm: LauncherViewModel, ui: UiState, host: LauncherHost) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    // Ignoring visibility: edit mode hides the status bar, and the grid mustn't jump when it does.
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val topInset = with(density) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp() }
    // Home's own 3-button bar isn't a system navigation bar, so make room for it explicitly.
    // (Ignoring visibility: Android's line is hidden on the Home Screen, and the dock mustn't drop.)
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val bottomInset = maxOf(
        with(density) { WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toDp() },
        com.shatheitguy.launcher.nav.NavBar.heightDp.dp,
        com.shatheitguy.launcher.nav.NavBar.handleDp.dp,
    )

    val locked by vm.prefs.lockLayout.collectAsState()
    LaunchedEffect(locked) { ui.locked = locked; if (locked) ui.jiggle = false }
    LaunchedEffect(Unit) { vm.updates.autoCheck() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val spec = GridSpec.forScreen(maxWidth.value, maxHeight.value, config.smallestScreenWidthDp.toFloat())
        LaunchedEffect(spec) { vm.updateSpec(spec) }
        val m = remember(spec, maxWidth, maxHeight, topInset, bottomInset) {
            computeMetrics(spec, maxWidth, maxHeight, topInset, bottomInset)
        }
        // Publish geometry for drag hit-testing.
        with(density) {
            ui.geometry = HomeGeometry(
                grid = spec.grid,
                gridLeft = m.gridLeft.toPx(),
                gridTop = m.gridTop.toPx(),
                cellW = m.cellW.toPx(),
                cellH = m.cellH.toPx(),
                iconPx = m.icon.toPx(),
                iconCenterInCell = (m.iconTop + m.icon / 2).toPx(),
                dockRect = Rect(0f, m.dockTop.toPx(), m.screenW.toPx(), (m.dockTop + m.dockH).toPx()),
                dockSlotW = m.dockSlotW.toPx(),
                dockCapacity = spec.dockCapacity,
                screenW = m.screenW.toPx(),
                // A wide edge zone: curved-edge phones ignore touches right at the rim.
                edgePx = (m.screenW * 0.06f).coerceIn(20.dp, 30.dp).toPx(),
            )
        }

        val layout = ui.previewLayout
        if (layout == null || vm.spec == null) return@BoxWithConstraints

        val dragging = ui.drag != null
        val homePages = layout.pages.size
        val pagerState = rememberPagerState(initialPage = vm.savedPage.coerceAtMost(homePages)) { homePages + 1 }

        LaunchedEffect(ui.pageRequest) {
            val r = ui.pageRequest ?: return@LaunchedEffect
            val target = r.page.coerceIn(0, (pagerState.pageCount - 1).coerceAtLeast(0))
            if (r.animate) pagerState.animateScrollToPage(target, animationSpec = androidx.compose.animation.core.tween(380, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            else pagerState.scrollToPage(target)
        }
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }.collect { ui.currentPage = it; vm.savedPage = it }
        }
        LaunchedEffect(pagerState, homePages) {
            // Blur as soon as the App Library is more than halfway in.
            snapshotFlow { pagerState.currentPage + pagerState.currentPageOffsetFraction > homePages - 0.5f }
                .collect { ui.onLibrary = it }
        }
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.isScrollInProgress }.collect { ui.pageScrolling = it }
        }
        // Home settled with nothing on top: the gestures keep a picture of it, so an app swiped up
        // shrinks over the very screen it returns to (as on iOS), not over black.
        // After the device turns, a fresh picture in the new orientation.
        // The page an app closing now comes back to (from the App Library, the first page).
        LaunchedEffect(pagerState, homePages) {
            snapshotFlow { pagerState.settledPage }.collect { p ->
                com.shatheitguy.launcher.nav.HomeSignals.homePage = if (p >= homePages) 0 else p
            }
        }
        LaunchedEffect(Unit) {
            com.shatheitguy.launcher.nav.HomeSignals.nothingOverHome = { !ui.anyOverlay }
            snapshotFlow { ui.anyOverlay }.collectLatest { over ->
                if (over) com.shatheitguy.launcher.nav.HomeSignals.onHomeCovered?.invoke()
                // Clear again only once whatever was over Home has finished fading out.
                if (!over) kotlinx.coroutines.delay(250)
                com.shatheitguy.launcher.nav.HomeSignals.homeClear = !over
            }
        }
        LaunchedEffect(pagerState, m.spec.isLandscape) {
            snapshotFlow {
                listOf(pagerState.isScrollInProgress, ui.anyOverlay, ui.jiggle, ui.launching, ui.resumeCount, pagerState.currentPage)
            }.collectLatest { s ->
                if (s[0] == true || s[1] == true || s[2] == true || s[3] == true) return@collectLatest
                // Not on the App Library: closing an app opened from there comes back to the first
                // page, so a picture of the Library would be the wrong screen.
                if (pagerState.currentPage >= homePages) return@collectLatest
                kotlinx.coroutines.delay(300)
                com.shatheitguy.launcher.nav.HomeSignals.homeIdle()
            }
        }
        WallpaperParallax(pagerState, homePages)
        val activeDrag = ui.drag
        LaunchedEffect(activeDrag) {
            while (activeDrag != null && ui.drag === activeDrag) { ui.tick(); delay(70) }
        }

        BackHandler(enabled = true) {
            if (!ui.back() && pagerState.currentPage >= homePages) ui.requestPage(homePages - 1)
        }

        val jiggleTime: State<Float>? = if (ui.jiggle) {
            val t = rememberInfiniteTransition(label = "jiggle")
            t.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "t")
        } else null

        // Coming back from an app: the Home Screen settles in from slightly enlarged, like iOS.
        val zoom = remember { Animatable(1f) }
        LaunchedEffect(ui.returnCount) {
            // Swiped closed: the gesture already zoomed Home in; a second zoom would jump.
            val byGesture = android.os.SystemClock.uptimeMillis() - com.shatheitguy.launcher.nav.HomeSignals.gestureClosedAt < 1500
            if (ui.returnCount > 0 && !byGesture) {
                zoom.snapTo(1.14f)
                zoom.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 300f))
            }
        }
        // Opening an app: the Home Screen pushes back as the app grows out of its icon.
        val launchPush by animateFloatAsState(if (ui.launching) 1.08f else 1f, spring(dampingRatio = 0.9f, stiffness = 500f), label = "push")
        LaunchedEffect(ui.launching) { if (ui.launching) { delay(450); ui.launching = false } }

        // Starting a drag from the touch-and-hold menu drops the blur at once: fading a
        // full-screen blur out under a moving icon looks washed out and costs frames.
        val atOnce = ui.drag != null || (ui.blurAtOnce && ui.blurHome)
        val blurSpec = if (atOnce) snap<androidx.compose.ui.unit.Dp>() else tween(260)
        val blurIn by animateDpAsState(if (ui.blurHome) 28.dp else 0.dp, blurSpec, label = "blur")
        // The Today View: swiping right on the first page pulls it in, blurring the Home Screen
        // as far as it has come.
        val today = remember { TodayPos() }
        val scope = rememberCoroutineScope()
        // Closed some other way (Back, Home): it slides away.
        LaunchedEffect(ui.todayOpen) { if (!ui.todayOpen && today.value > 0f) today.animateTo(scope, 0f) }
        // Android blurs the wallpaper too, as for Recent apps, from the first moment of the swipe.
        val peek = today.value > 0f
        LaunchedEffect(peek) { ui.todayPeek = peek }
        // Behind the Today View: the gesture service's blurred picture of this page, wallpaper
        // and all, fading in with the swipe while Home itself fades out. Blurring Home live each
        // frame was slow and couldn't reach the wallpaper (Android draws it behind Home).
        val todayBackdrop by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, peek) {
            if (!peek) { value = null; return@produceState }
            fun picture() = runCatching { com.shatheitguy.launcher.nav.HomeSignals.homeBlurNow?.invoke() }.getOrNull()
            var b = picture()
            if (b == null && com.shatheitguy.launcher.nav.HomeSignals.homeBlurNow != null) {
                // None ready (the page just changed): ask for one now, while the Today View has
                // barely begun to show, and use it as soon as it comes.
                com.shatheitguy.launcher.nav.HomeSignals.onHomeIdle?.invoke()
                var n = 0
                while (b == null && n++ < 90) { androidx.compose.runtime.withFrameNanos { }; b = picture() }
            }
            value = b?.asImageBitmap()
        }
        val todayOn = ui.todayOpen || today.value > 0f
        val blur = when {
            todayOn && todayBackdrop != null -> 0.dp
            todayOn -> maxOf(blurIn, 28.dp * (kotlin.math.ceil(today.value * 6f) / 6f))
            else -> blurIn
        }
        // The blur is in by 40% of the swipe: the glass widgets mustn't slide in over sharp
        // icons (they showed through and looked like flicker).
        val backdropIn = (today.value * 2.5f).coerceAtMost(1f)
        val homeFade = if (todayBackdrop != null) 1f - backdropIn else 1f
        val screenW = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
        val todayPull = remember(pagerState) {
            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                fun canPull() = today.held && pagerState.currentPage == 0 && ui.drag == null && !ui.jiggle
                override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                    // Only the finger moves it: the pager settling after the finger lifts must not
                    // (that stopped the opening spring part way).
                    if (today.value <= 0f || !canPull() || source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return Offset.Zero
                    val next = (today.value + available.x / screenW).coerceIn(0f, 1f)
                    val used = (next - today.value) * screenW
                    today.drag(next)
                    return Offset(used, 0f)
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                    if (available.x <= 0f || !canPull() || source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return Offset.Zero
                    today.drag(today.value + available.x / screenW)
                    return Offset(available.x, 0f)
                }
                // The pager mustn't fling on while the Today View is being pulled; the finger
                // lifting (below) settles it.
                override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity =
                    if (today.value > 0f) available else androidx.compose.ui.unit.Velocity.Zero
            }
        }
        val dim by animateFloatAsState(if (ui.blurHome) 0.22f else 0f, if (atOnce) snap() else tween(260), label = "dim")
        // Once the blur is in, leaving Recent apps fades it out as usual.
        LaunchedEffect(ui.blurAtOnce, ui.blurHome) {
            if (ui.blurAtOnce && ui.blurHome) { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }; ui.blurAtOnce = false }
        }

        // Behind the App Library: the gesture service's blurred picture of the page it was swiped
        // from (wallpaper and all), fading in as the Library slides over, as on iOS. Android's own
        // blur of the wallpaper behind Home doesn't take effect on some phones, which left the
        // Library over the sharp wallpaper, only darkened: it looked like a different screen.
        val libPeek by remember(pagerState, homePages) {
            androidx.compose.runtime.derivedStateOf { libraryFraction(pagerState, homePages, false) > 0f }
        }
        val libraryBackdrop by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, libPeek) {
            value = if (libPeek) runCatching { com.shatheitguy.launcher.nav.HomeSignals.homeBlurNow?.invoke()?.asImageBitmap() }.getOrNull() else null
        }
        libraryBackdrop?.let { img ->
            androidx.compose.foundation.Image(
                img, null,
                Modifier.fillMaxSize().graphicsLayer { alpha = libraryFraction(pagerState, homePages, dragging) },
                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        }
        // The App Library's dark backing, over the whole screen and fading in with the swipe.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = libraryFraction(pagerState, homePages, dragging) }
            .background(Color.Black.copy(alpha = ui.libraryScrim)))

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Owns the finger once a drag has started, wherever it began.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ui.drag != null) {
                                val c = ev.changes.firstOrNull { it.pressed } ?: ev.changes.first()
                                ui.moveDrag(c.position)
                                ev.changes.forEach { it.consume() }
                            }
                            if (ev.changes.none { it.pressed }) {
                                if (ui.drag != null) ui.drop()
                                break
                            }
                        }
                    }
                }
        ) {
            // ---- the Home Screen itself (blurred while something is on top) ----
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = zoom.value * launchPush
                        scaleX = s; scaleY = s
                        alpha = if (ui.homeCovered) 0f else (1f - (zoom.value - 1f) * 3.2f).coerceIn(0f, 1f) * homeFade
                    }
                    .then(if (blur > 0.5.dp && Build.VERSION.SDK_INT >= 31) Modifier.blur(blur) else Modifier)
                    .nestedScroll(todayPull)
                    // Watches (never takes) touches: when the finger lifts part way into the
                    // Today View, it springs open after a short pull or a flick, else closes.
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            today.held = true
                            val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
                            vt.addPosition(down.uptimeMillis, down.position)
                            while (true) {
                                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                ev.changes.firstOrNull()?.let { vt.addPosition(it.uptimeMillis, it.position) }
                                if (ev.changes.none { it.pressed }) break
                            }
                            today.held = false
                            if (today.value > 0f && !ui.todayOpen) {
                                val v = vt.calculateVelocity().x
                                settleToday(scope, today, ui, v > 300f || (v > -300f && today.value > 0.18f))
                            }
                        }
                    }
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapAnimationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
                    ),
                    key = { if (it < homePages) "p$it" else if (dragging) "blank" else "library" },
                ) { page ->
                    when {
                        page < homePages -> HomePage(vm, ui, host, m, layout.pages[page], page, jiggleTime)
                        dragging -> HomePage(vm, ui, host, m, emptyList(), page, jiggleTime)
                        else -> AppLibraryPage(vm, ui, host, m, pagerState, page)
                    }
                }
                // The pager's scroll position changes every frame of a swipe. Read it only where
                // it's drawn (graphicsLayer) or through derivedStateOf, so a swipe doesn't rebuild
                // the whole Home Screen on every frame.
                val onLibrary by remember(pagerState, homePages, dragging) {
                    derivedStateOf { !dragging && pagerState.currentPage >= homePages && pagerState.currentPageOffsetFraction == 0f }
                }
                PageIndicator(ui, m, pagerState, homePages, dragging, Modifier.graphicsLayer { alpha = 1f - libraryFraction(pagerState, homePages, dragging) })
                Dock(
                    vm, ui, host, m, layout.dock, jiggleTime,
                    Modifier.graphicsLayer {
                        val f = libraryFraction(pagerState, homePages, dragging)
                        alpha = 1f - f
                        translationY = f * (m.dockH.toPx() + 40.dp.toPx())
                    },
                    enabled = !onLibrary,
                )
            }

            if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))

            if (ui.jiggle && !dragging && (!ui.anyOverlay || ui.editMenu)) EditBar(ui, m)
            DefaultHomeBanner(host, m, visible = !ui.jiggle && !ui.anyOverlay && host.showDefaultHomeHint && pagerState.currentPage < homePages)

            todayBackdrop?.let { img ->
                androidx.compose.foundation.Image(
                    img, null,
                    Modifier.fillMaxSize().graphicsLayer { alpha = (today.value * 2.5f).coerceAtMost(1f) },
                    contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                )
            }
            TodayView(vm, ui, today, scope)
            FolderOverlay(vm, ui, host, m, jiggleTime)
            LibraryGroupOverlay(vm, ui, host, m)
            SearchOverlay(vm, ui, host, m)
            SwitcherOverlay(vm, ui, host, m)
            ContextMenuOverlay(vm, ui, host, m)
            EditMenu(ui, m)
            if (ui.editPages) EditPagesSheet(vm, ui, m)
            if (ui.widgetPicker) WidgetPicker(vm, ui, host, m)
            if (ui.settingsOpen) SettingsScreen(vm, ui, host, m)
            UpdateCard(vm)
            AlertOverlay(vm, ui, host, m)

            DragGhost(vm, ui, m)
            LandingGhost(vm, ui)
        }
    }
}

private fun libraryFraction(pager: PagerState, homePages: Int, dragging: Boolean): Float {
    if (dragging) return 0f
    val pos = pager.currentPage + pager.currentPageOffsetFraction
    return (pos - (homePages - 1)).coerceIn(0f, 1f)
}

@Composable
private fun WallpaperParallax(pager: PagerState, homePages: Int) {
    val view = LocalView.current
    val context = LocalContext.current
    LaunchedEffect(pager, homePages) {
        val wm = WallpaperManager.getInstance(context)
        val steps = homePages.coerceAtLeast(1)
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { pos ->
            val token = view.windowToken ?: return@collect
            val step = if (steps > 1) 1f / steps else 0f
            runCatching {
                wm.setWallpaperOffsetSteps(step, 0f)
                wm.setWallpaperOffsets(token, if (steps > 1) (pos / steps).coerceIn(0f, 1f) else 0.5f, 0.5f)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pages

@Composable
private fun HomePage(
    vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics,
    items: List<HomeItem>, page: Int, jiggleTime: State<Float>?,
) {
    val density = LocalDensity.current
    val packed = remember(items, m.spec.grid) { GridPacker.pack(items, m.spec.grid) }
    Box(
        Modifier
            .fillMaxSize()
            .homeBackground(
                ui,
                onTap = { if (ui.jiggle) ui.jiggle = false },
                onLongPress = { if (!ui.jiggle && !ui.locked) { host.haptic(); ui.jiggle = true } },
                onSwipeDown = {
                    if (!ui.jiggle) when (vm.prefs.swipeDown.value) {
                        SwipeDownAction.SEARCH -> ui.searchOpen = true
                        SwipeDownAction.NOTIFICATIONS -> host.expandNotifications()
                    }
                },
            )
    ) {
        for (p in packed.placed) {
            key(p.item.id) {
                val x = with(density) { (m.gridLeft + m.cellW * p.col).roundToPx() }
                val y = with(density) { (m.gridTop + m.cellH * p.row).roundToPx() }
                // The carried or landing item is hidden: its slot jumps straight to its new spot,
                // so the flying icon is told where it really ends up instead of a point along the way.
                val carried = ui.drag?.item?.id == p.item.id || ui.landing?.item?.id == p.item.id
                val offset by animateIntOffsetAsState(
                    IntOffset(x, y),
                    if (carried) snap() else spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                    label = "pos",
                )
                Box(Modifier.offset { offset }) {
                    HomeItemView(vm, ui, host, m, p.item, page, jiggleTime, MenuSource.HOME)
                }
            }
        }
    }
}

/** One item in a page or the dock: an app, a folder or a widget, with its press handling. */
@Composable
fun HomeItemView(
    vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics,
    item: HomeItem, page: Int, jiggleTime: State<Float>?, source: MenuSource,
    showLabel: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coords = rememberCoords()
    val landing = ui.landing
    val landingHere = landing != null && !landing.merge && landing.item.id == item.id
    val hidden = ui.drag?.item?.id == item.id || landingHere
    if (landingHere) LaunchedEffect(landing) {
        // Wait for the item to be laid out in its new spot, then tell the flying copy where to go.
        withFrameNanos { }
        withFrameNanos { }
        landing!!.target = coords.value?.boundsInRootSafe()
    }
    val mergeTarget = (ui.drag?.target as? DropTarget.Merge)?.targetId == item.id
    val jiggle = ui.jiggle
    val showNames by vm.prefs.showNames.collectAsState()
    val seed = item.id.hashCode()
    val iconLeftPx = with(density) { ((m.cellW - m.icon) / 2).toPx() }
    val iconTopPx = with(density) { m.iconTop.toPx() }
    val iconPx = with(density) { m.icon.toPx() }
    val cellMod = Modifier
        .alpha(if (hidden) 0f else 1f)
    var pressed by remember { mutableStateOf(false) }
    val onPress: (Boolean) -> Unit = { pressed = it && !jiggle }

    when (item) {
        is com.shatheitguy.launcher.core.GapItem -> Unit
        is AppItem -> {
            val app = vm.appsByKey[item.key]
            Box(
                cellMod
                    .width(m.cellW)
                    .height(m.cellH)
                    .launcherPress(
                        ui, jiggle, haptic, { coords.value },
                        onPress = onPress,
                        onTap = { local ->
                            if (jiggle) {
                                if (minusHit(local, iconLeftPx, iconTopPx, iconPx)) {
                                    ui.alert = AlertState.RemoveApp(item, inFolder = false, onHome = true)
                                }
                            } else if (app != null) {
                                coords.value?.let { host.launch(app, it.boundsInRootSafe()) }
                            }
                        },
                        onLongPress = { b -> ui.menu = MenuState(item, b, source) },
                        onDragStart = { pos, b -> ui.startDrag(item, pos, b, fromLibrary = false) },
                    ),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (mergeTarget) Box(Modifier.padding(top = m.iconTop)) { MergeHalo(m.icon) }
                IconWithLabel(
                    icon = { IconImage(vm.repo.icons[item.key], m.icon) },
                    label = app?.label ?: "",
                    iconSize = m.icon,
                    showLabel = showLabel && showNames,
                    labelStyle = m.labelStyle,
                    badge = vm.badgeFor(item.key),
                    showMinus = jiggle,
                    cellWidth = m.cellW,
                    modifier = Modifier.padding(top = m.iconTop),
                    iconModifier = Modifier.trackCoords(coords).iconSpot(listOf(item.key), coords).jiggle(jiggle, jiggleTime, seed),
                    pressed = pressed,
                )
            }
        }
        is FolderItem -> {
            Box(
                cellMod
                    .width(m.cellW)
                    .height(m.cellH)
                    .launcherPress(
                        ui, jiggle, haptic, { coords.value },
                        onPress = onPress,
                        onTap = { ui.openFolder(item, coords.value?.boundsInRootSafe()) },
                        onLongPress = { b -> ui.menu = MenuState(item, b, source) },
                        onDragStart = { pos, b -> ui.startDrag(item, pos, b, fromLibrary = false) },
                    ),
                contentAlignment = Alignment.TopCenter,
            ) {
                IconWithLabel(
                    icon = { FolderTile(item, vm.repo.icons, m.icon, highlighted = mergeTarget) },
                    label = item.name,
                    iconSize = m.icon,
                    showLabel = showLabel && showNames,
                    labelStyle = m.labelStyle,
                    badge = item.apps.sumOf { vm.badgeFor(it) },
                    showMinus = false,
                    cellWidth = m.cellW,
                    modifier = Modifier.padding(top = m.iconTop),
                    iconModifier = Modifier.trackCoords(coords).iconSpot(item.apps, coords).jiggle(jiggle, jiggleTime, seed),
                    pressed = pressed,
                )
            }
        }
        is WidgetItem -> {
            val insetX = (m.cellW - m.icon) / 2
            val w = m.cellW * item.cols - insetX * 2
            val h = m.cellH * (item.rows - 1) + m.icon
            val viewRef = rememberViewRef()
            val kind = item.builtin
            Box(
                cellMod
                    .padding(start = insetX, top = m.iconTop)
                    .width(w)
                    .height(h)
                    .trackCoords(coords)
                    .launcherPress(
                        ui, jiggle, haptic, { coords.value },
                        consumeTap = jiggle || kind != null,
                        onPress = onPress,
                        onTap = { local ->
                            if (jiggle && local.x < 28.dp.value * density.density && local.y < 28.dp.value * density.density) {
                                vm.removeFromHome(item.id)
                            } else if (!jiggle && kind != null) {
                                host.openBuiltinWidget(kind, coords.value?.boundsInRootSafe())
                            }
                        },
                        onLongPress = { b -> ui.menu = MenuState(item, b, source) },
                        onDragStart = { pos, b -> ui.startDrag(item, pos, b, fromLibrary = false, ghost = snapshot(viewRef.view)) },
                    )
                    .jiggle(jiggle, jiggleTime, seed, amount = (m.icon / maxOf(w, h)).coerceIn(0.25f, 1f))
            ) {
                if (kind != null) {
                    val weather by vm.weather.now.collectAsState()
                    val allowed by vm.weather.allowed.collectAsState()
                    BuiltinWidgetView(kind, item.size, weather, allowed, Modifier.fillMaxSize().pressDim(pressed))
                } else {
                    HostedWidget(vm.widgets, item, w.value, h.value, interactive = !jiggle, onView = { viewRef.view = it }, modifier = Modifier.fillMaxSize())
                }
                if (jiggle) MinusButton(m.icon, Modifier.offset(x = (-7).dp, y = (-7).dp))
            }
        }
    }
}

fun androidx.compose.ui.layout.LayoutCoordinates.boundsInRootSafe(): Rect? =
    if (isAttached) boundsInRoot() else null

// ---------------------------------------------------------------------------------------------
// Dock, page dots, edit bar

@Composable
private fun Dock(
    vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics,
    items: List<HomeItem>, jiggleTime: State<Float>?, modifier: Modifier, enabled: Boolean,
) {
    val density = LocalDensity.current
    val n = items.size
    val dockW = if (m.isTablet) m.dockSlotW * n.coerceAtLeast(2) + 24.dp else m.screenW - m.dockSideMargin * 2
    val animW by animateDpAsState(dockW, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), label = "dockW")
    val shape = RoundedCornerShape(if (m.isTablet) 30.dp else 32.dp)
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .offset(x = (m.screenW - animW) / 2, y = m.dockTop)
                .width(animW)
                .height(m.dockH)
                .glass(shape, palette().glass, palette().glassBorder)
        )
        val start = m.screenW / 2 - m.dockSlotW * n / 2
        items.forEachIndexed { i, item ->
            key(item.id) {
                val target = with(density) {
                    IntOffset(
                        (start + m.dockSlotW * i + (m.dockSlotW - m.cellW) / 2).roundToPx(),
                        (m.dockTop + (m.dockH - m.icon) / 2 - m.iconTop).roundToPx(),
                    )
                }
                val carried = ui.drag?.item?.id == item.id || ui.landing?.item?.id == item.id
                val offset by animateIntOffsetAsState(target, if (carried) snap() else spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "dock")
                Box(Modifier.offset { offset }.then(if (enabled) Modifier else Modifier.pointerInput(Unit) {})) {
                    HomeItemView(vm, ui, host, m, item, -1, jiggleTime, MenuSource.DOCK, showLabel = false)
                }
            }
        }
    }
}

@Composable
private fun PageIndicator(ui: UiState, m: Metrics, pager: PagerState, homePages: Int, dragging: Boolean, modifier: Modifier) {
    val showSearch by ui.vm.prefs.showSearch.collectAsState()
    val showDots = ui.jiggle || dragging || pager.isScrollInProgress || !showSearch
    val p = palette()
    Box(modifier.fillMaxWidth().offset(y = m.pillY - 15.dp).height(30.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible = showDots, enter = fadeIn(tween(150)), exit = fadeOut(tween(300))) {
            val count = if (dragging) homePages + 1 else homePages
            Row(
                Modifier.background(Color.Black.copy(alpha = 0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(count) { i ->
                    val selected = i == pager.currentPage
                    Box(Modifier.size(7.dp).background(Color.White.copy(alpha = if (selected) 1f else 0.42f), CircleShape))
                }
            }
        }
        AnimatedVisibility(visible = !showDots, enter = fadeIn(tween(300)), exit = fadeOut(tween(120))) {
            Row(
                Modifier
                    .glass(CircleShape, p.glass, p.glassBorder)
                    .clickable(remember { MutableInteractionSource() }, null) { ui.searchOpen = true }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                BasicText("Search", style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun EditBar(ui: UiState, m: Metrics) {
    val p = palette()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = ((m.topInset - 32.dp) / 2 + 2.dp).coerceAtLeast(4.dp), start = 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Add Widget, Customize, Edit Wallpaper, Edit Pages and Settings, like iOS's Edit menu.
        Pill(onClick = { ui.editMenu = !ui.editMenu }) {
            Icon(Icons.Filled.Add, "Edit menu", tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.weight(1f))
        Pill(onClick = { ui.jiggle = false }) {
            BasicText("Done", style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
        }
    }
}

@Composable
fun Pill(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .height(32.dp)
            .widthIn(min = 32.dp)
            .glass(CircleShape, palette().glassStrong, palette().glassBorder)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun DefaultHomeBanner(host: LauncherHost, m: Metrics, visible: Boolean) {
    val p = palette()
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxWidth().padding(top = m.topInset + 6.dp, start = 12.dp, end = 12.dp), contentAlignment = Alignment.TopCenter) {
            Row(
                Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .background(p.menu, RoundedCornerShape(18.dp))
                    .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    BasicText("Make Home your home app", style = TextStyle(fontFamily = Inter, color = p.menuText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
                    BasicText("So the Home button brings you here.", style = TextStyle(fontFamily = Inter, color = p.menuSecondary, fontSize = 13.sp))
                }
                BasicText(
                    "Choose…",
                    style = TextStyle(fontFamily = Inter, color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.clickable { host.requestDefaultHome() }.padding(10.dp),
                )
                Icon(
                    Icons.Filled.Close, "Dismiss", tint = p.menuSecondary,
                    modifier = Modifier.size(36.dp).clickable { host.dismissDefaultHomeHint() }.padding(9.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The item under your finger while dragging, and its flight into place when you let go

@Composable
private fun GhostContent(vm: LauncherViewModel, item: HomeItem, w: Dp, bitmap: ImageBitmap?) {
    when (item) {
        is AppItem -> IconImage(vm.repo.icons[item.key], w)
        is FolderItem -> FolderTile(item, vm.repo.icons, w)
        is WidgetItem -> if (item.builtin != null) {
            val weather by vm.weather.now.collectAsState()
            val allowed by vm.weather.allowed.collectAsState()
            BuiltinWidgetView(item.builtin!!, item.size, weather, allowed, Modifier.fillMaxSize())
        } else bitmap?.let {
            Image(it, null, Modifier.fillMaxSize())
        } ?: Box(Modifier.fillMaxSize().glass(smoothRect(22.dp), palette().glassStrong, palette().glassBorder))
        is com.shatheitguy.launcher.core.GapItem -> Unit
    }
}

private fun ghostShape(item: HomeItem): androidx.compose.ui.graphics.Shape =
    if (item is WidgetItem) smoothRect(24.dp) else SquircleShape

@Composable
private fun DragGhost(vm: LauncherViewModel, ui: UiState, m: Metrics) {
    val s = ui.drag ?: return
    val density = LocalDensity.current
    val w = with(density) { s.ghostSize.width.toDp() }
    val h = with(density) { s.ghostSize.height.toDp() }
    // Picked up: the icon lifts under your finger with a little spring and a soft shadow.
    val lift = remember(s) { Animatable(1f) }
    LaunchedEffect(s) { lift.animateTo(1.14f, spring(dampingRatio = 0.72f, stiffness = 700f)) }
    Box(
        Modifier
            .offset { IntOffset(s.ghostTopLeft.x.roundToInt(), s.ghostTopLeft.y.roundToInt()) }
            .size(w, h)
            .graphicsLayer { scaleX = lift.value; scaleY = lift.value }
            .softShadow(ghostShape(s.item)) { ((lift.value - 1f) / 0.14f).coerceIn(0f, 1f) }
    ) { GhostContent(vm, s.item, w, s.ghostBitmap) }
}

@Composable
private fun LandingGhost(vm: LauncherViewModel, ui: UiState) {
    val l = ui.landing ?: return
    val density = LocalDensity.current
    val w = with(density) { l.size.width.toDp() }
    val h = with(density) { l.size.height.toDp() }
    val pos = remember(l) { Animatable(l.from, Offset.VectorConverter) }
    val scale = remember(l) { Animatable(1.14f) }
    val alpha = remember(l) { Animatable(1f) }
    LaunchedEffect(l) {
        coroutineScope {
            if (l.merge) {
                // Dropped into a folder: it shrinks away into it.
                launch { scale.animateTo(0.35f, spring(dampingRatio = 1f, stiffness = 600f)) }
                launch { alpha.animateTo(0f, tween(220)) }
            } else {
                val t = withTimeoutOrNull(350) { snapshotFlow { l.target }.filterNotNull().first() }
                if (t == null) {
                    alpha.animateTo(0f, tween(150))
                } else {
                    // Spring into the slot, centre to centre, settling at the slot's size.
                    val dest = t.center - Offset(l.size.width / 2f, l.size.height / 2f)
                    val k = if (l.size.width > 0f) t.width / l.size.width else 1f
                    launch { pos.animateTo(dest, spring(dampingRatio = 0.78f, stiffness = 480f)) }
                    launch { scale.animateTo(k, spring(dampingRatio = 0.7f, stiffness = 480f)) }
                }
            }
        }
        if (ui.landing === l) ui.landing = null
    }
    Box(
        Modifier
            .offset { IntOffset(pos.value.x.roundToInt(), pos.value.y.roundToInt()) }
            .size(w, h)
            .graphicsLayer {
                scaleX = scale.value; scaleY = scale.value
                this.alpha = alpha.value
            }
            .softShadow(ghostShape(l.item)) { ((scale.value - 1f) / 0.14f).coerceIn(0f, 1f) }
    ) { GhostContent(vm, l.item, w, l.bitmap) }
}

/**
 * A soft drop shadow painted once into an image (a blurred copy of [shape]) and then just drawn,
 * so a lifted icon can move every frame without the shadow being worked out again.
 * [strength] (0 to 1) fades it in as the icon lifts.
 */
private fun Modifier.softShadow(shape: androidx.compose.ui.graphics.Shape, strength: () -> Float): Modifier =
    drawWithCache {
        val blur = 14.dp.toPx()
        val pad = (blur * 2).toInt()
        val iw = size.width.toInt() + pad * 2
        val ih = size.height.toInt() + pad * 2
        if (size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind { }
        val bmp = android.graphics.Bitmap.createBitmap(iw, ih, android.graphics.Bitmap.Config.ALPHA_8)
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }.asAndroidPath()
        path.offset(pad.toFloat(), pad.toFloat())
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        android.graphics.Canvas(bmp).drawPath(path, paint)
        val image = bmp.asImageBitmap()
        val dy = 8.dp.toPx()
        onDrawBehind {
            val a = strength()
            if (a > 0.01f) drawImage(
                image, topLeft = Offset(-pad.toFloat(), -pad.toFloat() + dy * a),
                alpha = 0.38f * a,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.Black),
            )
        }
    }
