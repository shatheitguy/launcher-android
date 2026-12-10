package com.shatheitguy.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.core.SearchRanker
import kotlinx.coroutines.delay

/** Swipe down on the Home Screen (or tap the Search pill): find apps, or search the web. */
@Composable
fun SearchOverlay(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    AnimatedVisibility(
        visible = ui.searchOpen,
        enter = fadeIn(tween(180)) + slideInVertically(tween(260)) { -it / 8 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { -it / 10 },
    ) {
        SearchContent(vm, ui, host, m)
    }
}

@Composable
private fun SearchContent(vm: LauncherViewModel, ui: UiState, host: LauncherHost, m: Metrics) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focus.requestFocus() }
    }
    fun close() { focusManager.clearFocus(); ui.searchOpen = false }
    val results = remember(query, vm.apps, vm.usage) {
        SearchRanker.rank(vm.apps, query, { it.label }, { vm.usageOf(it.key) })
    }
    val suggestions = remember(vm.apps, vm.usage) {
        vm.apps.sortedByDescending { vm.usageOf(it.key) }.take(if (m.isTablet) 6 else 4)
    }
    val p = palette()
    val maxW = if (m.isTablet) 640.dp else 10000.dp
    val cardShape = RoundedCornerShape(18.dp)

    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { close() },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = maxW)
                .fillMaxWidth()
                .padding(top = m.topInset + 12.dp, start = 16.dp, end = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search",
                    active = true,
                    onActivate = {},
                    onSubmit = {
                        val top = results.firstOrNull()
                        if (top != null) host.launch(top, null) else if (query.isNotBlank()) Actions.webSearch(context, query)
                        close()
                    },
                    focus = focus,
                    modifier = Modifier.weight(1f),
                )
                BasicText(
                    "Cancel",
                    style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 17.sp),
                    modifier = Modifier.clickable { close() }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().imePadding(),
            ) {
                if (query.isBlank()) {
                    if (suggestions.isNotEmpty()) item("sugg") {
                        Section("Suggestions") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = if (p.dark) 0.32f else 0.12f), cardShape).glass(cardShape, p.glass, p.glassBorder)
                                    .clickable(remember { MutableInteractionSource() }, null) {}
                                    .padding(vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                suggestions.forEach { app ->
                                    LibraryIcon(vm, ui, host, app.key, minOf(m.icon.value, 60f).dp, label = true, labelWidth = 76.dp)
                                }
                            }
                        }
                    }
                } else {
                    if (results.isNotEmpty()) item("apps") {
                        Section(if (results.size == 1) "Top Hit" else "Apps") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = if (p.dark) 0.32f else 0.12f), cardShape).glass(cardShape, p.glass, p.glassBorder)
                                    .clickable(remember { MutableInteractionSource() }, null) {}
                                    .padding(vertical = 4.dp),
                            ) {
                                results.take(10).forEachIndexed { i, app ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LibraryIcon(vm, ui, host, app.key, if (i == 0) 52.dp else 40.dp)
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f).clickable { host.launch(app, null); close() }) {
                                            BasicText(app.label, style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = if (i == 0) 18.sp else 17.sp, fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (app.isWorkProfile) BasicText("Work", style = TextStyle(fontFamily = Inter, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item("web") {
                        Section("Search") {
                            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = if (p.dark) 0.32f else 0.12f), cardShape).glass(cardShape, p.glass, p.glassBorder)) {
                                ActionRow(Icons.Filled.Search, "Search the web for “$query”") { Actions.webSearch(context, query); close() }
                                Box(Modifier.fillMaxWidth().padding(start = 50.dp).height(0.5.dp).background(Color.White.copy(alpha = 0.18f)))
                                ActionRow(Icons.Filled.ShoppingCart, "Find “$query” in the app store") { Actions.storeSearch(context, query); close() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        BasicText(title, style = LauncherText.sectionHeader.copy(fontSize = 15.sp, color = Color.White.copy(alpha = 0.85f)), modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
        content()
    }
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        BasicText(text, style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
