package com.example.tviptv

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

data class Channel(val name: String, val url: String, val group: String, val logo: String?)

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
        return out
    }
}

class MainActivity : ComponentActivity() {
    private var deepLink by mutableStateOf<String?>(null)
    private fun read(i: android.content.Intent?) {
        val d = i?.data
        deepLink = if (d?.host == "play") d.getQueryParameter("u") else null
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFBDBDBD), onPrimary = Color.Black, secondary = Color(0xFF9E9E9E), onSecondary = Color.Black,
                background = Color.Black, onBackground = Color.White, surface = Color.Black, onSurface = Color.White,
                surfaceVariant = Color(0xFF1C1C1C), onSurfaceVariant = Color.Gray, outline = Color.Gray,
                error = Color(0xFFBDBDBD), onError = Color.Black)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) { App(deepLink) }
            }
        }
    }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); read(intent) }
}

@Composable
fun App(deepLink: String? = null) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE) }
    var playlistUrl by remember { mutableStateOf(prefs.getString("url", "") ?: "") }
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(playlistUrl) {
        if (playlistUrl.isBlank()) return@LaunchedEffect
        loading = true; error = null
        try {
            channels = withContext(Dispatchers.IO) { M3u.parse(URL(playlistUrl).readText()) }
            if (channels.isEmpty()) error = "No channels found in playlist"
        } catch (e: Exception) { error = e.message }
        loading = false
    }

    if (channels.isEmpty()) {
        SetupScreen(playlistUrl, loading, error) { prefs.edit().putString("url", it).apply(); playlistUrl = it }
    } else {
        PlayerScreen(channels, prefs, deepLink) { prefs.edit().remove("url").apply(); channels = emptyList(); playlistUrl = "" }
    }
}

@Composable
fun SetupScreen(initial: String, loading: Boolean, error: String?, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    Column(Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Add playlist", fontSize = 32.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(text, { text = it }, label = { Text("M3U playlist URL") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(0.7f))
        Spacer(Modifier.height(16.dp))
        Button(onClick = { onSave(text.trim()) }, enabled = !loading, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2A2A2A), contentColor = Color.White)) { Text(if (loading) "Loading…" else "Load") }
        error?.let { Spacer(Modifier.height(12.dp)); Text(it, color = Color.White) }
    }
}

