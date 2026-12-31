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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the app's source code lives, opened from About. */
private const val SOURCE_URL = "https://github.com/Inheuman/IvyTV"

@Composable
fun SettingsWindow(
    prefs: SharedPreferences, playlists: List<Playlist>, active: Int, confirm: Int?,
    plus: Boolean, onTogglePlus: (Boolean) -> Unit,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onAskRemove: (Int) -> Unit,
    onCancel: () -> Unit, onConfirm: (Int) -> Unit,
    channelCount: Int, hiddenGroups: List<String>, onUnhide: (String) -> Unit, onClearRecent: () -> Unit,
) {
    val ctx = LocalContext.current
    val target = confirm?.let { playlists.getOrNull(it) }
    val focusManager = LocalFocusManager.current

    var gains by remember { mutableStateOf(parseGains(prefs.getString(Keys.EQ_GAINS, null))) }
    var limGain by remember { mutableStateOf(AppEqualizer.limiterGainDb) }
    fun saveLimiter() {
        AppEqualizer.limiterGainDb = limGain
        prefs.edit().putFloat(Keys.LIMITER_GAIN, limGain).apply()
    }
    var stayLive by remember { mutableStateOf(prefs.stayLive) }
    var bootOn by remember { mutableStateOf(prefs.startOnBoot) }
    var overlayAllowed by remember { mutableStateOf(canOverlay(ctx)) }
    var overlayOk by remember { mutableStateOf(canOverlay(ctx) || homeOverrideEnabled(ctx)) }
    var section by remember { mutableStateOf("Playlist") }
    var page by remember { mutableStateOf("main") }
    var returned by remember { mutableStateOf(false) }
    // The section changed because focus moved down the tab list. The section's first row must not take focus
    // then, or the tabs could not be browsed: the pane is entered with Right, or with OK on a tab.
    var viaTab by remember { mutableStateOf(false) }
    // Which explanatory dialog is open ("startup" or "plus"), if any, and whether the licences are showing.
    var help by remember { mutableStateOf<String?>(null) }
    var licences by remember { mutableStateOf(false) }
    var askClearRecent by remember { mutableStateOf(false) }
    var askHidden by remember { mutableStateOf(false) }

    fun save() {
        prefs.edit()
            .remove("audio_delay_ms")
            .putString(Keys.EQ_GAINS, formatGains(gains))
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
        RemoveConfirm(target.name, onCancel = onCancel, onRemove = { onConfirm(confirm) })
        return
    }

    if (page == "limiter") {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = Space.Page, vertical = Space.Xxl)) {
            PageTitle(stringResource(R.string.limiter_title), modifier = Modifier.padding(bottom = Space.Xl))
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
        Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = Space.Page, vertical = Space.Xxl)) {
            PageTitle(stringResource(R.string.equalizer_title), modifier = Modifier.padding(bottom = Space.Xl))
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

    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = Space.Page, vertical = Space.Xxl)) {
        PageTitle(stringResource(R.string.settings_title), modifier = Modifier.padding(bottom = Space.Xl))

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.Page)) {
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
                        label = stringResource(sectionLabel(s)),
                        isSelected = s == section,
                        autoFocus = !returned && s == section,
                        focusRequester = if (s == section) sectionFocus else null,
                        onFocus = { if (s != section) { section = s; returned = false; viaTab = true } },
                        onClick = {
                            section = s
                            returned = false
                            // OK on a tab enters its section, the same way Right does.
                            focusManager.moveFocus(FocusDirection.Right)
                        }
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
                    val focusFirst = !returned && !viaTab
                    when (section) {
                        "Playlist" -> PlaylistSection(
                            playlists.getOrNull(active)?.name ?: "",
                            channelCount = channelCount,
                            refreshedAt = prefs.getLong(Keys.fetched(playlistId(playlists.getOrNull(active)?.url.orEmpty())), 0L),
                            focusFirst = focusFirst,
                            onRefresh = onRefresh,
                            onEdit = onEdit,
                            onRemove = { onAskRemove(active) }
                        )
                        "General" -> GeneralSection(
                            bootOn = bootOn,
                            overlayOk = overlayOk,
                            ctx = ctx,
                            stayLive = stayLive,
                            hiddenCount = hiddenGroups.size,
                            onToggleStayLive = {
                                stayLive = !stayLive
                                prefs.stayLive = stayLive
                            },
                            onToggleBoot = {
                                bootOn = !bootOn
                                prefs.startOnBoot = bootOn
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
                            },
                            onExplainStartup = { help = "startup" },
                            onClearRecent = { askClearRecent = true },
                            onManageHidden = { askHidden = true },
                        )
                        "Audio" -> {
                            SectionTitle(stringResource(R.string.settings_audio))
                            Row2(stringResource(R.string.equalizer_title), false, autoFocus = returned) { page = "eq" }
                            Row2(stringResource(R.string.limiter_title), false) { page = "limiter" }
                        }
                        "IvyTV+" -> PlusSection(
                            plus = plus,
                            autoFocusFirst = focusFirst,
                            overlayAllowed = overlayAllowed,
                            onToggle = onTogglePlus,
                            onExplain = { help = "plus" }
                        )
                        "About" -> AboutSection(autoFocusFirst = focusFirst, onLicences = { licences = true })
                    }
                }
            }
        }
    }

    // Explanations and confirmations, drawn over the settings and closed by Back before it reaches the settings.
    BackHandler(enabled = help != null || licences) { help = null; licences = false }
    when (help) {
        "startup" -> AppDialog(stringResource(R.string.help_startup_title)) {
            DialogText(stringResource(R.string.help_startup_body))
            Spacer(Modifier.height(Space.Xl))
            Row2(stringResource(R.string.action_close), false, autoFocus = true, fillWidth = true) { help = null }
        }
        "plus" -> AppDialog(stringResource(R.string.help_plus_title)) {
            DialogText(stringResource(R.string.help_plus_body_1))
            Spacer(Modifier.height(Space.S))
            DialogText(stringResource(R.string.help_plus_body_2))
            Spacer(Modifier.height(Space.Xl))
            Row2(stringResource(R.string.action_close), false, autoFocus = true, fillWidth = true) { help = null }
        }
    }
    if (licences) {
        AppDialog(stringResource(R.string.about_licences)) {
            DialogText(stringResource(R.string.about_licences_body))
            Spacer(Modifier.height(Space.Xl))
            Row2(stringResource(R.string.action_close), false, autoFocus = true, fillWidth = true) { licences = false }
        }
    }
    if (askClearRecent) {
        val cancelFocus = remember { FocusRequester() }
        BackHandler { askClearRecent = false }
        LaunchedEffect(Unit) { cancelFocus.requestFocusWhenAttached() }
        AppDialog(stringResource(R.string.clear_recent_title)) {
            DialogText(stringResource(R.string.clear_recent_body))
            Spacer(Modifier.height(Space.Xl))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.M)) {
                DialogButton(
                    stringResource(R.string.action_cancel), { askClearRecent = false },
                    Modifier.weight(1f).focusRequester(cancelFocus).focusProperties { left = FocusRequester.Cancel },
                )
                DialogButton(
                    stringResource(R.string.clear_recent_action),
                    {
                        askClearRecent = false
                        onClearRecent()
                    },
                    Modifier.weight(1f).focusProperties { right = FocusRequester.Cancel },
                    destructive = true,
                )
            }
        }
    }
    if (askHidden && hiddenGroups.isNotEmpty()) {
        CategoryMenu(
            title = stringResource(R.string.menu_show_hidden),
            options = hiddenGroups.map { g -> MenuOption(g) { onUnhide(g); askHidden = false } },
            onDismiss = { askHidden = false },
        )
    }
}

