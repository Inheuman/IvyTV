package com.example.tviptv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.TimeUnit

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

    // A minimal record of the last channel we played. Loaded once from prefs.
    val lastChannel: LastChannel? = remember { LastChannelStore.load(prefs) }

    // Schedule the daily update check 2 seconds after the first frame, so it
    // never competes with the app's own startup work.
    LaunchedEffect(Unit) {
        delay(2000)
        runCatching {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInitialDelay(2, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "ivytv_update_check",
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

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
        try {
            val list = loadChannels(ctx, prefs, url, force = reload > 0)
            if (list.isEmpty()) error = "No channels found in playlist" else { cache[url] = list; channels = list }
        } catch (e: Exception) {
            error = e.message ?: "Could not load playlist"
        }
        loading = false
    }

    LaunchedEffect(channels) {
        if (channels.isNotEmpty()) {
            ChannelLogoPrefetcher.prefetch(
                context = ctx,
                channels = channels,
                limit = 60,
                decodePx = 200
            )
        }
    }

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

    // 👇 If the real playlist hasn't loaded yet but we know what was playing
    //    last time, feed PlayerScreen just that channel so video starts
    //    immediately. Once `channels` is populated, we swap to the full list.
    val channelsForPlayer: List<Channel> = when {
        channels.isNotEmpty() -> channels
        lastChannel != null && error == null -> listOf(LastChannelStore.asChannel(lastChannel))
        else -> emptyList()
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
        channelsForPlayer.isEmpty() ->
            StatusScreen(loading, error, { reload++ }, { adding = true }, { editIndex = active }, { remove(active) })
        else -> key(activePl!!.url) {
            PlayerScreen(
                channelsForPlayer, prefs, active, playlists, deepLink,
                onSelectPlaylist = { i -> commit(playlists, i) },
                onAddPlaylist = { adding = true },
                onRemovePlaylist = { i -> remove(i) },
                onEditPlaylist = { i -> editIndex = i },
                onRefresh = { refreshActive() }
            )
        }
    }
}

// ────────────────────────────────────────────────────────────────
// Unchanged AddPlaylistScreen, FieldLabel, TvTextField, buttons, StatusScreen
// ────────────────────────────────────────────────────────────────
// ...(keep everything from your current AppRoot.kt that follows here)...
