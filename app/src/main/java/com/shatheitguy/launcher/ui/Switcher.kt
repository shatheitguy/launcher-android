package com.shatheitguy.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home's App Switcher: recently used apps as big cards, newest first, opened by swiping up on the
 * Home Screen. Android doesn't let other launchers show live app previews, so each card shows the
 * app's icon and name.
 */
@Composable
fun SwitcherOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    AnimatedVisibility(
        visible = ui.switcherOpen,
        enter = fadeIn(tween(180)) + scaleIn(tween(260), initialScale = 0.94f),
        exit = fadeOut(tween(150)) + scaleOut(tween(180), targetScale = 0.96f),
    ) {
        SwitcherContent(vm, ui, host, m)
    }
}

@Composable
private fun SwitcherContent(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(RecentApps.hasAccess(context)) }
    var recent by remember { mutableStateOf<List<AppInfo>?>(null) }
    LaunchedEffect(ui.switcherOpen, ui.resumeCount) {
        access = RecentApps.hasAccess(context)
        val pkgs = withContext(Dispatchers.IO) { RecentApps.recentPackages(context) }
        val byPkg = vm.apps.filter { !it.isWorkProfile }.groupBy { it.pkg }
        recent = pkgs.mapNotNull { byPkg[it]?.firstOrNull() }
    }
    val p = palette()
    val title = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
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
            recent!!.isEmpty() -> BasicText("No recent apps yet", style = title)
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText("Recent apps", style = title)
                Spacer(Modifier.height(20.dp))
                val cardW = if (m.isTablet) 220.dp else 170.dp
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(recent!!, key = { it.key }) { app -> SwitcherCard(vm, ui, host, app, cardW) }
                }
            }
        }
    }
}

@Composable
private fun SwitcherCard(vm: LauncherViewModel, ui: UiState, host: LauncherHost, app: AppInfo, w: androidx.compose.ui.unit.Dp) {
    val p = palette()
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier
            .width(w)
            .height(w * 1.35f)
            .background(Color.Black.copy(alpha = if (p.dark) 0.30f else 0.10f), shape)
            .glass(shape, p.glass, p.glassBorder)
            .clickable { ui.switcherOpen = false; host.launch(app, null) }
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconImage(vm.repo.icons[app.key], w * 0.42f)
        Spacer(Modifier.height(16.dp))
        BasicText(
            app.label,
            style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}
