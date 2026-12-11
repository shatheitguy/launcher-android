package com.shatheitguy.launcher.ui

import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.view.drawToBitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.text.TextStyle
import com.shatheitguy.launcher.core.AppKey
import com.shatheitguy.launcher.core.BadgeCounter
import com.shatheitguy.launcher.core.FolderItem
import com.shatheitguy.launcher.core.WidgetItem
import com.shatheitguy.launcher.data.Widgets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Press handling shared by every icon, folder and widget:
 * tap; touch-and-hold for the quick-action menu; keep holding and move to start dragging.
 * In edit mode a short hold starts the drag straight away.
 *
 * Runs in the Initial pass so it sees the press before the pager, but it only consumes events once
 * it has recognised a tap or a hold, so swiping between pages still works from on top of an icon.
 */
@Composable
fun Modifier.launcherPress(
    ui: UiState,
    jiggle: Boolean,
    haptic: HapticFeedback,
    coords: () -> LayoutCoordinates?,
    consumeTap: Boolean = true,
    onPress: (Boolean) -> Unit = {},
    onTap: (Offset) -> Unit,
    onLongPress: (Rect) -> Unit,
    onDragStart: (Offset, Rect) -> Unit,
): Modifier {
    // The gesture below lives as long as [jiggle] stays the same, but the slot it's on can be
    // reused for a different app (search results, App Library, folders) or the item can change
    // (an app dropped into a folder, a widget resized). Always act on the latest callbacks, never
    // on the ones from when the gesture started, or a tap opens the wrong app and a drag puts back
    // an old copy of a folder.
    val latestCoords = rememberUpdatedState(coords)
    val latestPress = rememberUpdatedState(onPress)
    val latestTap = rememberUpdatedState(onTap)
    val latestLong = rememberUpdatedState(onLongPress)
    val latestDrag = rememberUpdatedState(onDragStart)
    return pointerInput(jiggle) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (ui.drag != null) return@awaitEachGesture
            ui.itemPointer = down.id.value
            latestPress.value(true)
            try {
                pressGesture(
                    ui, jiggle, haptic, { latestCoords.value() }, consumeTap,
                    { latestTap.value(it) }, { latestLong.value(it) }, { p, r -> latestDrag.value(p, r) }, down,
                )
            } finally { latestPress.value(false) }
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.pressGesture(
    ui: UiState,
    jiggle: Boolean,
    haptic: HapticFeedback,
    coords: () -> LayoutCoordinates?,
    consumeTap: Boolean,
    onTap: (Offset) -> Unit,
    onLongPress: (Rect) -> Unit,
    onDragStart: (Offset, Rect) -> Unit,
    down: androidx.compose.ui.input.pointer.PointerInputChange,
) {
    if (true) { // plain block: a lambda here would break the restricted pointer scope
        val slop = viewConfiguration.touchSlop
        val timeout = if (jiggle) 170L else viewConfiguration.longPressTimeoutMillis
        // 1 = tap, 2 = cancelled (moved / taken by someone else), null = held long enough
        val outcome = withTimeoutOrNull(timeout) {
            var result = 2
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id }
                if (c == null) { result = 2; break }
                if (!c.pressed) {
                    result = if (c.isConsumed) 2 else 1
                    if (result == 1 && consumeTap) c.consume()
                    break
                }
                if ((c.position - down.position).getDistance() > slop) { result = 2; break }
            }
            result
        }
        when (outcome) {
            1 -> onTap(down.position)
            2 -> Unit
            else -> {
                val lc = coords()
                if (lc == null || !lc.isAttached) return
                val bounds = lc.boundsInRoot()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (jiggle) {
                    onDragStart(lc.localToRoot(down.position), bounds)
                    return
                }
                onLongPress(bounds)
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { c.consume(); break }
                    if ((c.position - down.position).getDistance() > slop * 1.5f) {
                        val pos = if (lc.isAttached) lc.localToRoot(c.position) else bounds.topLeft + c.position
                        onDragStart(pos, bounds)
                        break
                    }
                    c.consume()
                }
            }
        }
    }
}

