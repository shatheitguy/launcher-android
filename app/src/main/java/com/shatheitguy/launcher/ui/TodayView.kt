package com.shatheitguy.launcher.ui

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.core.BuiltinWidget
import com.shatheitguy.launcher.core.WidgetSize
import com.shatheitguy.launcher.data.RecentApps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * How far the Today View is in (0 to 1). A finger sets it at once, every frame of a swipe;
 * letting go springs it open or closed. (Setting it through a coroutine each move could land
 * after the spring had started and stop it part way.)
 */
class TodayPos {
    var value by androidx.compose.runtime.mutableFloatStateOf(0f)
    private var job: kotlinx.coroutines.Job? = null
    /** A finger is on the Home Screen. Only then may the pager's scrolling move the page: its
     * last bit of movement, reported just after the finger lifts, stopped the spring part way. */
    var held = false
    fun drag(to: Float) { job?.cancel(); job = null; value = to.coerceIn(0f, 1f) }
    fun animateTo(scope: CoroutineScope, target: Float) {
        job?.cancel()
        val from = value
        job = scope.launch {
            androidx.compose.animation.core.animate(from, target, animationSpec = spring(dampingRatio = 1f, stiffness = 1100f)) { v, _ -> value = v }
        }
    }
}

/** Opens (1) or closes (0) the Today View with the same spring as a finished swipe. */
fun settleToday(scope: CoroutineScope, today: TodayPos, ui: UiState, open: Boolean) {
    ui.todayOpen = open
    today.animateTo(scope, if (open) 1f else 0f)
}

/** The widgets the Today View can hold: Home's own, and Screen Time. */
enum class TodayWidget(val id: String, val title: String) {
    BATTERY("battery", "Batteries"),
    SCREEN_TIME("screentime", "Screen Time"),
    WEATHER("weather", "Weather"),
    CALENDAR("calendar", "Calendar"),
    CLOCK("clock", "Clock");
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

/**
 * The Today View, as on iOS: swipe right on the first Home Screen page and a page of widgets
 * slides in with the finger over the blurred Home Screen. Touch and hold to edit it, as on the
 * Home Screen: widgets jiggle, the minus removes one and the plus adds one.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodayView(vm: LauncherViewModel, ui: UiState, today: TodayPos, scope: CoroutineScope) {
    val f = today.value
    if (f <= 0.001f && !ui.todayOpen) { ui.todayEditing = false; return }
    val width = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
    BackHandler(ui.todayOpen) { if (ui.todayEditing) ui.todayEditing = false else settleToday(scope, today, ui, false) }
    val ids by vm.prefs.todayWidgets.collectAsState()
    val widgets = ids.mapNotNull { TodayWidget.of(it) }
    var adding by remember { mutableStateOf(false) }
    val editing = ui.todayEditing
    val time: androidx.compose.runtime.State<Float>? = if (editing) {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "todayJiggle")
        t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1300, easing = androidx.compose.animation.core.LinearEasing)), label = "t")
    } else null
    val drag = rememberDraggableState { dx -> if (!editing) today.drag(today.value + dx / width) }
    Box(
        Modifier
            .fillMaxSize()
            // A darker veil over the blurred Home Screen, fading in with the swipe.
            .background(Color.Black.copy(alpha = 0.38f * f))
            .draggable(
                drag, Orientation.Horizontal, enabled = !editing,
                onDragStopped = { v -> settleToday(scope, today, ui, v > 400f || (v > -400f && today.value > 0.5f)) },
            )
            .combinedClickable(
                remember { MutableInteractionSource() }, null,
                onLongClick = { ui.todayEditing = true },
            ) { if (editing) ui.todayEditing = false else settleToday(scope, today, ui, false) },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                // The whole page slides in from the left with the finger, like a page of iOS.
                .graphicsLayer { translationX = (f - 1f) * width }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 56.dp, bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                if (editing) {
                    TodayPill("+") { adding = true }
                    Spacer(Modifier.weight(1f))
                    TodayPill("Done") { ui.todayEditing = false }
                }
            }
            val weather by vm.weather.now.collectAsState()
            val allowed by vm.weather.allowed.collectAsState()
            androidx.compose.runtime.CompositionLocalProvider(LocalWidgetGlass provides true) {
            widgets.forEachIndexed { i, w ->
                Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().jiggle(editing, time, w.id.hashCode(), 0.6f)) {
                    val wide = Modifier.fillMaxWidth()
                    when (w) {
                        TodayWidget.SCREEN_TIME -> ScreenTimeWidget(vm, ui, wide)
                        TodayWidget.BATTERY -> BuiltinWidgetView(BuiltinWidget.BATTERY, WidgetSize.MEDIUM, null, false, wide.aspectRatio(2.12f))
                        TodayWidget.WEATHER -> BuiltinWidgetView(BuiltinWidget.WEATHER, WidgetSize.MEDIUM, weather, allowed, wide.aspectRatio(2.12f))
                        TodayWidget.CALENDAR -> BuiltinWidgetView(BuiltinWidget.CALENDAR, WidgetSize.MEDIUM, null, false, wide.aspectRatio(2.12f))
                        TodayWidget.CLOCK -> Box(wide) { BuiltinWidgetView(BuiltinWidget.CLOCK, WidgetSize.SMALL, null, false, Modifier.fillMaxWidth(0.48f).aspectRatio(1f)) }
                    }
                    if (editing) RemoveDot(Modifier.align(Alignment.TopStart).offset((-8).dp, (-8).dp)) {
                        vm.prefs.setTodayWidgets(ids.filterIndexed { k, _ -> k != i })
                    }
                }
            }
            }
            if (widgets.isEmpty()) {
                BasicText(
                    if (editing) "Tap + to add a widget." else "Touch and hold to add widgets.",
                    style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp),
                    modifier = Modifier.padding(top = 120.dp),
                )
            }
        }
        if (adding) TodayAddSheet(ids, onPick = { vm.prefs.setTodayWidgets(listOf(it.id) + ids); adding = false }, onClose = { adding = false })
    }
}

@Composable
private fun TodayPill(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF3A3A3C).copy(alpha = 0.92f)).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
    }
}

/** The grey minus in the corner of a jiggling widget, as on the Home Screen. */
@Composable
private fun RemoveDot(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(26.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF8E8E93)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 11.dp, height = 2.5.dp).clip(RoundedCornerShape(2.dp)).background(Color.Black))
    }
}

