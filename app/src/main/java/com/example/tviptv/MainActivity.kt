package com.example.tviptv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.Coil
import coil.ImageLoader
import coil3.compose.AsyncImage
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Channel(val name: String, val url: String, val group: String, val logo: String?)
data class Playlist(val name: String, val url: String)

/** Requests focus as soon as the target is attached: retries once per frame instead of waiting a fixed time. */
suspend fun FocusRequester.requestWhenReady(tries: Int = 20) {
repeat(tries) {
if (runCatching { requestFocus() }.isSuccess) return
withFrameNanos { }
}
}

object M3u {
private val attr = Regex("""([\w-]+)="([^"]*)"""")
fun parse(text: String): List<Channel> {
val out = mutableListOf<Channel>()
var meta: String? = null
for (raw in text.lineSequence()) {
val l = raw.trim()
if (l.startsWith("#EXTINF")) meta = l
else if (l.isNotEmpty() && !l.startsWith("#") && meta != null) {
val a = attr.findAll(meta).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
out += Channel(meta.substringAfterLast(",").trim().ifEmpty { "Channel" }, l,
a["group-title"]?.ifBlank { null } ?: "Other", a["tvg-logo"]?.ifBlank { null })
meta = null
}
}
return out.distinctBy { it.url }
}
}

fun filterChannels(g: String, channels: List<Channel>, favs: Set<String>, recent: List<String>, q: String): List<Channel> = when (g) {
"All" -> channels
"Favorites" -> channels.filter { it.url in favs }
"Recent" -> {
val byUrl = channels.associateBy { it.url }
recent.mapNotNull { byUrl[it] }
}
"Search" -> if (q.isBlank()) emptyList() else channels.filter { it.name.contains(q, true) }
else -> channels.filter { it.group == g }
}

fun loadPlaylists(p: SharedPreferences): List<Playlist> {
val raw = p.getString("playlists", "") ?: ""
val list = raw.lines().filter { it.contains("\t") }
.map { Playlist(it.substringBefore("\t"), it.substringAfter("\t")) }
if (list.isNotEmpty()) return list
val old = p.getString("url", "") ?: ""
return if (old.isNotBlank()) listOf(Playlist("Playlist 1", old)) else emptyList()
}

fun savePlaylists(p: SharedPreferences, l: List<Playlist>) {
p.edit().putString("playlists", l.joinToString("\n") {
it.name.replace(Regex("[\t\n]"), " ") + "\t" + it.url.trim()
}).remove("url").apply()
}

private const val SIX_HOURS = 6L * 60 * 60 * 1000

/** Uses the saved copy while it is under 6 hours old; otherwise downloads again (falls back to the saved copy offline). */
suspend fun loadChannels(ctx: Context, prefs: SharedPreferences, url: String, force: Boolean): List<Channel> =
withContext(Dispatchers.IO) {
val file = File(ctx.filesDir, "pl_${url.hashCode()}.m3u")
val key = "fetched_${url.hashCode()}"
val fresh = file.exists() && System.currentTimeMillis() - prefs.getLong(key, 0L) < SIX_HOURS
if (!force && fresh) M3u.parse(file.readText())
else try {
val text = URL(url).readText()
val list = M3u.parse(text)
if (list.isNotEmpty()) { file.writeText(text); prefs.edit().putLong(key, System.currentTimeMillis()).apply() }
list
} catch (e: Exception) {
if (file.exists()) M3u.parse(file.readText()) else throw e
}
}

/** Tuned for live IPTV: starts playback after ~1s of data (default 2.5s) and follows http<->https redirects. */
fun buildPlayer(ctx: Context): ExoPlayer {
val http = DefaultHttpDataSource.Factory()
.setAllowCrossProtocolRedirects(true)
.setConnectTimeoutMs(8000)
.setReadTimeoutMs(8000)
val load = DefaultLoadControl.Builder()
.setBufferDurationsMs(10_000, 30_000, 1_000, 2_000)
.build()
return ExoPlayer.Builder(ctx)
.setLoadControl(load)
.setRenderersFactory(EqRenderersFactory(ctx).setEnableDecoderFallback(true))
.setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
.build()
}

/** One shared loader: 15% RAM cache + 64 MB disk cache, and cached even when the logo host sends no-cache headers. */
fun buildImageLoader(ctx: Context): ImageLoader = ImageLoader.Builder(ctx)
.crossfade(false)
.respectCacheHeaders(false)
.memoryCache { MemoryCache.Builder(ctx).maxSizePercent(0.15).build() }
.diskCache { DiskCache.Builder().directory(ctx.cacheDir.resolve("logos")).maxSizeBytes(64L * 1024 * 1024).build() }
.build()

class MainActivity : ComponentActivity() {
private var deepLink by mutableStateOf<String?>(null)
private fun read(i: android.content.Intent?) {
val d = i?.data
deepLink = if (d?.host == "play") d.getQueryParameter("u") else null
}
@OptIn(ExperimentalFoundationApi::class)
override fun onCreate(savedInstanceState: Bundle?) {
super.onCreate(savedInstanceState)
read(intent)
Coil.setImageLoader(buildImageLoader(this))
AppEqualizer.load(getSharedPreferences("iptv", Context.MODE_PRIVATE))
AppAdvanced.load(getSharedPreferences("iptv", Context.MODE_PRIVATE))
setContent {
MaterialTheme(colorScheme = darkColorScheme(
primary = Color(0xFFBDBDBD), onPrimary = Color.Black, secondary = Color(0xFF9E9E9E), onSecondary = Color.Black,
background = Color.Black, onBackground = Color.White, surface = Color.Black, onSurface = Color.White,
surfaceVariant = Color(0xFF1C1C1C), onSurfaceVariant = Color.Gray, outline = Color.Gray,
error = Color(0xFFBDBDBD), onError = Color.Black)) {
CompositionLocalProvider(LocalBringIntoViewSpec provides QuickScroll) {
Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) { App(deepLink) }
}
}
}
}
override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); read(intent) }
}

