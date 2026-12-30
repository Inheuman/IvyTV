package com.noircipher.ivytv

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SECTIONS = listOf("Playlist", "General", "Audio", "IvyTV+", "About")

@Composable
fun SettingsWindow(
    prefs: SharedPreferences, playlists: List<Playlist>, active: Int, confirm: Int?,
    plus: Boolean, onTogglePlus: (Boolean) -> Unit,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onAskRemove: (Int) -> Unit,
    onCancel: () -> Unit, onConfirm: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val target = confirm?.let { playlists.getOrNull(it) }

    var gains by remember { mutableStateOf(parseGains(prefs.getString("eq_gains2", null))) }
    var limGain by remember { mutableStateOf(AppEqualizer.limiterGainDb) }
    fun saveLimiter() {
        AppEqualizer.limiterGainDb = limGain
        prefs.edit().putFloat("lim_gain", limGain).apply()
    }
    var stayLive by remember { mutableStateOf(prefs.getBoolean("stay_live", true)) }
    var bootOn by remember { mutableStateOf(prefs.getBoolean("start_on_boot", false)) }
    var overlayAllowed by remember { mutableStateOf(canOverlay(ctx)) }
    var overlayOk by remember { mutableStateOf(canOverlay(ctx) || homeOverrideEnabled(ctx)) }
    var section by remember { mutableStateOf("Playlist") }
    var page by remember { mutableStateOf("main") }
    var returned by remember { mutableStateOf(false) }

    fun save() {
        prefs.edit()
            .remove("audio_delay_ms")
            .putString("eq_gains2", formatGains(gains))
            .apply()
        AppEqualizer.update(gains)
    }

    DisposableEffect(ctx) {
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                overlayAllowed = canOverlay(ctx)
                overlayOk = overlayAllowed || homeOverrideEnabled(ctx)
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    BackHandler(enabled = page != "main") { page = "main"; returned = true }

    if (confirm != null && target != null) {
        Box(Modifier.fillMaxSize().background(Color(0xDD000000))) {
            RemoveConfirm(target.name, onCancel = onCancel, onRemove = { onConfirm(confirm) })
        }
        return
    }

    if (page == "limiter") {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
            Text("Limiter", fontSize = TextSize.Display, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 24.dp))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                LimiterView(
                    limGain,
                    onGain = { limGain = it; saveLimiter() },
                    onBack = { page = "main"; returned = true }
                )
            }
        }
        return
    }

    if (page == "eq") {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
            Text("Equalizer", fontSize = TextSize.Display, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 24.dp))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                EqualizerView(
                    gains,
                    onGains = { gains = it; save() },
                    onBack = { page = "main"; returned = true }
                )
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text(
            "Settings",
            fontSize = TextSize.Display,
            modifier = Modifier.padding(bottom = 24.dp),
            fontWeight = FontWeight.Medium
        )

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            val sectionFocus = remember { FocusRequester() }
            LazyColumn(
                Modifier
                    .width(200.dp)
                    .fillMaxHeight()
                    .focusRestorer()
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
            ) {
                items(SECTIONS, key = { it }) { s ->
                    SettingsSectionTab(
                        label = s,
                        isSelected = s == section,
                        autoFocus = !returned && s == section,
                        focusRequester = if (s == section) sectionFocus else null,
                        onFocus = { if (s != section) { section = s; returned = false } },
                        onClick = { section = s; returned = false }
                    )
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusProperties { left = sectionFocus }
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    when (section) {
                        "Playlist" -> PlaylistSection(
                            playlists.getOrNull(active)?.name ?: "",
                            focusFirst = !returned,
                            onRefresh = onRefresh,
                            onEdit = onEdit,
                            onRemove = { onAskRemove(active) }
                        )
                        "General" -> GeneralSection(
                            bootOn = bootOn,
                            overlayOk = overlayOk,
                            ctx = ctx,
                            stayLive = stayLive,
                            onToggleStayLive = {
                                stayLive = !stayLive
                                prefs.edit().putBoolean("stay_live", stayLive).apply()
                            },
                            onToggleBoot = {
                                bootOn = !bootOn
                                prefs.edit().putBoolean("start_on_boot", bootOn).apply()
                                if (bootOn && !overlayOk) {
                                    try {
                                        ctx.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${ctx.packageName}")
                                            )
                                        )
                                    } catch (_: Exception) { }
                                }
                            }
                        )
                        "Audio" -> {
                            SectionTitle("Audio")
                            Row2("Equalizer", false, autoFocus = returned) { page = "eq" }
                            Row2("Limiter", false) { page = "limiter" }
                        }
                        "IvyTV+" -> PlusSection(
                            plus = plus,
                            autoFocusFirst = !returned,
                            overlayAllowed = overlayAllowed,
                            onToggle = onTogglePlus
                        )
                        "About" -> AboutSection(autoFocusFirst = !returned)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionTab(
    label: String,
    isSelected: Boolean,
    autoFocus: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(autoFocus) {
        if (autoFocus && focusRequester != null) focusRequester.requestFocus()
    }

    LaunchedEffect(focused) {
        if (focused) onFocus()
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(vertical = 4.dp)
            .drawBehind {
                val fill = when {
                    focused -> Color.White
                    isSelected -> Surface2
                    else -> Color.Transparent
                }
                drawRoundRect(fill, cornerRadius = CornerRadius(size.height / 2f))
            }
            .onFocusChanged { focused = it.isFocused }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusable()
            .clickable { onClick() },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                label,
                fontSize = TextSize.Label,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                color = when {
                    focused -> Color.Black
                    isSelected -> Color.White
                    else -> Color(0xFFAAAAAA)
                }
            )
            if (isSelected) {
                Box(
                    Modifier
                        .size(4.dp)
                        .background(if (focused) Color.Black else Color.White, RoundedCornerShape(50))
                )
            }
        }
    }
}

