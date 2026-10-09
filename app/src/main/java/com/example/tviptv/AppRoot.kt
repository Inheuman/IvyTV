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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import kotlinx.coroutines.delay
import java.io.File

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
        channels = emptyList()
        try {
            val list = loadChannels(ctx, prefs, url, force = reload > 0)
            if (list.isEmpty()) error = "No channels found in playlist" else { cache[url] = list; channels = list }
        } catch (e: Exception) {
            error = e.message ?: "Could not load playlist"
        }
        loading = false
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

/**
 * Add / edit playlist.
 *
 * Left: IVYTV logo, 3/5 of the screen width. Right: form card, 2/5.
 *
 * Focus is on the BasicTextField, not on the wrapping Surface. On Android TV,
 * a text field inside a clickable Surface never receives key events — the
 * Surface consumes them and the IME never opens. The Surface here is purely
 * decorative; the text field is the only focusable element.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AddPlaylistScreen(
    canCancel: Boolean, onCancel: () -> Unit,
    title: String = "Add Link", initialName: String = "", initialUrl: String = "",
    actionLabel: String = "Connect",
    onAdd: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    var nameFocused by remember { mutableStateOf(false) }
    var urlFocused by remember { mutableStateOf(false) }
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
                .padding(horizontal = 64.dp, vertical = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .weight(3f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                LogoMark()
            }

            Box(
                Modifier
                    .weight(2f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color(0xE61F1F1F),
                        contentColor = Color.White,
                        focusedContainerColor = Color(0xE61F1F1F),
                        focusedContentColor = Color.White,
                    ),
                    onClick = { /* card itself is not a button */ },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(28.dp)) {
                        Text(
                            text = title,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 20.dp)
                        )

                        FieldLabel("Name")
                        FormField(
                            value = name,
                            onValueChange = { name = it },
                            placeholder = "E.g., Main Cable (Optional)",
                            focused = nameFocused,
                            onFocusChanged = { isFocused ->
                                nameFocused = isFocused
                                if (isFocused) keyboard?.show() else keyboard?.hide()
                            },
                            focusRequester = nameFocus,
                            imeAction = ImeAction.Next,
                            onImeAction = { urlFocus.requestFocus() },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(18.dp))

                        FieldLabel("M3U URL")
                        FormField(
                            value = url,
                            onValueChange = { url = it },
                            placeholder = "https://...",
                            focused = urlFocused,
                            onFocusChanged = { isFocused ->
                                urlFocused = isFocused
                                if (isFocused) keyboard?.show() else keyboard?.hide()
                            },
                            focusRequester = urlFocus,
                            imeAction = ImeAction.Done,
                            onImeAction = {
                                keyboard?.hide()
                                if (url.isNotBlank()) onAdd(name.trim(), url.trim())
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(24.dp))

                        PrimaryButton(
                            label = actionLabel,
                            enabled = url.isNotBlank(),
                            onClick = {
                                keyboard?.hide()
                                if (url.isNotBlank()) onAdd(name.trim(), url.trim())
                            }
                        )

                        if (canCancel) {
                            Spacer(Modifier.height(10.dp))
                            SecondaryButton(label = "Cancel", onClick = {
                                keyboard?.hide()
                                onCancel()
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogoMark() {
    Box(
        Modifier
            .fillMaxWidth()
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
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        color = Color(0xFFBBBBBB),
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

/**
 * Text input field. The Surface draws the container and the focus ring, but
 * has no onClick — the BasicTextField inside is the only focusable node, so it
 * receives D-pad events directly and can open the system IME on focus.
 */
@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    focused: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    focusRequester: FocusRequester,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF2A2A2A),
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF2A2A2A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = shape
            )
        ),
        modifier = modifier
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(placeholder, color = Color(0x99FFFFFF), fontSize = 14.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(onDone = { onImeAction() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = { if (enabled) onClick() },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (enabled) Color(0xFF3A3A3A) else Color(0xFF2A2A2A),
            contentColor = if (enabled) Color.White else Color(0xFF777777),
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = shape
            )
        ),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SecondaryButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color(0xFFBBBBBB),
            focusedContainerColor = Color(0xFF2A2A2A),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(1.dp, Color(0xFF555555)),
                shape = shape
            )
        ),
        modifier = Modifier.fillMaxWidth().height(44.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 13.sp)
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
        AnimatedVisibility(visible = loading, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            BufferingBar()
        }
        AnimatedVisibility(visible = !loading, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error ?: "Nothing to show", fontSize = 20.sp, color = Color.White)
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
