package com.shatheitguy.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.data.AppInfo
import com.shatheitguy.launcher.data.RecentApps
import com.shatheitguy.launcher.data.Snapshots
import com.shatheitguy.launcher.core.CardSwipe
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home's App Switcher: recently used apps as big cards, newest first, opened by swiping up on the
 * Home Screen. Android doesn't let other launchers show live app previews, so each card shows the
 * app's icon and name.
 */
@Composable
fun SwitcherOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val fromApp = ui.switcherFrom?.let { Snapshots.shots[it] }
    // The swipe's own card already settled where the front card goes: the cards are simply there.
    val handedOver = ui.switcherFromScale < 0.99f
    AnimatedVisibility(
        visible = ui.switcherOpen,
        // From the Home Screen the cards slide in from the right (see SwitcherCarousel); only the
        // dimmed backdrop fades in here.
        enter = if (fromApp != null || handedOver) androidx.compose.animation.EnterTransition.None else fadeIn(tween(200)),
        exit = fadeOut(tween(150)) + scaleOut(tween(180), targetScale = 0.96f),
    ) {
        // Carry on from where the swipe left the picture: the zoom's scale runs from 1 to 0.6.
        // Handed over already settled (scale 0.6): no zoom at all, the cards are simply there.
        val startT = ((1f - ui.switcherFromScale) / 0.4f).coerceIn(0f, 1f)
        // Two frames in, Recent apps is on screen: the swipe's card can step aside.
        // Home's window may still be on its way in (drawn, but not yet shown): wait until it has
        // the focus, which it gets once it is really in front, then two frames more.
        val view = androidx.compose.ui.platform.LocalView.current
        // Taken over from a swipe: the same blurred Home (wallpaper included) the swipe's card
        // showed, under Home's 22% dimming; Recent apps' own 38% goes on top as always.
        val backdrop = remember {
            com.shatheitguy.launcher.nav.HomeSignals.switcherBackdrop?.takeIf { handedOver }?.asImageBitmap()
                .also { com.shatheitguy.launcher.nav.HomeSignals.switcherBackdrop = null }
        }
        val backdropDrawn = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
        // Once the picture is on screen, Home under it needn't be drawn; from the moment Recent
        // apps starts closing, Home is drawn again so it's there as the picture fades.
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { ui.homeCovered = false } }
        LaunchedEffect(ui.switcherOpen) { if (!ui.switcherOpen) ui.homeCovered = false }
        // The cards are there: until then the swipe's own card stays, or its place was empty for a moment.
        val listed = remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            var n = 0
            while ((!view.hasWindowFocus() || !listed.value || (backdrop != null && !backdropDrawn.get())) && n++ < 90) androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            // Android's blur of the wallpaper behind Home's window comes in a moment after Home is
            // shown: the card stays over it until then (it looks the same as the front card).
            kotlinx.coroutines.delay(200)
            com.shatheitguy.launcher.nav.HomeSignals.switcherDrawn()
            if (backdrop != null && backdropDrawn.get() && ui.switcherOpen) ui.homeCovered = true
        }
        val zoom = remember { androidx.compose.animation.core.Animatable(if (fromApp != null) startT else 1f) }
        LaunchedEffect(Unit) {
            if (fromApp != null) zoom.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 380f))
            ui.switcherFrom = null
        }
        if (backdrop != null) {
            androidx.compose.foundation.Image(
                backdrop, null,
                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().drawWithContent { drawContent(); backdropDrawn.set(true) },
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)))
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (fromApp == null) 1f else (zoom.value * 1.6f - 0.3f).coerceIn(0f, 1f) }) {
            SwitcherContent(vm, ui, host, m, slideIn = fromApp == null && !handedOver) { listed.value = true }
        }
        if (fromApp != null && zoom.value < 0.995f) ZoomingApp(fromApp, zoom.value)
    }
}

/**
 * The app you were in, shrinking into its card: it starts full screen, lifts a little as it
 * shrinks (as if following the finger up), and lands where the first card sits.
 */