/** Picks a widget to add: those not on the Today View yet. */
@Composable
private fun TodayAddSheet(have: List<String>, onPick: (TodayWidget) -> Unit, onClose: () -> Unit) {
    val left = TodayWidget.entries.filter { it.id !in have }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Color(0xFF1C1C1E)).clickable(remember { MutableInteractionSource() }, null) {}
                .padding(top = 18.dp, bottom = 40.dp),
        ) {
            BasicText(
                "Add a Widget", Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold),
            )
            if (left.isEmpty()) BasicText(
                "Every widget is already on this page.", Modifier.padding(20.dp),
                style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp),
            )
            left.forEach { w ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(w) }.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(w.title, Modifier.weight(1f), style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 17.sp))
                    BasicText("Add", style = TextStyle(fontFamily = Inter, color = Color(0xFF0A84FF), fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

/** Screen Time's last figures, kept while Home runs. */
private var lastUsage: Usage? = null

private class Usage(val total: Long, val hours: LongArray, val apps: List<Pair<String, Long>>)

/** Today's time in apps, from Android's usage data (the same access Recent apps uses). */
private fun usageToday(context: Context, ignore: Set<String>): Usage? {
    if (!RecentApps.hasAccess(context)) return null
    val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val start = cal.timeInMillis
    val now = System.currentTimeMillis()
    val events = usm.queryEvents(start, now)
    @Suppress("DEPRECATION")
    val resumed = if (Build.VERSION.SDK_INT >= 29) UsageEvents.Event.ACTIVITY_RESUMED else UsageEvents.Event.MOVE_TO_FOREGROUND
    @Suppress("DEPRECATION")
    val paused = if (Build.VERSION.SDK_INT >= 29) UsageEvents.Event.ACTIVITY_PAUSED else UsageEvents.Event.MOVE_TO_BACKGROUND
    val hours = LongArray(24)
    val perApp = HashMap<String, Long>()
    var front: String? = null
    var since = 0L
    fun add(pkg: String, from: Long, to: Long) {
        if (to <= from || pkg in ignore) return
        perApp[pkg] = (perApp[pkg] ?: 0L) + (to - from)
        var t = from
        while (t < to) {
            val h = ((t - start) / 3_600_000L).toInt().coerceIn(0, 23)
            val end = minOf(to, start + (h + 1) * 3_600_000L)
            hours[h] += end - t
            t = end
        }
    }
    val e = UsageEvents.Event()
    while (events.hasNextEvent()) {
        events.getNextEvent(e)
        when (e.eventType) {
            resumed -> { front?.let { add(it, since, e.timeStamp) }; front = e.packageName; since = e.timeStamp }
            paused -> if (e.packageName == front) { add(e.packageName, since, e.timeStamp); front = null }
            // Screen off or locked: the app in front stops counting, as Digital Wellbeing does.
            UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.KEYGUARD_SHOWN ->
                { front?.let { add(it, since, e.timeStamp) }; front = null }
        }
    }
    front?.let { add(it, since, now) }
    return Usage(hours.sum(), hours, perApp.entries.sortedByDescending { it.value }.take(6).map { it.key to it.value })
}

private fun duration(ms: Long): String {
    val m = ms / 60_000L
    return when {
        m < 1 -> "0m"
        m < 60 -> "${m}m"
        else -> "${m / 60}h ${m % 60}m"
    }
}

@Composable
private fun ScreenTimeWidget(vm: LauncherViewModel, ui: UiState, modifier: Modifier) {
    val context = LocalContext.current
    // Starts from the last figures, so opening the page shows them at once instead of the
    // "Turn on Usage access" text for a moment (that flickered the widget on every swipe).
    val usage by produceState(lastUsage, ui.resumeCount) {
        while (true) {
            val u = withContext(Dispatchers.IO) {
                runCatching { usageToday(context, setOf(context.packageName, "com.android.systemui")) }.getOrNull()
            }
            if (u != null || lastUsage == null) { value = u; lastUsage = u }
            delay(60_000)
        }
    }
    val byPkg = remember(vm.apps) { vm.apps.filter { !it.isWorkProfile }.associateBy { it.pkg } }
    val grey = Color.White.copy(alpha = 0.55f)
    val small = TextStyle(fontFamily = Inter, color = grey, fontSize = 12.sp)
    Column(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF1C1C1E).copy(alpha = 0.5f))
            .then(if (usage == null) Modifier.clickable { Actions.start(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } else Modifier)
            .padding(16.dp),
    ) {
        val u = usage
        BasicText(
            if (u == null) "Turn on Usage access for Home to see your Screen Time." else "Screen Time · Today",
            style = small.copy(fontSize = 13.sp),
        )
        Spacer(Modifier.height(10.dp))
        // Minutes in each hour of the day, on a 60-minute scale.
        Row(Modifier.fillMaxWidth().height(150.dp)) {
            Canvas(Modifier.weight(1f).fillMaxSize()) {
                val line = Color.White.copy(alpha = 0.18f)
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                for (i in 0..2) {
                    val y = size.height * i / 2f
                    drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                for (i in 0..3) {
                    val x = size.width * i / 4f
                    drawLine(line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx(), pathEffect = dash)
                }
                val hours = u?.hours ?: return@Canvas
                val slot = size.width / 24f
                hours.forEachIndexed { h, ms ->
                    val frac = (ms / 3_600_000f).coerceIn(0f, 1f)
                    if (frac <= 0f) return@forEachIndexed
                    val bh = size.height * frac
                    drawRoundRect(
                        Color(0xFF0A84FF), Offset(h * slot + slot * 0.18f, size.height - bh),
                        androidx.compose.ui.geometry.Size(slot * 0.64f, bh),
                        androidx.compose.ui.geometry.CornerRadius(slot * 0.2f),
                    )
                }
            }
            Column(Modifier.padding(start = 6.dp).height(150.dp), verticalArrangement = Arrangement.SpaceBetween) {
                BasicText("60m", style = small); BasicText("30m", style = small); BasicText("0", style = small)
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 34.dp, top = 4.dp)) {
            listOf("12 AM", "6 AM", "12 PM", "6 PM").forEach { BasicText(it, Modifier.weight(1f), style = small) }
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            if (u == null) "--" else duration(u.total),
            style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(14.dp))
        // The six apps used most today, two to a row.
        val apps = u?.apps.orEmpty()
        for (row in 0 until 3) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                for (col in 0 until 2) {
                    val entry = apps.getOrNull(row * 2 + col)
                    val info = entry?.let { byPkg[it.first] }
                    AppUsageRow(
                        info?.let { vm.repo.icons[it.key] },
                        entry?.let { duration(it.second) } ?: "--",
                        info?.label ?: if (entry != null) entry.first.substringAfterLast('.') else "--",
                        Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppUsageRow(icon: ImageBitmap?, time: String, name: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) IconImage(icon, 38.dp)
        else Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.12f)))
        Column(Modifier.padding(start = 12.dp)) {
            BasicText(time, style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium))
            BasicText(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp))
        }
    }
}