/**
 * Taps, holds and up/down swipes on empty Home Screen space. Ignores presses an icon is handling.
 */
fun Modifier.homeBackground(
    ui: UiState,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onSwipeDown: () -> Unit,
    onSwipeUp: () -> Unit = {},
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var result = 2
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == down.id }
                if (c == null) { result = 2; break }
                if (!c.pressed) { result = if (c.isConsumed) 2 else 1; break }
                val d = c.position - down.position
                if (d.getDistance() > slop) {
                    result = when {
                        c.isConsumed -> 2
                        d.y > 0 && d.y > abs(d.x) * 1.4f -> 3
                        d.y < 0 && -d.y > abs(d.x) * 1.4f -> 4
                        else -> 2
                    }
                    break
                }
            }
            result
        }
        val ownedByItem = ui.itemPointer == down.id.value
        when (outcome) {
            1 -> if (!ownedByItem) onTap()
            null -> if (!ownedByItem && ui.drag == null && ui.menu == null) onLongPress()
            3 -> {
                val need = 36.dp.toPx()
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed || c.isConsumed || ui.drag != null) break
                    if (c.position.y - down.position.y > need) { onSwipeDown(); break }
                }
            }
            4 -> {
                val need = 48.dp.toPx()
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed || c.isConsumed || ui.drag != null) break
                    if (down.position.y - c.position.y > need) { onSwipeUp(); break }
                }
            }
        }
    }
}

/** iOS darkens an icon while your finger is on it; this tints only the icon's own pixels. */
fun Modifier.pressDim(pressed: Boolean): Modifier = composed {
    val a by animateFloatAsState(if (pressed) 0.32f else 0f, tween(if (pressed) 60 else 220), label = "dim")
    if (a <= 0.001f) this else graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent { drawContent(); drawRect(Color.Black.copy(alpha = a), blendMode = BlendMode.SrcAtop) }
}

/** Edit-mode wobble: each item rocks by a couple of degrees, out of step with its neighbours. */
fun Modifier.jiggle(active: Boolean, time: State<Float>?, seed: Int, amount: Float = 1f): Modifier =
    if (!active || time == null) this else graphicsLayer {
        val phase = (seed and 0xff) / 255f
        val dir = if (seed and 0x100 == 0) 1f else -1f
        val speed = if (seed and 0x200 == 0) 4f else 5f // whole turns per timeline loop, so it never jumps
        rotationZ = amount * dir * 1.6f * sin(((time.value * speed + phase) * 2f * PI).toFloat())
        translationY = amount * 0.5f * density * sin(((time.value * speed * 2f + phase) * 2f * PI).toFloat())
    }

@Composable
fun IconImage(bitmap: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = modifier.size(size), filterQuality = FilterQuality.Medium)
    } else {
        Box(modifier.size(size).clip(SquircleShape).background(Color.White.copy(alpha = 0.25f)))
    }
}