@Composable
private fun ZoomingApp(shot: androidx.compose.ui.graphics.ImageBitmap, t: Float) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val endScale = 0.60f
        // The first card's centre: the card plus its 42 dp label row are centred on the screen.
        val endDy = with(density) { 21.dp.toPx() }
        val lift = with(density) { -maxHeight.toPx() * 0.06f } * kotlin.math.sin(Math.PI * t.coerceIn(0f, 1f)).toFloat()
        val radius = with(density) { (30.dp / endScale).toPx() } * t.coerceIn(0f, 1f) + with(density) { 12.dp.toPx() } * (1f - t.coerceIn(0f, 1f))
        androidx.compose.foundation.Image(
            shot, null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val s = 1f + (endScale - 1f) * t
                scaleX = s; scaleY = s
                translationY = endDy * t + lift
                shape = RoundedCornerShape(radius)
                clip = true
                shadowElevation = 24.dp.toPx() * t
            },
        )
    }
}

@Composable
private fun SwitcherContent(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics, slideIn: Boolean, onListed: () -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(RecentApps.hasAccess(context)) }
    var recent by remember { mutableStateOf<List<AppInfo>?>(null) }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(ui.switcherOpen, ui.resumeCount) {
        // On its way out: the cards stay as they are while they fade.
        if (!ui.switcherOpen) { wasOpen = false; return@LaunchedEffect }
        // Opened again before it had quite gone (Home was left in between): not last time's cards.
        if (!wasOpen) { wasOpen = true; recent = null }
        val openedAt = System.currentTimeMillis()
        access = RecentApps.hasAccess(context)
        if (!access) onListed()
        val pkgs = withContext(Dispatchers.IO) { RecentApps.recentPackages(context) }
        // Previews saved before Home last restarted. The cards in view first; the rest follow.
        val missing = pkgs.filter { it !in Snapshots.shots }
        suspend fun fetch(some: List<String>) {
            if (some.isEmpty()) return
            val saved = withContext(Dispatchers.IO) { Snapshots.readFromDisk(context, some) }
            // One closed meanwhile stays closed.
            saved.forEach { (pkg, img) -> if (pkg !in Snapshots.shots && (Snapshots.dismissed[pkg] ?: 0L) < openedAt) Snapshots.put(pkg, img) }
        }
        val near = pkgs.take(3)
        fetch(missing.filter { it in near })
        val byPkg = vm.apps.filter { !it.isWorkProfile }.groupBy { it.pkg }
        // Home's own Settings, as its own card: Home's icon, named Settings.
        val settings = withContext(Dispatchers.IO) { vm.repo.selfApp() }?.let {
            it.copy(label = "Settings", component = android.content.ComponentName(RecentApps.HOME_SETTINGS, "settings"))
        }
        val others = vm.apps.filter { it.isWorkProfile }.groupBy { it.pkg }
        // One closed while this was being read stays closed (it came back for a moment otherwise).
        recent = pkgs.filter { (Snapshots.dismissed[it] ?: 0L) < openedAt }.mapNotNull {
            when {
                it == RecentApps.HOME_SETTINGS -> settings
                it.endsWith(RecentApps.CLONE) -> others[it.removeSuffix(RecentApps.CLONE)]?.firstOrNull()
                else -> byPkg[it]?.firstOrNull()
            }
        }
        onListed()
        fetch(missing.filter { it !in near })
    }
    val p = palette()
    val title = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.38f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (recent != null) com.shatheitguy.launcher.nav.HomeSignals.onSwitcherTouched?.invoke()
                }
            }
            .clickable(remember { MutableInteractionSource() }, null) { ui.switcherOpen = false },
        contentAlignment = Alignment.Center,
    ) {
        when {
            !access -> Column(
                Modifier
                    .widthIn(max = 460.dp)
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = if (p.dark) 0.32f else 0.12f), RoundedCornerShape(26.dp))
                    .glass(RoundedCornerShape(26.dp), p.glass, p.glassBorder)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText("Recent apps", style = title)
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "To list the apps you used last, Home needs Usage access. Android asks you in Settings; the list stays on this device.",
                    style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, textAlign = TextAlign.Center),
                )
                Spacer(Modifier.height(18.dp))
                BasicText(
                    "Allow Usage access…",
                    Modifier
                        .background(p.accent, RoundedCornerShape(14.dp))
                        .clickable { runCatching { context.startActivity(RecentApps.accessSettingsIntent(context)) } }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            recent == null -> Unit
            recent!!.isEmpty() -> BasicText("No recent apps", style = title)
            else -> {
                // Stopping the app and deleting its picture can block for a second or more (most of
                // all for the app just left), so it happens off the main thread: the card goes at once.
                fun close(pkg: String) {
                    Snapshots.dismiss(context, pkg)
                    if (pkg != RecentApps.HOME_SETTINGS && !pkg.endsWith(RecentApps.CLONE)) Thread {
                        // A call ringing or connected: the card just goes; nothing is stopped.
                        val mode = runCatching { context.getSystemService(android.media.AudioManager::class.java).mode }.getOrDefault(0)
                        if (mode == android.media.AudioManager.MODE_RINGTONE || mode == android.media.AudioManager.MODE_IN_CALL ||
                            mode == android.media.AudioManager.MODE_IN_COMMUNICATION) return@Thread
                        // Next time it opens from its first screen, not the page it was left on.
                        Snapshots.startFreshNext(context, pkg)
                        val am = context.getSystemService(android.app.ActivityManager::class.java)
                        // A player keeps its process alive while it plays: stop the music first,
                        // give it a moment to wind down its service, then the process can go.
                        if (com.shatheitguy.launcher.data.MediaStop.stop(context, pkg)) runCatching { Thread.sleep(800) }
                        runCatching { am.killBackgroundProcesses(pkg) }
                    }.start()
                }
                SwitcherCarousel(
                    vm, ui, host, recent!!, slideIn,
                    onClose = { pkg ->
                        close(pkg)
                        recent = recent!!.filter { it.recentKey != pkg }
                        // Closing the last card goes straight back to the Home Screen.
                        if (recent!!.isEmpty()) ui.switcherOpen = false
                    },
                )
            }
        }
    }
}