@Composable
fun App(deepLink: String? = null) {
val ctx = LocalContext.current
val prefs = remember { ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE) }
var playlists by remember { mutableStateOf(loadPlaylists(prefs)) }
var active by remember { mutableIntStateOf(prefs.getInt("active", 0).coerceIn(0, maxOf(0, playlists.lastIndex))) }
var adding by remember { mutableStateOf(false) }
var editIndex by remember { mutableStateOf<Int?>(null) }
var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
var error by remember { mutableStateOf<String?>(null) }
var loading by remember { mutableStateOf(false) }
var reload by remember { mutableIntStateOf(0) }
val cache = remember { mutableMapOf<String, List<Channel>>() }
val activePl = playlists.getOrNull(active)

fun commit(list: List<Playlist>, newActive: Int) {
savePlaylists(prefs, list)
playlists = list
active = newActive.coerceIn(0, maxOf(0, list.lastIndex))
prefs.edit().putInt("active", active).apply()
}
fun remove(i: Int) {
val l = playlists.toMutableList().also { it.removeAt(i) }
commit(l, if (active > i) active - 1 else if (active == i) 0 else active)
}

// Save an edited playlist. If the link changed, resume info moves with it and the old downloaded copy is dropped.
fun editPlaylist(i: Int, newName: String, newUrl: String) {
val old = playlists.getOrNull(i) ?: return
if (newUrl != old.url && playlists.count { it.url == old.url } == 1) {
val oh = old.url.hashCode(); val nh = newUrl.hashCode()
val e = prefs.edit()
prefs.getString("lasturl_$oh", null)?.let { e.putString("lasturl_$nh", it) }
prefs.getString("ctx_$oh", null)?.let { e.putString("ctx_$nh", it) }
e.remove("lasturl_$oh").remove("ctx_$oh").remove("fetched_$oh").apply()
File(ctx.filesDir, "pl_$oh.m3u").delete()
cache.remove(old.url)
}
commit(playlists.toMutableList().also { it[i] = Playlist(newName.ifBlank { old.name }, newUrl) }, active)
}

// Manual refresh from Settings: swaps the list in without interrupting playback. True only if a fresh copy was downloaded.
suspend fun refreshActive(): Boolean {
val url = activePl?.url ?: return false
val key = "fetched_${url.hashCode()}"
val before = prefs.getLong(key, 0L)
val list = runCatching { loadChannels(ctx, prefs, url, force = true) }.getOrNull() ?: return false
val ok = list.isNotEmpty() && prefs.getLong(key, 0L) > before
if (ok) { cache[url] = list; if (list != channels) channels = list }
return ok
}

