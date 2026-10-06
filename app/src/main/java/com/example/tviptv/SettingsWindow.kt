package com.example.tviptv

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DECODER_NAMES = listOf("Automatic", "Hardware first", "Software first")

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
}

/** Full-screen settings window shown over the navigation pane. It stays open until the user closes it. */
@Composable
fun SettingsWindow(
    prefs: SharedPreferences, playlists: List<Playlist>, active: Int, confirm: Int?,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onAskRemove: (Int) -> Unit,
    onCancel: () -> Unit, onConfirm: (Int) -> Unit, onClose: () -> Unit, onPlayerSettingsChanged: () -> Unit
) {
    val ctx = LocalContext.current
    val target = confirm?.let { playlists.getOrNull(it) }
    var advanced by remember { mutableStateOf(prefs.getBoolean("adv_features", false)) }
    var eqOn by remember { mutableStateOf(prefs.getBoolean("eq_on", false)) }
    var gains by remember { mutableStateOf(parseGains(prefs.getString("eq_gains2", null))) }
    var decoder by remember { mutableIntStateOf(prefs.getInt("decoder_mode", 0).coerceIn(0, 2)) }
    var delayMs by remember { mutableIntStateOf(prefs.getInt("audio_delay_ms", 0).coerceIn(-500, 500)) }
    var diskCache by remember { mutableStateOf(prefs.getBoolean("disk_cache", false)) }
    var bootOn by remember { mutableStateOf(prefs.getBoolean("start_on_boot", false)) }
    var overlayOk by remember { mutableStateOf(canOverlay(ctx)) }
    var page by remember { mutableStateOf("main") }
    var returned by remember { mutableStateOf(false) }

    fun save() {
        prefs.edit()
            .putBoolean("adv_features", advanced).putBoolean("eq_on", eqOn)
            .putString("eq_gains2", formatGains(gains))
            .putInt("decoder_mode", decoder).putInt("audio_delay_ms", delayMs).putBoolean("disk_cache", diskCache)
            .apply()
        AppEqualizer.update(advanced && eqOn, gains)   // the equalizer only works while Advanced features is on
        val beforeDecoder = AppAdvanced.effectiveDecoder
        val beforeCache = AppAdvanced.effectiveCache
        AppAdvanced.enabled = advanced
        AppAdvanced.decoderMode = decoder
        AppAdvanced.audioDelayMs = delayMs
        AppAdvanced.diskCache = diskCache
        // decoder and cache choices need a fresh player
        if (AppAdvanced.effectiveDecoder != beforeDecoder || AppAdvanced.effectiveCache != beforeCache) {
            onPlayerSettingsChanged()
        }
    }

    DisposableEffect(ctx) {   // re-check the permission when the user comes back from the system screen
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) overlayOk = canOverlay(ctx) }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    BackHandler(enabled = page == "eq") { page = "main"; returned = true }

    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 96.dp, vertical = 40.dp)) {
        Text("Settings", fontSize = 32.sp)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState())) {
            if (confirm != null && target != null) {
                RemoveQuestion(target.name, onCancel = onCancel, onRemove = { onConfirm(confirm) })
            } else if (page == "eq" && advanced) {
                EqualizerView(
                    eqOn, gains,
                    onToggle = { eqOn = !eqOn; save() },
                    onGains = { gains = it; save() },
                    onBack = { page = "main"; returned = true }
                )
            } else {
                PlaylistSection(playlists.getOrNull(active)?.name ?: "", !returned, onRefresh, onEdit) { onAskRemove(active) }

                Spacer(Modifier.height(16.dp))
                SectionTitle("General")
                Row2("Start last channel when TV turns on: ${if (bootOn) "ON" else "OFF"}", false, null) {
                    bootOn = !bootOn
                    prefs.edit().putBoolean("start_on_boot", bootOn).apply()
                    if (bootOn && !overlayOk) {
                        try {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                        } catch (_: Exception) {
                            // some TVs have no such screen: the hint below explains the alternative
                        }
                    }
                }
                if (bootOn) {
                    Hint(
                        if (overlayOk) "Ivy TV opens by itself when the TV starts up and plays your last channel. Works after a full start-up, not after a wake from standby."
                        else "Allow \"Display over other apps\" for Ivy TV in the TV's Settings > Apps > Special app access. If your TV has no such screen, run: adb shell appops set com.example.tviptv SYSTEM_ALERT_WINDOW allow"
                    )
                }

                Spacer(Modifier.height(16.dp))
                SectionTitle("Advanced")
                Row2("Advanced features: ${if (advanced) "ON" else "OFF"}", false, null) {
                    advanced = !advanced
                    if (!advanced) page = "main"
                    save()
                }
                if (advanced) {
                    Row2("Equalizer (${if (eqOn) "on" else "off"})…", false, null, autoFocus = returned) { page = "eq" }
                    AdjustRow(
                        "◀  Audio sync delay: ${if (delayMs > 0) "+$delayMs" else "$delayMs"} ms  ▶",
                        onStep = { d -> delayMs = (delayMs + d * 10).coerceIn(-500, 500); save() },
                        onReset = { delayMs = 0; save() }
                    )
                    Row2("Video decoder: ${DECODER_NAMES[decoder]}", false, null) { decoder = (decoder + 1) % 3; save() }
                    Row2("Stream disk cache: ${if (diskCache) "ON" else "OFF"}", false, null) { diskCache = !diskCache; save() }
                    Hint(
                        "Audio delay: ◀ ▶ changes it in 10 ms steps, OK resets. Positive = sound later, negative = sound earlier. " +
                            "Decoder and cache changes apply at once; software decoding is slower but can fix a black or garbled picture. " +
                            "The disk cache keeps up to 256 MB of stream data on the TV: useful for HLS/DASH, but plain live TS streams are written to disk non-stop, so leave it off for those."
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row2("Close", false, null) { onClose() }
            }
        }
    }
}

/** "Remove this playlist?" Cancel is focused by default, and both buttons ignore the first 0.6 s. */
@Composable
private fun RemoveQuestion(name: String, onCancel: () -> Unit, onRemove: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); armed = true }   // ignores the OK press still being held from a long-press
    Text("Remove \"$name\"?", fontSize = 20.sp, modifier = Modifier.padding(12.dp))
    Hint("Only this playlist link is removed from the app.")
    Spacer(Modifier.height(12.dp))
    Row2("Cancel", false, null, autoFocus = true) { if (armed) onCancel() }
    Row2("Remove", false, null) { if (armed) onRemove() }
}

@Composable
private fun PlaylistSection(
    name: String, focusFirst: Boolean,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onRemove: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    SectionTitle("Playlist")
    Text(name, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 12.dp))
    status?.let { Hint(it) }
    Spacer(Modifier.height(8.dp))
    Row2("Refresh playlist now", false, null, autoFocus = focusFirst) {
        scope.launch {
            status = "Refreshing…"
            status = if (onRefresh()) "Playlist updated" else "Couldn't refresh - using the saved copy"
        }
    }
    Row2("Edit playlist link", false, null) { onEdit() }
    Row2("Remove this playlist…", false, null) { onRemove() }
}