@Composable
fun PlayerScreen(channels: List<Channel>, prefs: android.content.SharedPreferences, deepLink: String?, onReset: () -> Unit) {
    val ctx = LocalContext.current
    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet()) }
    var recent by remember { mutableStateOf(prefs.getString("recent", "")!!.split("\n").filter { it.isNotBlank() }) }
    var group by remember { mutableStateOf(if (favs.isNotEmpty()) "Favorites" else "All") }
    var query by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf(!prefs.contains("last")) }
    var index by remember { mutableIntStateOf(prefs.getInt("last", 0).coerceIn(0, channels.lastIndex)) }
    var banner by remember { mutableStateOf(false) }
    val root = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }

    val groups = remember(channels) { listOf("Search", "Recent", "Favorites", "All") + channels.map { it.group }.distinct() }
    val visible = remember(group, favs, recent, query, channels) {
        when (group) {
            "All" -> channels
            "Favorites" -> channels.filter { it.url in favs }
            "Recent" -> recent.mapNotNull { u -> channels.firstOrNull { it.url == u } }
            "Search" -> if (query.isBlank()) emptyList() else channels.filter { it.name.contains(query, true) }
            else -> channels.filter { it.group == group }
        }
    }
    val current = channels[index]

    val player = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(index) {
        player.setMediaItem(MediaItem.fromUri(current.url)); player.prepare(); player.play()
        recent = (listOf(current.url) + recent.filter { it != current.url }).take(30)
        prefs.edit().putInt("last", index).putString("recent", recent.joinToString("\n")).apply()
        banner = true; kotlinx.coroutines.delay(3000); banner = false
    }
    LaunchedEffect(deepLink) {
        deepLink?.let { u -> channels.indexOfFirst { it.url == u }.takeIf { it >= 0 }?.let { index = it; panel = false } }
    }
    LaunchedEffect(favs, recent) {
        withContext(Dispatchers.IO) {
            HomeChannels.sync(ctx, "fav", "My Favorites", channels.filter { it.url in favs })
            HomeChannels.sync(ctx, "recent", "Recently Watched", recent.mapNotNull { u -> channels.firstOrNull { it.url == u } })
        }
    }
    LaunchedEffect(panel) {
        kotlinx.coroutines.delay(80)
        runCatching { if (panel) panelFocus.requestFocus() else root.requestFocus() }
    }
    BackHandler(enabled = panel) { panel = false }

    fun zap(d: Int) { index = (index + d + channels.size) % channels.size }
    fun fav(url: String) { toggleFav(prefs, url, favs) { favs = it } }

    Box(Modifier.fillMaxSize().background(Color.Black)
        .then(if (!panel) Modifier.focusRequester(root).focusable() else Modifier)
        .onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || panel) return@onKeyEvent false
            when (e.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_DPAD_LEFT -> { panel = true; true }
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> { zap(-1); true }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> { zap(1); true }
                KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_BOOKMARK -> { fav(current.url); banner = true; true }
                else -> false
            }
        }) {
        AndroidView(factory = { PlayerView(it).apply { useController = false; this.player = player } },
            modifier = Modifier.fillMaxSize())

        if (banner && !panel) Row(Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Color(0xCC000000)).padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", fontSize = 28.sp, modifier = Modifier.padding(end = 20.dp))
            Text(current.name, fontSize = 24.sp, modifier = Modifier.weight(1f))
            if (current.url in favs) Text("★", fontSize = 28.sp, color = Color.White)
        }

        if (panel) Row(Modifier.fillMaxSize().background(Color.Black)) {
            LazyColumn(Modifier.width(220.dp).fillMaxHeight().padding(12.dp)) {
                items(groups) { g -> Row2(if (g == "Favorites") "★ Favorites (${favs.size})" else g, g == group, null,
                    focusRequester = if (g == group) panelFocus else null) { group = g } }
                item { Row2("Change playlist", false, null) { onReset() } }
            }
            Column(Modifier.width(420.dp).fillMaxHeight().padding(12.dp)) {
                if (group == "Search") OutlinedTextField(query, { query = it }, singleLine = true,
                    label = { Text("Search channels") }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                if (visible.isEmpty()) Text(
                    when (group) { "Favorites" -> "No favorites yet. Long-press OK on a channel to add one."
                        "Recent" -> "Nothing watched yet."
                        "Search" -> if (query.isBlank()) "Type to search." else "No matches."
                        else -> "Empty" }, color = Color.Gray, modifier = Modifier.padding(12.dp))
                LazyColumn {
                    items(visible) { ch ->
                        Row2((if (ch.url in favs) "★ " else "") + ch.name, ch == current, ch.logo,
                            onLong = { fav(ch.url) }) { index = channels.indexOf(ch); panel = false }
                    }
                }
            }
            Column(Modifier.weight(1f).padding(32.dp)) {
                Text(current.name, fontSize = 28.sp)
                Text(current.group, color = Color.Gray)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { fav(current.url) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2A2A2A), contentColor = Color.White)) {
                    Text(if (current.url in favs) "★ Remove from favorites" else "☆ Add to favorites")
                }
                Spacer(Modifier.height(16.dp))
                Text("OK: play  •  Long-press OK: toggle favorite\nWhile watching: UP/DOWN or CH+/CH− to zap, ★ to favorite",
                    color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}

private fun toggleFav(p: android.content.SharedPreferences, url: String, cur: Set<String>, set: (Set<String>) -> Unit) {
    val n = if (url in cur) cur - url else cur + url
    p.edit().putStringSet("favs", n).apply(); set(n)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Row2(label: String, selected: Boolean, logo: String?, onLong: (() -> Unit)? = null, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp))
        .background(if (focused) Color(0xFF333333) else if (selected) Color(0xFF1C1C1C) else Color.Transparent)
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { e ->
            if (onLong != null && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_STAR) { onLong(); true } else false
        }
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .combinedClickable(onClick = onClick, onLongClick = onLong).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (logo != null) AsyncImage(logo, null, Modifier.size(36.dp).padding(end = 8.dp))
        Text(label, maxLines = 1, color = Color.White)
    }
}