LaunchedEffect(activePl?.url, reload) {
val url = activePl?.url ?: run { channels = emptyList(); return@LaunchedEffect }
error = null
cache[url]?.let { channels = it; return@LaunchedEffect }
loading = true; channels = emptyList()
try {
val list = loadChannels(ctx, prefs, url, force = reload > 0)
if (list.isEmpty()) error = "No channels found in playlist" else { cache[url] = list; channels = list }
} catch (e: Exception) { error = e.message ?: "Could not load playlist" }
loading = false
}

// While the app stays open: re-download the active playlist once it is 6 hours old.
LaunchedEffect(activePl?.url) {
val url = activePl?.url ?: return@LaunchedEffect
while (true) {
delay(5 * 60 * 1000L)
if (System.currentTimeMillis() - prefs.getLong("fetched_${url.hashCode()}", 0L) >= SIX_HOURS) {
runCatching { loadChannels(ctx, prefs, url, force = true) }.getOrNull()
?.takeIf { it.isNotEmpty() }?.let { cache[url] = it; if (it != channels) channels = it }
}
}
}

when {
editIndex != null && playlists.getOrNull(editIndex!!) != null -> {
val i = editIndex!!
val p = playlists[i]
AddPlaylistScreen(canCancel = true, onCancel = { editIndex = null },
title = "Edit playlist", initialName = p.name, initialUrl = p.url, actionLabel = "Save") { name, url ->
editPlaylist(i, name, url); editIndex = null
}
}
adding || playlists.isEmpty() -> AddPlaylistScreen(canCancel = playlists.isNotEmpty(), onCancel = { adding = false }) { name, url ->
commit(playlists + Playlist(name.ifBlank { "Playlist ${playlists.size + 1}" }, url), playlists.size)
adding = false
}
channels.isEmpty() -> StatusScreen(loading, error, { reload++ }, { adding = true }, { editIndex = active }, { remove(active) })
else -> key(activePl!!.url) {
PlayerScreen(channels, prefs, active, playlists, deepLink,
onSelectPlaylist = { i -> commit(playlists, i) },
onAddPlaylist = { adding = true },
onRemovePlaylist = { i -> remove(i) },
onEditPlaylist = { i -> editIndex = i },
onRefresh = { refreshActive() })
}
}
}

@Composable
fun AddPlaylistScreen(
    canCancel: Boolean, onCancel: () -> Unit,
    title: String = "Add playlist", initialName: String = "", initialUrl: String = "", actionLabel: String = "Add",
    onAdd: (String, String) -> Unit
) {
var name by remember { mutableStateOf(initialName) }
var url by remember { mutableStateOf(initialUrl) }
BackHandler(enabled = canCancel) { onCancel() }
Column(Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
Text(title, fontSize = 32.sp)
Spacer(Modifier.height(24.dp))
OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true,
modifier = Modifier.fillMaxWidth(0.7f))
Spacer(Modifier.height(12.dp))
OutlinedTextField(url, { url = it }, label = { Text("M3U playlist URL") }, singleLine = true,
modifier = Modifier.fillMaxWidth(0.7f))
Spacer(Modifier.height(16.dp))
Column(Modifier.width(320.dp)) {
Row2(actionLabel, false, null) { if (url.isNotBlank()) onAdd(name.trim(), url.trim()) }
if (canCancel) Row2("Cancel", false, null) { onCancel() }
}
}
}

@Composable
fun StatusScreen(loading: Boolean, error: String?, onRetry: () -> Unit, onAdd: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
Column(Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
if (loading) Text("Loading playlist…", fontSize = 24.sp)
else {
Text(error ?: "Nothing to show", fontSize = 20.sp)
Spacer(Modifier.height(24.dp))
Column(Modifier.width(320.dp)) {
Row2("Retry", false, null) { onRetry() }
Row2("Add playlist", false, null) { onAdd() }
Row2("Edit playlist link", false, null) { onEdit() }
Row2("Remove this playlist", false, null) { onRemove() }
}
}
}
}

/** Clock for the pane: 12-hour, no seconds, no AM/PM. Wakes once per minute. */
@Composable
fun ClockText(modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val fmt = remember { SimpleDateFormat("h:mm", Locale.getDefault()) }
    Text(fmt.format(Date(now)), fontSize = 22.sp, modifier = modifier)
}

/** One row you adjust with Left/Right (OK resets it). */
@Composable
fun AdjustRow(label: String, onStep: (Int) -> Unit, onReset: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)
        .drawBehind { if (focused) drawRoundRect(FocusBg, cornerRadius = CornerRadius(8.dp.toPx())) }
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { onStep(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { onStep(1); true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (e.nativeKeyEvent.repeatCount == 0) onReset(); true }
                else -> false
            }
        }
        .focusable().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, maxLines = 1, color = Color.White)
    }
}