@Composable
private fun PlaylistSection(
    name: String, focusFirst: Boolean,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onRemove: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    SectionTitle("Playlist")
    Text(name, fontSize = TextSize.Body, modifier = Modifier.padding(vertical = 4.dp), color = Color(0xFFCCCCCC))
    status?.let { Hint(it) }
    Spacer(Modifier.height(12.dp))
    Row2("Refresh playlist", false, autoFocus = focusFirst) {
        scope.launch {
            status = "Refreshing…"
            status = if (onRefresh()) "Playlist updated" else "Couldn't refresh. Using the saved copy."
        }
    }
    Row2("Edit playlist link", false) { onEdit() }
    Row2("Remove playlist", false) { onRemove() }
}

@Composable
private fun GeneralSection(
    bootOn: Boolean, overlayOk: Boolean, ctx: android.content.Context,
    stayLive: Boolean, onToggleStayLive: () -> Unit, onToggleBoot: () -> Unit
) {
    SectionTitle("Startup")
    ToggleRow("Start last channel when TV turns on", bootOn, autoFocus = true) { onToggleBoot() }
    if (bootOn) {
        Hint(
            if (overlayOk) "Ivy TV opens by itself when the TV starts up and plays your last channel. Works after a full start-up, not after a wake from standby."
            else "Turn on IvyTV+ and its Home button override, or allow \"Display over other apps\" for Ivy TV in the TV's Settings > Apps > Special app access."
        )
    }
    Spacer(Modifier.height(20.dp))
    SectionTitle("Live TV")
    ToggleRow("Stay at live", stayLive) { onToggleStayLive() }
    Hint(
        if (stayLive) "After a long stall, a reconnect or returning to the app, playback jumps to live."
        else "Playback carries on where it stopped, when the stream allows it."
    )
}

@Composable
private fun PlusSection(
    plus: Boolean, autoFocusFirst: Boolean, overlayAllowed: Boolean, onToggle: (Boolean) -> Unit
) {
    SectionTitle("IvyTV+")
    ToggleRow("TV launcher mode", plus, autoFocus = autoFocusFirst) { onToggle(!plus) }
    val ctx = LocalContext.current
    if (plus) {
        Row2("Home button override: ${if (homeOverrideEnabled(ctx)) "ON" else "OFF"}    ▶", false) {
            runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        Row2("Display over other apps: ${if (overlayAllowed) "allowed" else "not allowed"}    ▶", false) {
            openOverlaySettings(ctx)
        }
        Hint("Lets Ivy TV open itself when the TV starts, without needing the Home button override.")
        Hint(
            "Turn on Ivy TV under Accessibility so the Home button opens it. If it was already on before this " +
                "update, turn it off and on once. Hold Home to visit the TV's own home screen."
        )
        Row2("Open TV home screen", false) { openStockHome(ctx) }
    }
    Spacer(Modifier.height(12.dp))
    Hint(
        if (plus)
            "The navigation has an Apps row with your TV apps and Android Settings."
        else
            "Turn on to add an Apps row with the TV's Android apps and Android Settings, and to open Ivy TV " +
            "when the TV starts. The home button on the remote then offers Ivy TV as the launcher."
    )
}

@Composable
private fun AboutSection(autoFocusFirst: Boolean) {
    val ctx = LocalContext.current
    SectionTitle("About")
    Text(
        "Ivy TV",
        fontSize = TextSize.Title,
        fontWeight = FontWeight.Medium,
        color = Color.White,
        modifier = Modifier.padding(vertical = 4.dp)
    )
    Text(
        "Version ${UpdateChecker.installedVersionName(ctx)}",
        fontSize = TextSize.Label,
        color = Color(0xFFAAAAAA),
        modifier = Modifier.padding(vertical = 4.dp)
    )

    Spacer(Modifier.height(16.dp))

    UpdateControls(autoFocusFirst)

    Spacer(Modifier.height(12.dp))
    Hint("Ivy TV checks for updates only when you ask. Nothing is downloaded in the background.")
}

@Composable
private fun RemoveConfirm(name: String, onCancel: () -> Unit, onRemove: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); armed = true }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(560.dp)
                .background(Surface1, shape = RoundedCornerShape(Corner.Large))
                .padding(32.dp)
        ) {
            Text("Remove playlist?", fontSize = TextSize.Headline, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("Only the playlist link for \"$name\" is removed from the app.", color = Color(0xFFAAAAAA), fontSize = TextSize.Body)
            Spacer(Modifier.height(24.dp))
            Row2("Cancel", false, autoFocus = true) { if (armed) onCancel() }
            Row2("Remove", false) { if (armed) onRemove() }
        }
    }
}