private val SECTIONS = listOf("Playlist", "General", "Audio", "IvyTV+", "About")

private fun sectionLabel(s: String): Int = when (s) {
    "Playlist" -> R.string.settings_playlist
    "General" -> R.string.settings_general
    "Audio" -> R.string.settings_audio
    "IvyTV+" -> R.string.settings_plus
    else -> R.string.settings_about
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
            .padding(vertical = Space.Xs)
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
                .padding(horizontal = Space.M),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S)
        ) {
            androidx.tv.material3.Text(
                label,
                fontSize = TextSize.Label,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                color = when {
                    focused -> Color.Black
                    isSelected -> Color.White
                    else -> TextSecondary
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
    name: String, channelCount: Int, refreshedAt: Long, focusFirst: Boolean,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onRemove: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SectionTitle(stringResource(R.string.settings_playlist))
    Text(name, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = Space.Xs))
    // What the playlist holds and when it was last fetched, so "Refresh" has a visible result.
    Text(pluralStringResource(R.plurals.nav_channel_count, channelCount, channelCount), fontSize = TextSize.Label, color = TextSecondary)
    if (refreshedAt > 0L) {
        Text(
            stringResource(
                R.string.settings_last_updated,
                android.text.format.DateUtils.formatDateTime(ctx, refreshedAt, android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME),
            ),
            fontSize = TextSize.Label,
            color = TextSecondary,
        )
    }
    status?.let { Hint(it) }
    Spacer(Modifier.height(Space.M))
    Row2(stringResource(R.string.settings_refresh), false, autoFocus = focusFirst) {
        scope.launch {
            refreshing = true
            status = null
            status = if (onRefresh()) ctx.getString(R.string.settings_refresh_done) else ctx.getString(R.string.settings_refresh_failed)
            refreshing = false
        }
    }
    if (refreshing) {
        Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) { BufferingBar() }
    }
    Row2(stringResource(R.string.settings_edit_link), false) { onEdit() }
    Row2(stringResource(R.string.settings_remove), false) { onRemove() }
}