/** Full-screen settings window shown over the navigation pane. It stays open until the user closes it. */
@Composable
fun SettingsWindow(
    prefs: SharedPreferences, playlists: List<Playlist>, active: Int, confirm: Int?,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onAskRemove: (Int) -> Unit,
    onCancel: () -> Unit, onConfirm: (Int) -> Unit, onClose: () -> Unit, onDecoderChanged: () -> Unit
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
    var page by remember { mutableStateOf("main") }
    var returned by remember { mutableStateOf(false) }
    fun save() {
        prefs.edit().putBoolean("adv_features", advanced).putBoolean("eq_on", eqOn)
            .putString("eq_gains2", formatGains(gains)).putInt("decoder_mode", decoder).putInt("audio_delay_ms", delayMs).apply()
        AppEqualizer.update(advanced && eqOn, gains)   // the equalizer only works while Advanced features is on
        val before = AppAdvanced.effectiveDecoder
        AppAdvanced.enabled = advanced; AppAdvanced.decoderMode = decoder; AppAdvanced.audioDelayMs = delayMs
        if (AppAdvanced.effectiveDecoder != before) onDecoderChanged()   // the player is rebuilt so the new decoder choice is used
    }
    DisposableEffect(ctx) {   // re-check the permission when the user comes back from the system screen
        val lc = (ctx as? ComponentActivity)?.lifecycle
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) overlayOk = canOverlay(ctx) }
        lc?.addObserver(obs)
        onDispose { lc?.removeObserver(obs) }
    }
    BackHandler(enabled = page == "eq") { page = "main"; returned = true }

    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 96.dp, vertical = 40.dp)) {
        Text("Settings", fontSize = 32.sp)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState())) {
            if (confirm != null && target != null) {
                var armed by remember(confirm) { mutableStateOf(false) }
                LaunchedEffect(confirm) { delay(600); armed = true }   // ignores the OK press still being held from the long-press
                Text("Remove \"${target.name}\"?", fontSize = 20.sp, modifier = Modifier.padding(12.dp))
                Text("Only this playlist link is removed from the app.", color = Color.Gray, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp))
                Spacer(Modifier.height(12.dp))
                Row2("Cancel", false, null, autoFocus = true) { if (armed) onCancel() }
                Row2("Remove", false, null) { if (armed) onConfirm(confirm) }
            } else if (page == "eq" && advanced) {
                EqualizerView(eqOn, gains,
                    onToggle = { eqOn = !eqOn; save() },
                    onGains = { gains = it; save() },
                    onBack = { page = "main"; returned = true })
            } else {
                val scope = rememberCoroutineScope()
                var status by remember { mutableStateOf<String?>(null) }
                Text("Playlist", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                Text(playlists.getOrNull(active)?.name ?: "", fontSize = 20.sp, modifier = Modifier.padding(horizontal = 12.dp))
                status?.let { Text(it, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
                Spacer(Modifier.height(8.dp))
                Row2("Refresh playlist now", false, null, autoFocus = !returned) {
                    scope.launch {
                        status = "Refreshing…"
                        status = if (onRefresh()) "Playlist updated" else "Couldn't refresh - using the saved copy"
                    }
                }
                Row2("Edit playlist link", false, null) { onEdit() }
                Row2("Remove this playlist…", false, null) { onAskRemove(active) }

                Spacer(Modifier.height(16.dp))
                Text("General", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                Row2("Start last channel when TV turns on: ${if (bootOn) "ON" else "OFF"}", false, null) {
                    bootOn = !bootOn
                    prefs.edit().putBoolean("start_on_boot", bootOn).apply()
                    if (bootOn && !overlayOk) {
                        try {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                        } catch (_: Exception) { /* some TVs have no such screen: the hint below explains the alternative */ }
                    }
                }
                if (bootOn) Text(
                    if (overlayOk) "Ivy TV opens by itself when the TV starts up and plays your last channel. Works after a full start-up, not after a wake from standby."
                    else "Allow \"Display over other apps\" for Ivy TV in the TV's Settings > Apps > Special app access. If your TV has no such screen, run: adb shell appops set com.example.tviptv SYSTEM_ALERT_WINDOW allow",
                    color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )

                Spacer(Modifier.height(16.dp))
                Text("Advanced", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                Row2("Advanced features: ${if (advanced) "ON" else "OFF"}", false, null) {
                    advanced = !advanced; if (!advanced) page = "main"; save()
                }
                if (advanced) {
                    Row2("Equalizer (${if (eqOn) "on" else "off"})…", false, null, autoFocus = returned) { page = "eq" }
                    AdjustRow("◀  Audio sync delay: ${if (delayMs > 0) "+$delayMs" else "$delayMs"} ms  ▶",
                        onStep = { d -> delayMs = (delayMs + d * 10).coerceIn(-500, 500); save() },
                        onReset = { delayMs = 0; save() })
                    Row2("Video decoder: ${listOf("Automatic", "Hardware first", "Software first")[decoder]}", false, null) {
                        decoder = (decoder + 1) % 3; save()
                    }
                    Text("Audio delay: ◀ ▶ changes it in 10 ms steps, OK resets. Positive = sound later, negative = sound earlier. " +
                        "Decoder changes apply at once; software decoding is slower but can fix a black or garbled picture.",
                        color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                }
                Spacer(Modifier.height(16.dp))
                Row2("Close", false, null) { onClose() }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(
channels: List<Channel>, prefs: SharedPreferences, plIndex: Int, playlists: List<Playlist>, deepLink: String?,
onSelectPlaylist: (Int) -> Unit, onAddPlaylist: () -> Unit, onRemovePlaylist: (Int) -> Unit, onEditPlaylist: (Int) -> Unit,
    onRefresh: suspend () -> Boolean
) {
val ctx = LocalContext.current
var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet()) }
var recent by remember { mutableStateOf(prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }) }
var query by remember { mutableStateOf("") }
var confirmRemove by remember { mutableStateOf<Int?>(null) }
var settingsOpen by remember { mutableStateOf(false) }
var settingsReturn by remember { mutableStateOf(false) }
var confirmFromList by remember { mutableStateOf(false) }
var playerEpoch by remember { mutableIntStateOf(0) }   // bumped when the decoder choice changes, so a new player is built
    val pk = remember { (playlists.getOrNull(plIndex)?.url ?: "").hashCode() }   // saved state follows the playlist, not its position
    val groupNames = remember(channels) { (listOf("Search", "Recent", "Favorites", "All") + channels.map { it.group }).distinct() }

    fun listFor(g: String) = filterChannels(g, channels, favs, recent, query)

    val savedCtx = remember(groupNames) { (prefs.getString("ctx_$pk", null) ?: prefs.getString("ctx_$plIndex", null) ?: "All").let { if (it in groupNames) it else "All" } }
var playingGroup by remember { mutableStateOf(savedCtx) }   // list the playing channel was picked from
var group by remember { mutableStateOf(savedCtx) }          // list currently shown in the pane
var queue by remember { mutableStateOf(listFor(savedCtx)) } // channels that Up/Down cycles through
var panel by remember { mutableStateOf(!prefs.contains("lasturl_$pk") && !prefs.contains("lasturl_$plIndex") && !prefs.contains("last_$plIndex")) }
var playingUrl by remember {
mutableStateOf(prefs.getString("lasturl_$pk", null) ?: prefs.getString("lasturl_$plIndex", null)
?: channels.getOrNull(prefs.getInt("last_$plIndex", 0))?.url ?: channels[0].url)
}
var banner by remember { mutableStateOf(false) }
var previewUrl by remember { mutableStateOf<String?>(null) }
var ping by remember { mutableIntStateOf(0) }
val activity = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
val root = remember { FocusRequester() }
var focusPending by remember { mutableStateOf(false) }
val listState = rememberLazyListState()

// Filtering runs off the UI thread; search is debounced so typing / D-pad never waits on it.
val firstList = remember { listFor(group) }                // evaluated once, not on every recomposition
    val favKey = if (group == "Favorites") favs else null      // re-filter only when this list's inputs change
val recentKey = if (group == "Recent") recent else null
val queryKey = if (group == "Search") query else null
val visible by produceState(firstList, group, favKey, recentKey, queryKey, channels) {
val g = group; val f = favs; val r = recent; val q = query
if (g == "Search") delay(150)
        value = withContext(Dispatchers.Default) { filterChannels(g, channels, f, r, q) }
}
    val current = remember(playingUrl, channels) { channels.firstOrNull { it.url == playingUrl } ?: channels[0] }

val player = remember(playerEpoch) { buildPlayer(ctx) }
val retries = remember { intArrayOf(0) }
DisposableEffect(player) { onDispose { player.release() } }
DisposableEffect(player) {   // a dropped stream (or no network yet right after start-up) is retried every 3 s for a minute
val handler = Handler(Looper.getMainLooper())
val l = object : Player.Listener {
override fun onPlayerError(error: PlaybackException) {
if (retries[0] < 20) { retries[0]++; handler.postDelayed({ player.prepare(); player.play() }, 3000) }
}
override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) retries[0] = 0 }
}
player.addListener(l)
onDispose { handler.removeCallbacksAndMessages(null); player.removeListener(l) }
}
DisposableEffect(ctx, player) {   // stop streaming (data + battery) when the user presses Home; jump to live on return
val lc = (ctx as? ComponentActivity)?.lifecycle
val obs = LifecycleEventObserver { _, e ->
if (e == Lifecycle.Event.ON_STOP) player.pause()
else if (e == Lifecycle.Event.ON_START) { player.seekToDefaultPosition(); player.play() }
}
lc?.addObserver(obs)
onDispose { lc?.removeObserver(obs) }
}
val lastSwitch = remember { longArrayOf(0L) }
LaunchedEffect(current.url, player) {
retries[0] = 0
val now = SystemClock.elapsedRealtime()
val rapid = now - lastSwitch[0] < 400
lastSwitch[0] = now
if (rapid) delay(200)   // holding Up/Down: skip the channels you pass over
player.setMediaItem(MediaItem.fromUri(current.url)); player.prepare(); player.play()
recent = (listOf(current.url) + recent.filter { it != current.url }).take(30)
prefs.edit().putString("lasturl_$pk", current.url).putString("recent", recent.joinToString("\n")).apply()
}
LaunchedEffect(current.url, ping) { banner = true; delay(3500); banner = false; delay(300); previewUrl = null }
LaunchedEffect(current.url, panel) { previewUrl = null }
LaunchedEffect(deepLink) {
        deepLink?.let { u -> channels.indexOfFirst { it.url == u }.takeIf { it >= 0 }?.let {
playingUrl = u; queue = channels; playingGroup = "All"; group = "All"; panel = false
} }
}
    val lastSynced = remember { arrayOfNulls<List<String>>(2) }
    LaunchedEffect(favs, recent) {
        delay(6000)   // debounce: while zapping this restarts, so the home rows are written once you settle
withContext(Dispatchers.IO) {
            val favList = channels.filter { it.url in favs }.take(20)
            val byUrl = channels.associateBy { it.url }
            val recentList = recent.mapNotNull { byUrl[it] }.take(20)
            val fk = favList.map { it.url }; val rk = recentList.map { it.url }
            if (fk != lastSynced[0]) { HomeChannels.sync(ctx, "fav", "My Favorites", favList); lastSynced[0] = fk }
            if (rk != lastSynced[1]) { HomeChannels.sync(ctx, "recent", "Recently Watched", recentList); lastSynced[1] = rk }
}
}

// Pane auto-closes after 5s without any key press / typing.
// Key presses / typing send a signal (no recomposition); each signal restarts the 5s countdown.
LaunchedEffect(query) { activity.tryEmit(Unit) }
LaunchedEffect(settingsOpen) { activity.tryEmit(Unit) }   // restart the countdown when the settings window opens or closes
LaunchedEffect(panel) {
if (panel) activity.onStart { emit(Unit) }.collectLatest { delay(3500L); if (!settingsOpen) panel = false }   // never closes while the settings window is open
}
// If the user browsed another list, keep that selection 5s after the pane is gone, then snap back.
LaunchedEffect(panel, group, playingGroup) {
if (!panel && group != playingGroup) { delay(5000); group = playingGroup }
}
LaunchedEffect(group) { listState.scrollToItem(0) }
LaunchedEffect(panel) {
if (panel) {
focusPending = true
val i = visible.indexOfFirst { it.url == current.url }
if (i >= 0) listState.scrollToItem(i)   // the row then focuses itself when it is composed
} else root.requestWhenReady()
}
BackHandler(enabled = panel) { panel = false }
BackHandler(enabled = settingsOpen) { settingsOpen = false; settingsReturn = true }
BackHandler(enabled = confirmRemove != null) {   // registered last = handled first
confirmRemove = null
if (confirmFromList) { confirmFromList = false; settingsOpen = false; settingsReturn = true }
}
LaunchedEffect(panel) { if (!panel) { settingsOpen = false; confirmRemove = null } }

val focusOnChannel = remember(visible, current.url) { visible.any { it.url == current.url } }

fun zap(d: Int) {
val q = if (queue.any { it.url == current.url }) queue else channels
val i = q.indexOfFirst { it.url == current.url }
val n = q[(i + d + q.size) % q.size]
playingUrl = n.url
}
fun browse(d: Int) {
val q = if (queue.any { it.url == current.url }) queue else channels
val base = q.indexOfFirst { it.url == previewUrl }.takeIf { it >= 0 } ?: q.indexOfFirst { it.url == current.url }
previewUrl = q[(base + d + q.size) % q.size].url
}
fun switchBy(d: Int) {
browse(d)
previewUrl?.let { playingUrl = it }
previewUrl = null
}
fun fav(url: String) { toggleFav(prefs, url, favs) { favs = it } }

// The video layer never changes: constant parent, constant modifiers, never re-parented.
// Key handling and all overlays are separate siblings above it.
Box(Modifier.fillMaxSize()) {   // Surface above is already black: no extra full-screen layer
VideoSurface(player)

if (!panel) Box(Modifier.fillMaxSize().focusRequester(root).focusable()
.onKeyEvent { e ->
if (e.type != KeyEventType.KeyDown || panel) return@onKeyEvent false
when (e.nativeKeyEvent.keyCode) {
KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
if (e.nativeKeyEvent.repeatCount == 0) {
val target = previewUrl
if (banner && target != null && target != current.url) { playingUrl = target; previewUrl = null }
else if (banner) panel = true
else ping++
}
true
}
KeyEvent.KEYCODE_DPAD_LEFT -> { if (banner) switchBy(-1); ping++; true }
KeyEvent.KEYCODE_DPAD_RIGHT -> { if (banner) switchBy(1); ping++; true }
KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); true }
KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); true }
KeyEvent.KEYCODE_DPAD_UP -> { if (banner) browse(-1); ping++; true }
KeyEvent.KEYCODE_DPAD_DOWN -> { if (banner) browse(1); ping++; true }
KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_BOOKMARK -> { fav(current.url); ping++; true }
else -> false
}
})

