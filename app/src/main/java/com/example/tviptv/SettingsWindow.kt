package com.example.tviptv

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DECODER_NAMES = listOf("Automatic", "Hardware first", "Software first")
private val SECTIONS = listOf("Playlist", "General", "Advanced")

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = Color(0xFFBDBDBD),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        color = Color(0xFFAAAAAA),
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/** Small right-aligned badge used for toggle rows: [ ON ] / [ OFF ]. */
@Composable
private fun Badge(text: String) {
    Text(
        "[ $text ]",
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium
    )
}

/** Two-column Settings window: sections on the left, the selected section's content on the right. */
@Composable
fun SettingsWindow(
    prefs: SharedPreferences, playlists: List<Playlist>, active: Int, confirm: Int?,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onAskRemove: (Int) -> Unit,
    onCancel: () -> Unit, onConfirm: (Int) -> Unit, onClose: () -> Unit,
    onPlayerSettingsChanged: () -> Unit
) {
    val ctx = LocalContext.current
    val target = confirm?.let { playlists.getOrNull(it) }

    var advanced by remember { mutableStateOf(prefs.getBoolean("adv_features", false)) }
    var eqOn by remember { mutableStateOf(prefs.getBoolean("eq_on", false)) }
    var gains by remember { mutableStateOf(parseGains(prefs.getString("eq_gains2", null))) }
    var decoder by remember { mutableIntStateOf(prefs.getInt("decoder_mode", 0).coerceIn(0, 2)) }
    var delayMs by remember { mutableIntStateOf(prefs.getInt("audio_delay_ms", 0).coerceIn(-500, 500)) }
    var bootOn by remember { mutableStateOf(prefs.getBoolean("start_on_boot", false)) }
    var overlayOk by remember { mutableStateOf(canOverlay(ctx)) }
    var section by remember { mutableStateOf("Playlist") }
    var page by remember { mutableStateOf("main") }
    var returned by remember { mutableStateOf(false) }
    val sectionFocus = remember { FocusRequester() }

    fun save() {
        prefs.edit()
            .putBoolean("adv_features", advanced).putBoolean("eq_on", eqOn)
            .putString("eq_gains2", formatGains(gains))
            .putInt("decoder_mode", decoder).putInt("audio_delay_ms", delayMs)
            .apply()
        AppEqualizer.update(advanced && eqOn, gains)
        val beforeDecoder = AppAdvanced.effectiveDecoder
        AppAdvanced.enabled = advanced
        AppAdvanced.decoderMode = decoder
        AppAdvanced.audioDelayMs = delayMs
        if (AppAdvanced.effectiveDecoder != beforeDecoder) onPlayerSettingsChanged()
    }

    DisposableEffect(ctx) {
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) overlayOk = canOverlay(ctx)
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    BackHandler(enabled = page == "eq") { page = "main"; returned = true }

    // Confirmation overlay: rendered on top of everything, dimming the background.
    if (confirm != null && target != null) {
        Box(Modifier.fillMaxSize().background(Color(0xDD000000))) {
            RemoveConfirm(target.name, onCancel = onCancel, onRemove = { onConfirm(confirm) })
        }
        return
    }

    // Equalizer is a full-width subpage, replacing the two-column layout while open.
    if (page == "eq" && advanced) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
            Text("Equalizer", fontSize = 40.sp, modifier = Modifier.padding(bottom = 24.dp))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                EqualizerView(
                    eqOn, gains,
                    onToggle = { eqOn = !eqOn; save() },
                    onGains = { gains = it; save() },
                    onBack = { page = "main"; returned = true }
                )
            }
        }
        return
    }

    // ── Main two-column layout ──
    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text("Settings", fontSize = 40.sp, modifier = Modifier.padding(bottom = 24.dp))

        Row(Modifier.weight(1f).fillMaxWidth()) {
            // Left: sections
            LazyColumn(
                Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .focusRestorer(sectionFocus)
            ) {
                items(SECTIONS, key = { it }) { s ->
                    Row2(
                        s, s == section, null,
                        autoFocus = !returned && s == section,
                        focusRequester = if (s == section) sectionFocus else null,
                        onClick = { section = s; returned = false }
                    )
                }
            }

            Spacer(Modifier.width(32.dp))

            // Right: selected section's content
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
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
                                } catch (_: Exception) { /* some TVs have no such screen */ }
                            }
                        }
                    )
                    "Advanced" -> AdvancedSection(
                        advanced = advanced,
                        eqOn = eqOn,
                        decoder = decoder,
                        delayMs = delayMs,
                        onToggleAdvanced = {
                            advanced = !advanced
                            if (!advanced) page = "main"
                            save()
                        },
                        onOpenEq = { page = "eq" },
                        onDecoderCycle = { decoder = (decoder + 1) % 3; save() },
                        onDelayStep = { d -> delayMs = (delayMs + d * 10).coerceIn(-500, 500); save() },
                        onDelayReset = { delayMs = 0; save() }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row2("Close", false, null) { onClose() }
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
    Text(name, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    status?.let { Hint(it) }
    Spacer(Modifier.height(12.dp))
    Row2("Refresh playlist now    ▶", false, null, autoFocus = focusFirst) {
        scope.launch {
            status = "Refreshing…"
            status = if (onRefresh()) "Playlist updated" else "Couldn't refresh - using the saved copy"
        }
    }
    Row2("Edit playlist link    ▶", false, null) { onEdit() }
    Row2("Remove this playlist…    ▶", false, null) { onRemove() }
}

@Composable
private fun GeneralSection(
    bootOn: Boolean, overlayOk: Boolean, onToggleBoot: () -> Unit
) {
    SectionTitle("Startup")
    Row2(
        "Start last channel when TV turns on",
        false, null, autoFocus = true
    ) { onToggleBoot() }
    // Right-aligned toggle state
    Text(
        if (bootOn) "[ ON ]" else "[ OFF ]",
        fontSize = 14.sp, color = Color.White,
        modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
    )
    if (bootOn) {
        Hint(
            if (overlayOk) "Ivy TV opens by itself when the TV starts up and plays your last channel. Works after a full start-up, not after a wake from standby."
            else "Allow \"Display over other apps\" for Ivy TV in the TV's Settings > Apps > Special app access. If your TV has no such screen, run: adb shell appops set ${'$'}{ctx.packageName} SYSTEM_ALERT_WINDOW allow"
        )
    }
}

@Composable
private fun AdvancedSection(
    advanced: Boolean, eqOn: Boolean, decoder: Int, delayMs: Int,
    onToggleAdvanced: () -> Unit, onOpenEq: () -> Unit,
    onDecoderCycle: () -> Unit, onDelayStep: (Int) -> Unit, onDelayReset: () -> Unit
) {
    SectionTitle("Advanced")
    Row2(
        "Advanced features    [ ${if (advanced) "ON" else "OFF"} ]",
        false, null, autoFocus = true
    ) { onToggleAdvanced() }
    if (advanced) {
        Spacer(Modifier.height(12.dp))
        Row2(
            "Equalizer (${if (eqOn) "on" else "off"})…    ▶",
            false, null
        ) { onOpenEq() }
        AdjustRow(
            "◀  Audio sync delay: ${if (delayMs > 0) "+$delayMs" else "$delayMs"} ms  ▶",
            onStep = onDelayStep,
            onReset = onDelayReset
        )
        Row2(
            "Video decoder    < ${DECODER_NAMES[decoder]} >",
            false, null
        ) { onDecoderCycle() }
        Spacer(Modifier.height(4.dp))
        Hint(
            "Audio delay: ◀ ▶ changes it in 10 ms steps, OK resets. Positive = sound later, negative = sound earlier. " +
                "Decoder changes apply immediately; software decoding is slower but can fix a black or garbled picture."
        )
    } else {
        Spacer(Modifier.height(4.dp))
        Hint("Turn on Advanced features to access the equalizer, audio sync delay and decoder options.")
    }
}

@Composable
private fun RemoveConfirm(name: String, onCancel: () -> Unit, onRemove: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); armed = true }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(560.dp)
                .background(Color(0xFF1A1A1A), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .padding(32.dp)
        ) {
            Text("Remove playlist?", fontSize = 26.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("Only the playlist link for \"$name\" is removed from the app.", color = Color(0xFFAAAAAA), fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            Row2("Cancel", false, null, autoFocus = true) { if (armed) onCancel() }
            Row2("Remove", false, null) { if (armed) onRemove() }
        }
    }
}