@Composable
private fun GeneralSection(
    bootOn: Boolean, overlayOk: Boolean, ctx: android.content.Context,
    stayLive: Boolean, hiddenCount: Int,
    onToggleStayLive: () -> Unit, onToggleBoot: () -> Unit,
    onExplainStartup: () -> Unit, onClearRecent: () -> Unit, onManageHidden: () -> Unit,
) {
    SectionTitle(stringResource(R.string.settings_startup))
    ToggleRow(stringResource(R.string.settings_start_on_boot), bootOn, autoFocus = true) { onToggleBoot() }
    Hint(
        if (bootOn && !overlayOk) stringResource(R.string.settings_start_on_boot_needs)
        else stringResource(R.string.settings_start_on_boot_hint)
    )
    Row2(stringResource(R.string.help_startup_title), false) { onExplainStartup() }
    Spacer(Modifier.height(Space.Row))
    SectionTitle(stringResource(R.string.settings_live_tv))
    ToggleRow(stringResource(R.string.settings_stay_live), stayLive) { onToggleStayLive() }
    Hint(stringResource(if (stayLive) R.string.settings_stay_live_on else R.string.settings_stay_live_off))
    Spacer(Modifier.height(Space.M))
    Row2(stringResource(R.string.settings_hidden_categories), false) { onManageHidden() }
    Hint(pluralStringResource(R.plurals.settings_hidden_count, hiddenCount, hiddenCount))
    Row2(stringResource(R.string.clear_recent_title), false) { onClearRecent() }
}

@Composable
private fun PlusSection(
    plus: Boolean, autoFocusFirst: Boolean, overlayAllowed: Boolean, onToggle: (Boolean) -> Unit, onExplain: () -> Unit
) {
    val ctx = LocalContext.current
    SectionTitle(stringResource(R.string.settings_plus))
    ToggleRow(stringResource(R.string.settings_launcher_mode), plus, autoFocus = autoFocusFirst) { onToggle(!plus) }
    Hint(stringResource(if (plus) R.string.settings_launcher_on else R.string.settings_launcher_off))
    if (plus) {
        // Rows that lead to the TV's own settings: the current state sits on the right, in its own place.
        ValueRow(stringResource(R.string.settings_home_override), stringResource(if (homeOverrideEnabled(ctx)) R.string.state_on else R.string.state_off)) {
            runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        ValueRow(stringResource(R.string.settings_overlay), stringResource(if (overlayAllowed) R.string.settings_overlay_allowed else R.string.settings_overlay_denied)) {
            openOverlaySettings(ctx)
        }
        Row2(stringResource(R.string.settings_open_tv_home), false) { openStockHome(ctx) }
    }
    Spacer(Modifier.height(Space.M))
    Row2(stringResource(R.string.help_plus_title), false) { onExplain() }
}

@Composable
private fun AboutSection(autoFocusFirst: Boolean, onLicences: () -> Unit) {
    val ctx = LocalContext.current
    SectionTitle(stringResource(R.string.settings_about))
    androidx.compose.material3.Text(
        stringResource(R.string.app_name),
        fontSize = TextSize.Title,
        fontWeight = FontWeight.Medium,
        color = Color.White,
        modifier = Modifier.padding(vertical = Space.Xs)
    )
    androidx.compose.material3.Text(
        stringResource(R.string.about_version, UpdateChecker.installedVersionName(ctx)),
        fontSize = TextSize.Label,
        color = TextSecondary,
        modifier = Modifier.padding(vertical = Space.Xs)
    )

    Spacer(Modifier.height(Space.L))

    UpdateControls(autoFocusFirst)

    Spacer(Modifier.height(Space.M))
    Hint(stringResource(R.string.about_update_hint))
    Spacer(Modifier.height(Space.S))
    Row2(stringResource(R.string.about_source), false) {
        val opened = runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!opened) Notices.show(ctx.getString(R.string.about_no_browser))
    }
    Row2(stringResource(R.string.about_licences), false) { onLicences() }
}

/**
 * "Remove playlist?" Cancel holds focus when it opens, and neither button answers for the first moment, while
 * the OK that opened the settings row might still be down.
 */
@Composable
internal fun RemoveConfirm(name: String, onCancel: () -> Unit, onRemove: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        cancelFocus.requestFocusWhenAttached()
        delay(600)
        armed = true
    }
    BackHandler { onCancel() }

    AppDialog(stringResource(R.string.remove_title)) {
        DialogText(stringResource(R.string.remove_body, name))
        Spacer(Modifier.height(Space.Xl))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.M)) {
            DialogButton(stringResource(R.string.action_cancel), { if (armed) onCancel() }, Modifier.weight(1f).focusRequester(cancelFocus).focusProperties { left = FocusRequester.Cancel })
            DialogButton(stringResource(R.string.settings_remove), { if (armed) onRemove() }, Modifier.weight(1f).focusProperties { right = FocusRequester.Cancel }, destructive = true)
        }
    }
}