/**
 * iOS-style cards: the newest app in front, older ones stacked behind it to the left. Swipe right
 * to go back through them: cards on the left move slower than the one leaving to the right, so
 * they fan out from the stack; letting go settles on the nearest card with the finger's speed.
 * Tap a card to open the app; swipe it up to close it.
 */
@Composable
private fun SwitcherCarousel(
    vm: LauncherViewModel, ui: UiState, host: LauncherHost, apps: List<AppInfo>, slideIn: Boolean,
    onClose: (String) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardH = maxHeight * 0.60f
        val cardW = cardH * (maxWidth / maxHeight)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val cardWPx = with(density) { cardW.toPx() }
        val gapPx = with(density) { 22.dp.toPx() }
        // How far apart stacked cards sit, and how far a card leaving to the right travels.
        val behind = cardWPx * 0.52f
        val ahead = cardWPx + gapPx
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        /** Scroll position in cards: 0 = newest in front, 1 = the one before it, and so on. */
        // Opened from the Home Screen, the cards sweep in from the right and settle into the
        // stack, as on iOS; opened from an app, its picture zooms into the front card instead.
        val pos = remember { androidx.compose.animation.core.Animatable(if (slideIn) 1.4f else 0f) }
        LaunchedEffect(Unit) {
            if (pos.value > 0f) pos.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.88f, stiffness = 230f))
        }
        val last = (apps.size - 1).coerceAtLeast(0).toFloat()
        // A card closed at the end of the stack: slide back onto the last one left.
        // (Not as the cards first sweep in: with two apps this stopped them on the second card.)
        var count by remember { mutableStateOf(apps.size) }
        LaunchedEffect(apps.size) {
            val fewer = apps.size < count
            count = apps.size
            if (fewer && pos.value > last) pos.animateTo(last, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 400f))
        }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(apps.size) {
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking(); scope.launch { pos.stop() } },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            // The card under the finger follows it: stacked cards move at the
                            // stacked spacing, past the front one at the full spacing.
                            val unit = if (pos.value < 0f) ahead else behind
                            var next = pos.value + dx / unit
                            // Past either end the stack resists, like a rubber band.
                            if (next < 0f) next = pos.value + dx / unit * 0.3f
                            if (next > last) next = pos.value + dx / unit * 0.3f
                            scope.launch { pos.snapTo(next) }
                        },
                        onDragEnd = {
                            val v = tracker.calculateVelocity().x / behind
                            // Where a flick would coast to, then the nearest card to that.
                            val target = kotlin.math.round(pos.value + v * 0.18f).coerceIn(0f, last)
                            scope.launch {
                                pos.animateTo(target, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 260f), initialVelocity = v)
                            }
                        },
                        onDragCancel = {
                            scope.launch { pos.animateTo(kotlin.math.round(pos.value).coerceIn(0f, last), androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 260f)) }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            apps.forEachIndexed { index, app ->
                androidx.compose.runtime.key(app.key) {
                    // When a card is closed the ones behind it glide up a place instead of jumping.
                    val slotState = androidx.compose.animation.core.animateFloatAsState(
                        index.toFloat(), androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 500f), label = "slot",
                    )
                    // d > 0: behind the front card (to the left); d < 0: already swiped past (right).
                    // Only whether the card is in view is read while building the cards: reading the
                    // scroll position here rebuilt every card on every frame of a swipe (jerky).
                    // Where it sits is read in the graphics layer below, which only moves it.
                    val inView by remember {
                        androidx.compose.runtime.derivedStateOf { (slotState.value - pos.value).let { it >= -1.6f && it <= 5f } }
                    }
                    if (inView) SwitcherCard(
                        vm, ui, host, app, cardW, cardH,
                        Modifier
                            .zIndex(-index.toFloat())
                            .graphicsLayer {
                                val dd = slotState.value - pos.value
                                translationX = if (dd >= 0f) -dd * behind else -dd * ahead
                                val depth = dd.coerceIn(0f, 4f)
                                val sc = 1f - depth * 0.035f
                                scaleX = sc; scaleY = sc
                                // The far end of the stack fades out instead of popping.
                                alpha = (1f - (dd - 3.5f).coerceAtLeast(0f) / 1.5f).coerceIn(0f, 1f)
                            },
                    ) { onClose(app.recentKey) }
                }
            }
        }
    }
}

