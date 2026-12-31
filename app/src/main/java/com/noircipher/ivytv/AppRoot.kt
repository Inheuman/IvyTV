package com.noircipher.ivytv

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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
    // The technical reason behind [error], shown small under it for anyone who wants it.
    var errorDetail by remember { mutableStateOf<String?>(null) }
    // Removing the playlist from the status screen asks first, as it does in Settings.
    var askRemove by remember { mutableStateOf(false) }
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

    fun editPlaylist(i: Int, newName: String, newUrl: String): Boolean {
        val old = playlists.getOrNull(i) ?: return false
        val link = newUrl.trim()
        // Two playlists with one link would crash the lists, so the edit is refused. The screen says why.
        if (duplicatePlaylist(playlists, link, except = i) >= 0) return false
        if (link != old.url && playlists.count { it.url == old.url } == 1) {
            movePlaylistSettings(prefs, playlistId(old.url), playlistId(link))
            moveCategorySets(prefs, old.url, link)
            playlistCache(ctx.filesDir, old.url).delete()
            retire(cache.remove(old.url))
        }
        commit(playlists.toMutableList().also { it[i] = Playlist(newName.ifBlank { old.name }, link) }, active)
        return true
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
        errorDetail = null
        cache[link]?.let { channels = it; return@LaunchedEffect }
        loading = true
        try {
            val table = loadChannels(ctx, prefs, link, force = reload > 0)
            if (table.size == 0) {
                // A link that leads to something with no channels in it is usually a web page, not a playlist.
                error = ctx.getString(R.string.error_not_a_playlist)
                errorDetail = null
                table.close()
            } else {
                keep(link, table)
                channels = table
                bootNavPending = false
            }
        } catch (e: Exception) {
            // What went wrong in words the viewer can act on; the raw reason sits under it.
            val (headline, detail) = playlistError(ctx, e)
            error = headline
            errorDetail = detail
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
                title = stringResource(R.string.add_edit_title), initialName = p.name, initialUrl = p.url,
                actionLabel = stringResource(R.string.add_save),
            ) { name, url ->
                // A refused link (already used by another playlist) keeps the screen up and says so.
                val saved = editPlaylist(i, name, url)
                if (saved) editIndex = null
                saved
            }
        }
        adding || playlists.isEmpty() -> AddPlaylistScreen(
            canCancel = playlists.isNotEmpty(), onCancel = { adding = false },
            defaultAction = useDefault
        ) { name, url ->
            // Two entries with the same link would look identical; open the one that exists instead.
            val existing = duplicatePlaylist(playlists, url)
            if (existing >= 0) commit(playlists, existing)
            else commit(
                playlists + Playlist(name.ifBlank { ctx.getString(R.string.add_default_name, playlists.size + 1) }, url.trim()),
                playlists.size,
            )
            adding = false
            true
            }
        channelsForPlayer == null ->
            StatusScreen(
                loading = loading,
                playlistName = activePl?.name,
                error = error,
                errorDetail = errorDetail,
                onRetry = { reload++ },
                onAdd = { adding = true },
                onEdit = { editIndex = active },
                onAskRemove = { askRemove = true },
                confirmRemove = askRemove,
                onCancelRemove = { askRemove = false },
                onConfirmRemove = { askRemove = false; remove(active) },
            )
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
                loadErrorDetail = errorDetail,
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
    title: String = "", initialName: String = "", initialUrl: String = "",
    actionLabel: String = "",
    defaultAction: (() -> Unit)? = null,
    /** Returns false when the link is refused, which keeps this screen up so it can say why. */
    onAdd: (String, String) -> Boolean
    ) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    // What is wrong with the link, under the field, while something is.
    var linkError by remember { mutableStateOf<String?>(null) }
    val nameFocus = remember { FocusRequester() }
    val urlFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    val addTitle = stringResource(R.string.add_title)
    val invalidLink = stringResource(R.string.add_link_invalid)
    val addAction = stringResource(R.string.add_action)
    val namePlaceholder = stringResource(R.string.add_name_placeholder)

    fun submit() {
        val link = url.trim()
        linkError = if (isPlaylistLink(link)) null else invalidLink
        if (linkError != null) return
        keyboard?.hide()
        onAdd(name.trim(), link)
    }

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
                .padding(horizontal = Space.Page, vertical = Space.Page),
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
                    contentDescription = stringResource(R.string.app_name),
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
                        .padding(Space.Xxl)
                ) {
                    Text(
                        text = if (title.isEmpty()) addTitle else title,
                        fontSize = TextSize.DialogTitle,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        modifier = Modifier.padding(bottom = Space.Row)
                    )

                    FieldLabel(stringResource(R.string.add_name))
                    TvTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = namePlaceholder,
                        focusRequester = nameFocus,
                        keyboard = keyboard,
                        imeAction = ImeAction.Next,
                        onImeAction = { urlFocus.requestFocus() },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(Space.L))

                    FieldLabel(stringResource(R.string.add_link))
                    TvTextField(
                        value = url,
                        // Typing starts the link again: an error under the field belongs to the link that was refused.
                        onValueChange = { url = it; linkError = null },
                        placeholder = "https://…",
                        focusRequester = urlFocus,
                        keyboard = keyboard,
                        imeAction = ImeAction.Done,
                        onImeAction = { submit() },
                        modifier = Modifier.fillMaxWidth()
                    )
                    linkError?.let {
                        Spacer(Modifier.height(Space.S))
                        Text(it, fontSize = TextSize.Label, color = Destructive, modifier = Modifier.padding(start = Space.Xs))
                    }

                    Spacer(Modifier.height(Space.M))

                    // A link is usually copied from somewhere; pasting it beats typing it with a remote.
                    TvSecondaryButton(label = stringResource(R.string.add_paste)) {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isNotEmpty()) {
                            url = pasted
                            linkError = null
                        }
                    }

                    Spacer(Modifier.height(Space.M))

                    TvPrimaryButton(
                        label = if (actionLabel.isEmpty()) addAction else actionLabel,
                        // Only a well-formed link can be added, so a bad one is never saved and found later.
                        enabled = isPlaylistLink(url),
                        onClick = { submit() }
                    )

                    val useDefault = defaultAction
                    if (useDefault != null) {
                        Spacer(Modifier.height(Space.S))
                        TvSecondaryButton(label = stringResource(R.string.add_use_default)) {
                            keyboard?.hide()
                            useDefault()
                        }
                    }

                    if (canCancel) {
                        Spacer(Modifier.height(Space.S))
                        TvSecondaryButton(label = stringResource(R.string.action_cancel), onClick = {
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
        color = TextSecondary,
        modifier = Modifier.padding(start = Space.Xs, bottom = Space.S)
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
    val borderColor = if (focused) Color.White else OutlineFaint

    Box(
        modifier = modifier
            .clip(shape)
            .background(Surface2)
            .border(BorderStroke(2.dp, borderColor), shape)
            .padding(horizontal = Space.L, vertical = Space.L)
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(placeholder, color = TextDisabled, fontSize = TextSize.Label)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = TextSize.Label, fontFamily = Roboto),
            cursorBrush = SolidColor(Color.White),
            // The URL layout of the TV keyboard: slashes, dots and colons to hand, no autocorrect.
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = imeAction, autoCorrect = false),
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
        colors = pillColors(Surface2, if (enabled) Color.White else TextDisabled),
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
        colors = pillColors(Color.Transparent, TextSecondary),
        border = focusRingBorder(shape),
        modifier = Modifier.fillMaxWidth().height(44.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = TextSize.Label, color = androidx.tv.material3.LocalContentColor.current)
        }
    }
}

