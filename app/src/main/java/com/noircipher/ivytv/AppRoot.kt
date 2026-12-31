package com.noircipher.ivytv

import android.widget.Toast
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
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
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay

/** LocalContext can be a ContextWrapper around the Activity (themes, locale overrides), so a plain cast can fail. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun App(deepLink: String? = null) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences(Keys.FILE, Context.MODE_PRIVATE) }
    var playlists by remember {
        mutableStateOf(loadPlaylists(prefs).also { migrateHashIds(prefs, ctx.filesDir, it) })
    }
    var active by remember { mutableIntStateOf(prefs.getInt(Keys.ACTIVE_PLAYLIST, 0).coerceIn(0, maxOf(0, playlists.lastIndex))) }
    var adding by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf<Int?>(null) }
    var channels by remember { mutableStateOf<ChannelTable?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    val activePl = playlists.getOrNull(active)

    // The parsed playlists, least recently used first. A table lives in native memory, so only the last two
    // are kept: an older one is parsed again when it is opened.
    val cache = remember { LinkedHashMap<String, ChannelTable>(4, 0.75f, true) }
    // Tables that nothing shows any more. They are freed after the next frame, once the screen has moved on.
    val retired = remember { mutableStateListOf<ChannelTable>() }
    fun retire(table: ChannelTable?) {
        if (table == null) return
        retired += table
        // A playlist that is being replaced may still be the one on screen; PlayerScreen then falls back to
        // the last channel until the new playlist has loaded, instead of reading a table that is about to go.
        if (table === channels) channels = null
    }
    LaunchedEffect(retired.size) {
        val batch = retired.toList()
        if (batch.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        batch.forEach { it.close() }
        retired.removeAll(batch)
    }
    DisposableEffect(Unit) {
        onDispose {
            cache.forEach { (_, table) -> table.close() }
            retired.forEach { it.close() }
        }
    }

    // A minimal record of the last channel we played. Loaded once from prefs.
    val lastChannel: LastChannel? = remember { LastChannelStore.load(prefs) }

    // A launch opens straight into the navigation UI. A home-screen card (deep link) still opens the player.
    var startInNav by remember { mutableStateOf(deepLink == null) }
    // The navigation stays the default screen until the first load of this session succeeds, so the TV
    // shows its rails instead of a spinner; a failed first attempt is retried from inside the navigation.
    var bootNavPending by remember { mutableStateOf(deepLink == null) }

    fun commit(list: List<Playlist>, newActive: Int) {
        savePlaylists(prefs, list)
        playlists = list
        active = newActive.coerceIn(0, maxOf(0, list.lastIndex))
        prefs.edit().putInt(Keys.ACTIVE_PLAYLIST, active).apply()
    }

    /** Keeps a parsed playlist for its link, letting go of the one it replaces and of the least recently used beyond two. */
    fun keep(link: String, table: ChannelTable) {
        if (cache[link] !== table) retire(cache[link])
        cache[link] = table
        while (cache.size > 2) {
            val oldest = cache.keys.firstOrNull { it != activePl?.url } ?: cache.keys.first()
            retire(cache.remove(oldest))
        }
    }

    fun remove(i: Int) {
        val gone = playlists[i].url
        val l = playlists.toMutableList().also { it.removeAt(i) }
        // Delete its saved copy too, unless another playlist uses the same link.
        if (l.none { it.url == gone }) {
            playlistCache(ctx.filesDir, gone).delete()
            retire(cache.remove(gone))
            forgetPlaylist(prefs, gone)
        }
        commit(l, if (active > i) active - 1 else if (active == i) 0 else active)
    }

    fun editPlaylist(i: Int, newName: String, newUrl: String) {
        val old = playlists.getOrNull(i) ?: return
        val link = newUrl.trim()
        // Two playlists with one link would crash the lists, so the edit is refused.
        if (duplicatePlaylist(playlists, link, except = i) >= 0) {
            Toast.makeText(ctx, "That link is already used by another playlist", Toast.LENGTH_LONG).show()
            return
        }
        if (link != old.url && playlists.count { it.url == old.url } == 1) {
            movePlaylistSettings(prefs, playlistId(old.url), playlistId(link))
            moveCategorySets(prefs, old.url, link)
            playlistCache(ctx.filesDir, old.url).delete()
            retire(cache.remove(old.url))
        }
        commit(playlists.toMutableList().also { it[i] = Playlist(newName.ifBlank { old.name }, link) }, active)
    }

    suspend fun refreshActive(): Boolean {
        val link = activePl?.url ?: return false
        val key = Keys.fetched(playlistId(link))
        val before = prefs.getLong(key, 0L)
        val table = runCatching { loadChannels(ctx, prefs, link, force = true) }.getOrNull() ?: return false
        val ok = table.size > 0 && prefs.getLong(key, 0L) > before
        if (ok) {
            keep(link, table)
            channels = table
        } else {
            table.close()
        }
        return ok
    }

    LaunchedEffect(activePl?.url, reload) {
        val link = activePl?.url ?: run { channels = null; return@LaunchedEffect }
        error = null
        cache[link]?.let { channels = it; return@LaunchedEffect }
        loading = true
        try {
            val table = loadChannels(ctx, prefs, link, force = reload > 0)
            if (table.size == 0) {
                error = "No channels found in this playlist"
                table.close()
            } else {
                keep(link, table)
                channels = table
                bootNavPending = false
            }
        } catch (e: Exception) {
            error = certificateMessage(e) ?: e.message ?: "Couldn't load the playlist"
        }
        loading = false
    }

    LaunchedEffect(channels) {
        // Only the first row of logos is warmed; the channels for it are copied out of the table.
        channels?.let { table -> if (table.size > 0) ChannelLogoPrefetcher.prefetch(ctx, table.window(0, 60)) }
    }

    LaunchedEffect(activePl?.url) {
        val link = activePl?.url ?: return@LaunchedEffect
        while (true) {
            delay(5 * 60 * 1000L)
            if (System.currentTimeMillis() - prefs.getLong(Keys.fetched(playlistId(link)), 0L) >= SIX_HOURS) {
                val table = runCatching { loadChannels(ctx, prefs, link, force = true) }.getOrNull()
                if (table != null) {
                    if (table.size > 0) {
                        keep(link, table)
                        channels = table
                    } else {
                        table.close()
                    }
                }
            }
        }
    }

    // The built-in "Global" playlist is offered on the start screen, before anything is saved. Picking it
    // adds it like a playlist the user had typed in, so it can be removed again like any other. Nothing is
    // written until it is picked: someone who adds their own link on the first start never gets it.
    val useDefault: (() -> Unit)? = if (playlists.isEmpty()) {
        { commit(listOf(DefaultPlaylist), 0) }
    } else null

    // If the real playlist hasn't loaded yet but we know what was playing last
    // time, feed PlayerScreen just that channel so video starts immediately.
    val lastChannelTable = remember(lastChannel) {
        lastChannel?.let { ChannelTable.of(listOf(LastChannelStore.asChannel(it))) }
    }
    DisposableEffect(lastChannelTable) { onDispose { lastChannelTable?.close() } }
    // The empty table the navigation runs on while the first playlist of the session loads.
    val bootTable = remember { ChannelTable.of(emptyList()) }
    DisposableEffect(bootTable) { onDispose { bootTable.close() } }
    val loaded = channels
    val channelsForPlayer: ChannelList? = when {
        loaded != null && loaded.size > 0 -> loaded.all()
        // Outside the boot flow a failed load brings up the retry screen; during it, the navigation
        // stays and shows the error with its own Retry row.
        error != null && !bootNavPending -> null
        bootNavPending -> bootTable.all()
        !startInNav && lastChannelTable != null -> lastChannelTable.all()
        loading -> null
        lastChannelTable != null -> lastChannelTable.all()
        else -> null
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
            canCancel = playlists.isNotEmpty(), onCancel = { adding = false },
            defaultAction = useDefault
        ) { name, url ->
            // Two entries with the same link would look identical; open the one that exists instead.
            val existing = duplicatePlaylist(playlists, url)
            if (existing >= 0) commit(playlists, existing)
            else commit(playlists + Playlist(name.ifBlank { "Playlist ${playlists.size + 1}" }, url.trim()), playlists.size)
            adding = false
        }
        channelsForPlayer == null ->
            StatusScreen(loading, error, { reload++ }, { adding = true }, { editIndex = active }, { remove(active) })
        else -> key(activePl!!.url) {
            PlayerScreen(
                channels = channelsForPlayer,
                prefs = prefs,
                plIndex = active,
                playlists = playlists,
                deepLink = deepLink,
                startInNav = startInNav,
                onStarted = { startInNav = false },
                loadError = error,
                loadInProgress = loading,
                onRetryLoad = { reload++ },
                onSelectPlaylist = { i -> commit(playlists, i) },
                onAddPlaylist = { adding = true },
                onRemovePlaylist = { i -> remove(i) },
                onEditPlaylist = { i -> editIndex = i },
                onRefresh = { refreshActive() },
                onExitApp = { ctx.findActivity()?.finish() },
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AddPlaylistScreen(
    canCancel: Boolean, onCancel: () -> Unit,
    title: String = "Add playlist", initialName: String = "", initialUrl: String = "",
    actionLabel: String = "Add",
    defaultAction: (() -> Unit)? = null,
    onAdd: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    val nameFocus = remember { FocusRequester() }
    val urlFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    BackHandler(enabled = canCancel) { onCancel() }
    LaunchedEffect(Unit) { nameFocus.requestWhenReady() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .weight(3f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ivytv_logo),
                    contentDescription = "IVY TV",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(
                Modifier
                    .weight(2f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Corner.Large))
                        .background(Surface1)
                        .padding(28.dp)
                ) {
                    Text(
                        text = title,
                        fontSize = TextSize.Headline,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        modifier = Modifier.padding(bottom = 20.dp)
                    )

                    FieldLabel("Name")
                    TvTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "For example: Home TV (optional)",
                        focusRequester = nameFocus,
                        keyboard = keyboard,
                        imeAction = ImeAction.Next,
                        onImeAction = { urlFocus.requestFocus() },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(18.dp))

                    FieldLabel("Playlist link")
                    TvTextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = "https://...",
                        focusRequester = urlFocus,
                        keyboard = keyboard,
                        imeAction = ImeAction.Done,
                        onImeAction = {
                            keyboard?.hide()
                            if (url.isNotBlank()) onAdd(name.trim(), url.trim())
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(24.dp))

                    TvPrimaryButton(
                        label = actionLabel,
                        enabled = url.isNotBlank(),
                        onClick = {
                            keyboard?.hide()
                            if (url.isNotBlank()) onAdd(name.trim(), url.trim())
                        }
                    )

                    val useDefault = defaultAction
                    if (useDefault != null) {
                        Spacer(Modifier.height(10.dp))
                        TvSecondaryButton(label = "Continue with default playlist") {
                            keyboard?.hide()
                            useDefault()
                        }
                    }

                    if (canCancel) {
                        Spacer(Modifier.height(10.dp))
                        TvSecondaryButton(label = "Cancel", onClick = {
                            keyboard?.hide()
                            onCancel()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        fontSize = TextSize.Label,
        color = Color(0xFFBBBBBB),
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    keyboard: SoftwareKeyboardController?,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Corner.Small)
    val borderColor = if (focused) Color.White else Color(0x33FFFFFF)

    Box(
        modifier = modifier
            .clip(shape)
            .background(Surface2)
            .border(BorderStroke(2.dp, borderColor), shape)
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(placeholder, color = Color(0x99FFFFFF), fontSize = TextSize.Label)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = TextSize.Label, fontFamily = Roboto),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onNext = { onImeAction() },
                onDone = { onImeAction() }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) keyboard?.show() else keyboard?.hide()
                }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvPrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Corner.Small)
    Surface(
        onClick = { if (enabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(
            if (enabled) Surface2 else Surface2,
            if (enabled) Color.White else Color(0xFF777777),
        ),
        border = focusRingBorder(shape),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, color = androidx.tv.material3.LocalContentColor.current)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSecondaryButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Corner.Small)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(Color.Transparent, Color(0xFFBBBBBB)),
        border = focusRingBorder(shape),
        modifier = Modifier.fillMaxWidth().height(44.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = TextSize.Label, color = androidx.tv.material3.LocalContentColor.current)
        }
    }
}

@Composable
fun StatusScreen(
    loading: Boolean, error: String?,
    onRetry: () -> Unit, onAdd: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Crossfade(targetState = loading, animationSpec = tween(200), label = "status") { loadingNow ->
            if (loadingNow) {
                Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                    BufferingBar()
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error ?: "Nothing to show", fontSize = TextSize.Title, color = Color.White)
                    Spacer(Modifier.height(24.dp))
                    Column(Modifier.width(320.dp)) {
                        Row2("Retry", false, fillWidth = true) { onRetry() }
                        Row2("Add playlist", false, fillWidth = true) { onAdd() }
                        Row2("Edit playlist link", false, fillWidth = true) { onEdit() }
                        Row2("Remove playlist", false, fillWidth = true) { onRemove() }
                    }
                }
            }
        }
    }
}