@Composable
private fun SwitcherCard(
    vm: LauncherViewModel, ui: UiState, host: LauncherHost, app: AppInfo,
    w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, modifier: Modifier, onClose: () -> Unit,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The card's lift follows the finger directly (no animation in the way); letting go hands
    // the finger's speed to the fly-off or spring-back.
    var lift by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val hPx = with(density) { h.toPx() }
    // A clone app's picture is saved under its package name, shared with the main app.
    val shot = Snapshots.shots[app.recentKey] ?: Snapshots.shots[app.pkg]
    val shape = RoundedCornerShape(30.dp)
    // Where the card is on screen, so the app opens by growing out of it.
    var cardBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    Column(
        modifier
            .width(w)
            .pointerInput(app.key) {
                val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    // The card looks at touches before the tap target inside it and before the
                    // carousel, and claims the gesture the moment it's clearly vertical.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var total = androidx.compose.ui.geometry.Offset.Zero
                    var mine = false
                    // The finger is tracked from the moment it lands, so a quick flick has its speed.
                    tracker.resetTracking()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        val ax = kotlin.math.abs(total.x)
                        val ay = kotlin.math.abs(total.y)
                        if (!c.pressed) {
                            // Let go before the gesture was clearly the card's. A quick flick upward
                            // still closes it; any other real movement is not a tap either (it
                            // opened the app, or on the space around the card closed Recent apps).
                            if (total.y < 0f && ay >= ax) {
                                val v = tracker.calculateVelocity().y
                                // Short but fast: the speed alone says it was a flick to close.
                                if (CardSwipe.closes(total.y, v, hPx, density.density) || v / density.density < -650f) {
                                    c.consume()
                                    settling?.cancel()
                                    lift = total.y
                                    settling = scope.launch {
                                        val to = -hPx * 1.25f
                                        androidx.compose.animation.core.animate(total.y, to, v,
                                            androidx.compose.animation.core.tween(CardSwipe.flyMillis(total.y - to, v), easing = androidx.compose.animation.core.LinearOutSlowInEasing)) { x, _ -> lift = x }
                                        onClose()
                                    }
                                    return@awaitEachGesture
                                }
                            }
                            if (ax > slop * 0.35f || ay > slop * 0.35f) c.consume()
                            return@awaitEachGesture
                        }
                        tracker.addPosition(c.uptimeMillis, c.position)
                        total += c.positionChange()
                        val nx = kotlin.math.abs(total.x)
                        val ny = kotlin.math.abs(total.y)
                        // Upward unless clearly sideways: a thumb's flick runs a little diagonal.
                        if (ny > slop * 0.5f && ny > nx * 0.75f) { mine = true; c.consume(); break }
                        if (nx > slop && nx > ny * 1.5f) break
                    }
                    if (!mine) return@awaitEachGesture
                    settling?.cancel()
                    // The way the finger has already come counts too.
                    lift = total.y.coerceAtMost(0f)
                    var ok = false
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) { ok = true; c.consume(); break }
                        tracker.addPosition(c.uptimeMillis, c.position)
                        val dy = c.positionChange().y
                        c.consume()
                        // Up moves 1:1; down resists, like pulling against a rubber band.
                        val next = lift + if (lift + dy > 0f) dy * 0.25f else dy
                        lift = next.coerceAtMost(hPx * 0.08f)
                    }
                    val v = if (ok) tracker.calculateVelocity().y else 0f
                    val from = lift
                    settling = scope.launch {
                        if (ok && CardSwipe.closes(from, v, hPx, density.density)) {
                            val to = -hPx * 1.25f
                            val ms = CardSwipe.flyMillis(from - to, v)
                            androidx.compose.animation.core.animate(from, to, v,
                                androidx.compose.animation.core.tween(ms, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) { x, _ -> lift = x }
                            onClose()
                        } else {
                            androidx.compose.animation.core.animate(from, 0f, v,
                                androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 600f)) { x, _ -> lift = x }
                        }
                    }
                }
            }
            .graphicsLayer {
                translationY = lift
                val frac = (-lift / hPx).coerceIn(0f, 1f)
                scaleX = 1f - frac * 0.06f
                scaleY = scaleX
                alpha = 1f - frac * 0.5f
            },
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            IconImage(vm.repo.icons[app.key], 30.dp)
            Spacer(Modifier.width(10.dp))
            BasicText(
                app.label,
                style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .width(w)
                .height(h)
                .shadow(24.dp, shape, clip = false)
                .clip(shape)
                .background(Color(0xFF1C1C1E))
                .onGloballyPositioned { cardBounds = it.boundsInRoot() }
                .clickable {
                    // Home's Settings opens again on the page it was left on.
                    if (app.pkg == RecentApps.HOME_SETTINGS) { ui.switcherOpen = false; ui.settingsOpen = true }
                    else { host.launch(app, cardBounds); ui.switcherOpen = false }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (shot != null) {
                androidx.compose.foundation.Image(
                    shot, contentDescription = app.label, modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconImage(vm.repo.icons[app.key], w * 0.30f)
                    Spacer(Modifier.height(14.dp))
                    BasicText(app.label, style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.85f), fontSize = 18.sp, fontWeight = FontWeight.Medium))
                }
            }
        }
    }
}

/** The app's key in Recent apps: clone apps have their own card. */
private val AppInfo.recentKey: String get() = RecentApps.keyOf(pkg, isWorkProfile)