@Composable
/**
 * The whole screen while the playlist loads, or when it could not be loaded: what is happening, what went
 * wrong in words the viewer can act on, and the ways forward. Removing the playlist asks first.
 */
fun StatusScreen(
    loading: Boolean, playlistName: String?, error: String?, errorDetail: String?,
    onRetry: () -> Unit, onAdd: () -> Unit, onEdit: () -> Unit, onAskRemove: () -> Unit,
    confirmRemove: Boolean, onCancelRemove: () -> Unit, onConfirmRemove: () -> Unit,
) {
    val loadingLabel = stringResource(R.string.status_loading)
    val nothingLabel = stringResource(R.string.status_nothing)
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(64.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Crossfade(targetState = loading, animationSpec = tween(200), label = "status") { loadingNow ->
            if (loadingNow) {
                // The moving bar alone says nothing; name what is being loaded.
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(playlistName.orEmpty(), fontSize = TextSize.Label, color = TextSecondary)
                    Spacer(Modifier.height(Space.M))
                    Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                        BufferingBar()
                    }
                    Text(loadingLabel, fontSize = TextSize.Title, color = TextSecondary)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error ?: nothingLabel, fontSize = TextSize.Title, fontWeight = FontWeight.Medium, color = Color.White)
                    errorDetail?.let {
                        Spacer(Modifier.height(Space.S))
                        Text(it, fontSize = TextSize.Label, color = TextSecondary)
                    }
                    Spacer(Modifier.height(Space.Xl))
                    Column(Modifier.width(320.dp)) {
                        Row2(stringResource(R.string.action_retry), false, fillWidth = true) { onRetry() }
                        Row2(stringResource(R.string.nav_add_playlist), false, fillWidth = true) { onAdd() }
                        Row2(stringResource(R.string.settings_edit_link), false, fillWidth = true) { onEdit() }
                        // Destructive, so it comes last and apart.
                        Spacer(Modifier.height(Space.S))
                        Row2(stringResource(R.string.settings_remove), false, fillWidth = true) { onAskRemove() }
                    }
                }
            }
        }
    }
    if (confirmRemove) {
        RemoveConfirm(
            playlistName.orEmpty(),
            onCancel = onCancelRemove,
            onRemove = onConfirmRemove,
        )
    }
}

/** A link a playlist can be fetched from: a web address, and nothing else. */
internal fun isPlaylistLink(link: String): Boolean = Regex("^https?://\\S+$").matches(link.trim())