AnimatedVisibility(
visible = banner && !panel,
modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
enter = fadeIn(tween(150)),
exit = fadeOut(tween(150))
) {
            val shown = channels.firstOrNull { it.url == previewUrl } ?: current
val previewing = shown.url != current.url
val q = if (queue.any { it.url == current.url }) queue else channels
val num = q.indexOfFirst { it.url == shown.url } + 1
Row(Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(24.dp),
verticalAlignment = Alignment.CenterVertically) {
Text("$num", fontSize = 28.sp, modifier = Modifier.padding(end = 20.dp))
Text(shown.name, fontSize = 24.sp, modifier = Modifier.weight(1f))
Text(if (previewing) "OK to watch" else playingGroup, fontSize = 14.sp, color = Color.Gray,
modifier = Modifier.padding(end = 16.dp))
if (shown.url in favs) Text("★", fontSize = 28.sp, color = Color.White)
}
}

AnimatedVisibility(visible = panel,
enter = fadeIn(tween(150)),
exit = fadeOut(tween(150))) {
Row(Modifier.fillMaxSize().background(Color.Black)
.focusProperties { canFocus = !settingsOpen }   // focus stays inside the settings window while it is open
.onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) activity.tryEmit(Unit); false }
.onFocusChanged { if (it.hasFocus) { focusPending = false; settingsReturn = false } }) {
// Playlists + Settings
LazyColumn(Modifier.width(170.dp).fillMaxHeight().padding(12.dp).focusRestorer()) {
itemsIndexed(playlists, key = { i, _ -> i }) { i, p ->
Row2(p.name, i == plIndex, null,
onLong = { confirmRemove = i; confirmFromList = true; settingsOpen = true }) { if (i != plIndex) onSelectPlaylist(i) }
}
item { Row2("+ Add playlist", false, null) { onAddPlaylist() } }
item { Spacer(Modifier.height(8.dp)) }
item { Row2("Settings", false, null, autoFocus = settingsReturn) { settingsOpen = true } }
}
// Lists
LazyColumn(Modifier.width(200.dp).fillMaxHeight().padding(12.dp).focusRestorer()) {
items(groupNames, key = { it }) { g ->
Row2(if (g == "Favorites") "★ Favorites (${favs.size})" else g, g == group, null,
autoFocus = focusPending && !focusOnChannel && g == group) { group = g }
}
}
// Channels
Column(Modifier.width(360.dp).fillMaxHeight().padding(12.dp)) {
if (group == "Search") OutlinedTextField(query, { query = it }, singleLine = true,
label = { Text("Search channels") }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
if (visible.isEmpty()) Text(
when (group) { "Favorites" -> "No favorites yet. Long-press OK on a channel to add one."
"Recent" -> "Nothing watched yet."
"Search" -> if (query.isBlank()) "Type to search." else "No matches."
else -> "Empty" }, color = Color.Gray, modifier = Modifier.padding(12.dp))
LazyColumn(state = listState) {
items(visible, key = { it.url }) { ch ->
Row2((if (ch.url in favs) "★ " else "") + ch.name, ch.url == current.url, ch.logo,
onLong = { fav(ch.url) },
autoFocus = focusPending && focusOnChannel && ch.url == current.url) {
playingUrl = ch.url
queue = visible; playingGroup = group
prefs.edit().putString("ctx_$pk", if (group == "Search") "All" else group).apply()
panel = false
}
}
}
}
// Info
Box(Modifier.weight(1f).fillMaxHeight().padding(24.dp)) {
ClockText(Modifier.align(Alignment.TopEnd))
Column(Modifier.padding(top = 44.dp)) {
Text(current.name, fontSize = 22.sp, maxLines = 2)
Text(current.group, color = Color.Gray)
Spacer(Modifier.height(12.dp))
Row2(if (current.url in favs) "★ Remove favorite" else "☆ Add favorite", false, null) { fav(current.url) }
}
}
}
}