@Composable
fun Badge(count: Int, iconSize: Dp, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val h = (iconSize.value * 0.36f).coerceIn(18f, 26f).dp
    Box(
        modifier
            .sizeIn(minWidth = h, minHeight = h)
            .background(Color(0xFFFF3B30), CircleShape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            BadgeCounter.label(count),
            style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = (h.value * 0.58f).sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
fun MinusButton(iconSize: Dp, modifier: Modifier = Modifier) {
    val d = (iconSize.value * 0.34f).coerceIn(20f, 26f).dp
    Box(
        modifier.size(d).background(Color(0xE6BDBDC2), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(d * 0.45f).height(2.dp).background(Color(0xFF1C1C1E), CircleShape))
    }
}

/** Whether a tap at [local] (in the item's own box) hit the edit-mode minus button at the icon's corner. */
fun minusHit(local: Offset, iconLeft: Float, iconTop: Float, iconSizePx: Float): Boolean =
    local.x < iconLeft + iconSizePx * 0.36f && local.y < iconTop + iconSizePx * 0.36f

@Composable
fun IconWithLabel(
    icon: @Composable () -> Unit,
    label: String,
    iconSize: Dp,
    showLabel: Boolean,
    labelStyle: TextStyle,
    badge: Int,
    showMinus: Boolean,
    modifier: Modifier = Modifier,
    cellWidth: Dp = iconSize * 1.35f,
    iconModifier: Modifier = Modifier,
    pressed: Boolean = false,
) {
    Column(modifier.width(cellWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(iconSize).then(iconModifier)) {
            Box(Modifier.pressDim(pressed)) { icon() }
            Badge(badge, iconSize, Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-7).dp))
            if (showMinus) MinusButton(iconSize, Modifier.align(Alignment.TopStart).offset(x = (-7).dp, y = (-7).dp))
        }
        if (showLabel) {
            Spacer(Modifier.height(5.dp))
            BasicText(
                label,
                style = labelStyle.copy(textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(cellWidth),
            )
        }
    }
}

/** A folder on the Home Screen: a frosted tile showing up to nine of its apps. */
@Composable
fun FolderTile(folder: FolderItem, icons: Map<AppKey, ImageBitmap>, size: Dp, highlighted: Boolean = false) {
    val p = palette()
    val scale = if (highlighted) 1.12f else 1f
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .glass(SquircleShape, if (highlighted) p.glassStrong else p.glass, p.glassBorder)
    ) {
        val mini = size * 0.235f
        val gap = size * 0.05f
        val pad = (size - mini * 3 - gap * 2) / 2
        folder.apps.take(9).forEachIndexed { i, key ->
            val c = i % 3
            val r = i / 3
            IconImage(
                icons[key], mini,
                Modifier.offset(x = pad + (mini + gap) * c, y = pad + (mini + gap) * r),
            )
        }
    }
}

/** Shown behind an app when another app hovers over it, to say "drop to make a folder". */
@Composable
fun MergeHalo(size: Dp) {
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = 1.22f; scaleY = 1.22f }
            .clip(SquircleShape)
            .background(Color.White.copy(alpha = 0.35f))
    )
}

/** Another app's widget, hosted in place. [onView] hands out the view so a drag can snapshot it. */
@Composable
fun HostedWidget(
    widgets: Widgets,
    item: WidgetItem,
    widthDp: Float,
    heightDp: Float,
    interactive: Boolean,
    onView: (View) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(item.widgetId, widthDp, heightDp) { widgets.updateSize(item.widgetId, widthDp, heightDp) }
    Box(modifier.clip(smoothRect(22.dp))) {
        // Rebuilt when light/dark mode changes, so the widget takes the new colours.
        val night = androidx.compose.ui.platform.LocalConfiguration.current.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        widgets.matchTheme(night)
        androidx.compose.runtime.key(night) {
            AndroidView(
                factory = { widgets.view(item.widgetId).also(onView) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!interactive) {
            // In edit mode the widget shouldn't react to touches; this layer swallows them.
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { it.consume() }
                    } while (ev.changes.any { it.pressed })
                }
            })
        }
    }
}

fun snapshot(view: View?): ImageBitmap? = try {
    view?.takeIf { it.width > 0 && it.height > 0 }?.drawToBitmap()?.asImageBitmap()
} catch (_: Exception) {
    null
}

/** Remembers a LayoutCoordinates for press handling without causing recomposition. */
class CoordsHolder { var value: LayoutCoordinates? = null }

@Composable
fun rememberCoords(): CoordsHolder = remember { CoordsHolder() }

fun Modifier.trackCoords(holder: CoordsHolder): Modifier = onGloballyPositioned { holder.value = it }

@Composable
fun rememberViewRef(): ViewRef = remember { ViewRef() }
class ViewRef { var view: View? by mutableStateOf(null) }
