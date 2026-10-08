package com.example.tviptv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File

/** Owns the playlists and which one is loaded; shows the player once channels are available. */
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
            val oh = old.url.hashCode()
            val nh = newUrl.hashCode()
            val e = prefs.edit()
            prefs.getString("lasturl_$oh", null)?.let { e.putString("lasturl_$nh", it) }
            prefs.getString("ctx_$oh", null)?.let { e.putString("ctx_$nh", it) }
            e.remove("lasturl_$oh").remove("ctx_$oh").remove("fetched_$oh").apply()
            File(ctx.filesDir, "pl_$oh.m3u").delete()
            cache.remove(old.url)
        }
        commit(playlists.toMutableList().also { it[i] = Playlist(newName.ifBlank { old.name }, newUrl) }, active)
    }

    // Manual refresh from Settings: swaps the list in without interrupting playback.
    // True only if a fresh copy was downloaded.
    suspend fun refreshActive(): Boolean {
        val url = activePl?.url ?: return false
        val key = "fetched_${url.hashCode()}"
        val before = prefs.getLong(key, 0L)
        val list = runCatching { loadChannels(ctx, prefs, url, force = true) }.getOrNull() ?: return false
        val ok = list.isNotEmpty() && prefs.getLong(key, 0L) > before
        if (ok) {
            cache[url] = list
            if (list != channels) channels = list
        }
        return ok
    }

    LaunchedEffect(activePl?.url, reload) {
        val url = activePl?.url ?: run { channels = emptyList(); return@LaunchedEffect }
        error = null
        cache[url]?.let { channels = it; return@LaunchedEffect }
        loading = true
        channels = emptyList()
        try {
            val list = loadChannels(ctx, prefs, url, force = reload > 0)
            if (list.isEmpty()) error = "No channels found in playlist" else { cache[url] = list; channels = list }
        } catch (e: Exception) {
            error = e.message ?: "Could not load playlist"
        }
        loading = false
    }

    // While the app stays open: re-download the active playlist once it is 6 hours old.
    LaunchedEffect(activePl?.url) {
        val url = activePl?.url ?: return@LaunchedEffect
        while (true) {
            delay(5 * 60 * 1000L)
            if (System.currentTimeMillis() - prefs.getLong("fetched_${url.hashCode()}", 0L) >= SIX_HOURS) {
                runCatching { loadChannels(ctx, prefs, url, force = true) }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { cache[url] = it; if (it != channels) channels = it }
            }
        }
    }

    when {
        editIndex != null && playlists.getOrNull(editIndex!!) != null -> {
            val i = editIndex!!
            val p = playlists[i]
            AddPlaylistScreen(
                canCancel = true, onCancel = { editIndex = null },
                title = "Edit playlist", initialName = p.name, initialUrl = p.url, actionLabel = "Save"
            ) { name, url ->
                editPlaylist(i, name, url)
                editIndex = null
            }
        }
        adding || playlists.isEmpty() -> AddPlaylistScreen(
            canCancel = playlists.isNotEmpty(), onCancel = { adding = false }
        ) { name, url ->
            commit(playlists + Playlist(name.ifBlank { "Playlist ${playlists.size + 1}" }, url), playlists.size)
            adding = false
        }
        channels.isEmpty() ->
            StatusScreen(loading, error, { reload++ }, { adding = true }, { editIndex = active }, { remove(active) })
        else -> key(activePl!!.url) {
            PlayerScreen(
                channels, prefs, active, playlists, deepLink,
                onSelectPlaylist = { i -> commit(playlists, i) },
                onAddPlaylist = { adding = true },
                onRemovePlaylist = { i -> remove(i) },
                onEditPlaylist = { i -> editIndex = i },
                onRefresh = { refreshActive() }
            )
        }
    }
}

/** Add a playlist, or edit one (same form). */
@Composable
fun AddPlaylistScreen(
    canCancel: Boolean, onCancel: () -> Unit,
    title: String = "Add playlist", initialName: String = "", initialUrl: String = "", actionLabel: String = "Add",
    onAdd: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    BackHandler(enabled = canCancel) { onCancel() }
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontSize = 32.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            name, { name = it }, label = { Text("Name (optional)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(0.7f)
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            url, { url = it }, label = { Text("M3U playlist URL") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(0.7f)
        )
        Spacer(Modifier.height(16.dp))
        Column(Modifier.width(320.dp)) {
            Row2(actionLabel, false, null) { if (url.isNotBlank()) onAdd(name.trim(), url.trim()) }
            if (canCancel) Row2("Cancel", false, null) { onCancel() }
        }
    }
}

/** Shown while a playlist loads, or when it could not be loaded. */
@Composable
fun StatusScreen(
    loading: Boolean, error: String?,
    onRetry: () -> Unit, onAdd: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Loading state: the sliding-square animation, fading in and out.
        AnimatedVisibility(
            visible = loading,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200))
        ) {
            BufferingBar()
        }

        // Error state: message and action buttons, fading in and out.
        AnimatedVisibility(
            visible = !loading,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200))
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
}