// Full-screen settings window over the navigation pane: stays until closed, fades like the other overlays.
AnimatedVisibility(visible = settingsOpen, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
SettingsWindow(prefs, playlists, plIndex, confirmRemove,
onRefresh = onRefresh, onEdit = { onEditPlaylist(plIndex) }, onAskRemove = { confirmRemove = it },
onCancel = {
confirmRemove = null
if (confirmFromList) { confirmFromList = false; settingsOpen = false; settingsReturn = true }
},
onConfirm = { i -> confirmRemove = null; confirmFromList = false; settingsOpen = false; onRemovePlaylist(i) },
onClose = { settingsOpen = false; settingsReturn = true },
onDecoderChanged = { playerEpoch++ })
}
}
}

private fun toggleFav(p: SharedPreferences, url: String, cur: Set<String>, set: (Set<String>) -> Unit) {
val n = if (url in cur) cur - url else cur + url
p.edit().putStringSet("favs", n).apply(); set(n)
}

@OptIn(ExperimentalFoundationApi::class)
private val QuickScroll = object : BringIntoViewSpec {
override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 80, easing = LinearEasing)
}
private val FocusBg = Color(0xFF333333)
private val SelectedBg = Color(0xFF1C1C1C)
private val NoInteraction = MutableInteractionSource()

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Row2(label: String, selected: Boolean, logo: String?, onLong: (() -> Unit)? = null,
autoFocus: Boolean = false, onClick: () -> Unit) {
var focused by remember { mutableStateOf(false) }
val fr = remember { FocusRequester() }
if (autoFocus) LaunchedEffect(Unit) { fr.requestWhenReady() }
// No clip layer, no ripple: just one rounded rect drawn in the draw phase.
Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)
.drawBehind {
val c = if (focused) FocusBg else if (selected) SelectedBg else Color.Transparent
if (c != Color.Transparent) drawRoundRect(c, cornerRadius = CornerRadius(8.dp.toPx()))
}
.onFocusChanged { focused = it.isFocused }
.then(if (onLong == null) Modifier else Modifier.onPreviewKeyEvent { e ->
if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_STAR) { onLong(); true } else false
})
.focusRequester(fr)
.combinedClickable(interactionSource = NoInteraction, indication = null,
onClick = onClick, onLongClick = onLong).padding(12.dp),
verticalAlignment = Alignment.CenterVertically) {
if (logo != null) AsyncImage(logo, null, Modifier.size(36.dp).padding(end = 8.dp))
Text(label, maxLines = 1, color = Color.White)
}
}

@Composable
fun VideoSurface(exo: ExoPlayer) {
AndroidView(factory = { PlayerView(it).apply { useController = false; player = exo } },
update = { it.player = exo },
modifier = Modifier.fillMaxSize())
}
