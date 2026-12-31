package com.noircipher.ivytv

import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.activity.compose.BackHandler
import androidx.tv.material3.Border
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** What the viewer has done to the apps row. Apps taken off the rail leave it; an "Add apps" tile at the end brings them back. */
@androidx.compose.runtime.Stable
internal class AppRailState(private val prefs: android.content.SharedPreferences) {
    var hidden by mutableStateOf(prefs.getStringSet(Keys.APPS_HIDDEN, emptySet()).orEmpty().toSet())
        private set
    var disabled by mutableStateOf(prefs.getStringSet(Keys.APPS_DISABLED, emptySet()).orEmpty().toSet())
        private set
    var order by mutableStateOf(prefs.lines(Keys.APPS_ORDER))
        private set
    var menu by mutableStateOf<AppMenu?>(null)

    /** True while the list of apps taken off the rail is open, to put one back. */
    var picking by mutableStateOf(false)

    /** The app being moved with the remote, if any. */
    var moving by mutableStateOf<String?>(null)
    fun visible(apps: List<AppEntry>): List<AppEntry> = arranged(
        apps.filter { it.packageName !in hidden && it.packageName !in disabled }, order
    ) { it.packageName }

    fun removed(apps: List<AppEntry>): List<AppEntry> =
        apps.filter { it.packageName in hidden && it.packageName !in disabled }

    /** Puts an app back on the rail. */
    fun add(packageName: String) {
        hidden = hidden - packageName
        save()
    }

    fun move(shown: List<AppEntry>, by: Int) {
        val app = moving ?: return
        order = moved(shown.map { it.packageName }, app, by)
        prefs.putLines(Keys.APPS_ORDER, order)
    }

    private fun save() {
        prefs.edit().putStringSet(Keys.APPS_HIDDEN, hidden).putStringSet(Keys.APPS_DISABLED, disabled).apply()
    }

    /**
     * The long-press menu of an app: the everyday actions first, then App info, then a rule, then the
     * destructive ones in red. Actions that change something far from the menu say so in a notice.
     */
    fun options(open: AppMenu, ctx: android.content.Context, shown: List<AppEntry>): List<MenuOption> {
        val app = open.app
        val options = mutableListOf<MenuOption>()
        if (!open.hidden && !open.disabled) {
            options += MenuOption(ctx.getString(R.string.app_move)) { menu = null; moving = app.packageName }
            options += MenuOption(ctx.getString(R.string.app_move_to_front)) {
                moving = app.packageName
                move(shown, -shown.size)
                moving = null
                menu = null
            }
        }
        if (open.disabled) {
            options += MenuOption(ctx.getString(R.string.app_enable)) {
                if (app.enable(ctx)) {
                    disabled = disabled - app.packageName
                    save()
                    Notices.show(ctx.getString(R.string.notice_app_enabled, app.label))
                } else app.openInfo(ctx)
                menu = null
            }
        }
        if (open.hidden) {
            options += MenuOption(ctx.getString(R.string.app_add_to_rail)) { add(app.packageName); menu = null }
        } else {
            options += MenuOption(ctx.getString(R.string.app_remove_from_rail)) {
                hidden = hidden + app.packageName
                save()
                menu = null
            }
        }
        options += MenuOption(ctx.getString(R.string.app_info)) { app.openInfo(ctx); menu = null }
        options += MenuOption(ctx.getString(R.string.app_force_stop), destructive = true) {
            forceStop(ctx, app.packageName)
            Notices.show(ctx.getString(R.string.notice_app_stopped, app.label))
            menu = null
        }
        if (!open.disabled) {
            options += MenuOption(ctx.getString(R.string.app_disable), destructive = true) {
                if (app.disable(ctx)) {
                    disabled = disabled + app.packageName
                    save()
                    Notices.show(ctx.getString(R.string.notice_app_disabled, app.label))
                } else app.openInfo(ctx)
                menu = null
            }
        }
        options += MenuOption(ctx.getString(R.string.app_uninstall), destructive = true) { app.uninstall(ctx); menu = null }
        return options
    }
}

/** The Apps row. [keys] is the key handling it shares with the other rows. */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun AppsRail(
    rail: AppRailState,
    visible: List<AppEntry>,
    removed: List<AppEntry>,
    extra: List<AppEntry>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    bounce: EdgeBounce,
    focused: IntArray,
    settingsFocus: FocusRequester,
    /** The "Add apps" tile at the end of the row, to put an app back after the list of them closes. */
    addAppsFocus: FocusRequester,
    keys: Modifier,
    onPaneFocus: () -> Unit,
    onOpenApp: (AppEntry) -> Unit,
    onOpenAndroidSettings: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val moveFocus = remember { FocusRequester() }
    val finishing = remember { BooleanArray(1) }
    // Item numbers in the row: the settings tile, the apps, then the "Add apps" tile when there are any to add,
    // then the apps that are switched off.
    val addTile = 1 + visible.size
    val addAppsTile = removed.isNotEmpty()
    val total = addTile + (if (addAppsTile) 1 else 0) + extra.size
    val addAppsLabel = androidx.compose.ui.res.stringResource(R.string.apps_add)
    val disabledLabel = androidx.compose.ui.res.stringResource(R.string.apps_disabled)

    // Keeps the card being moved on screen and focused.
    LaunchedEffect(rail.moving, rail.order) {
        val index = visible.indexOfFirst { it.packageName == rail.moving }
        if (index < 0) return@LaunchedEffect
        val item = index + 1 // item 0 is the settings tile
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) {
            listState.scrollToItem((item - 1).coerceAtLeast(0))
        }
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        moveFocus.requestFocusWhenAttached()
    }

    // While moving: left and right carry the app along; OK, Back, up or down puts it there.
    val moveKeys = Modifier.onPreviewKeyEvent { e ->
        if (rail.moving == null) return@onPreviewKeyEvent false
        val code = e.nativeKeyEvent.keyCode
        val down = e.type == KeyEventType.KeyDown
        when (code) {
            KEYCODE_DPAD_LEFT -> if (down) rail.move(visible, -1)
            KEYCODE_DPAD_RIGHT -> if (down) rail.move(visible, 1)
            KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER,
            android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_BACK ->
                // Ends on release, so the release cannot also open the app.
                if (down) {
                    if (e.nativeKeyEvent.repeatCount == 0) finishing[0] = true
                } else if (finishing[0]) {
                    finishing[0] = false
                    rail.moving = null
                }
            else -> return@onPreviewKeyEvent false
        }
        true
    }

    Column(
        Modifier
            .fillMaxWidth()
            .onFocusChanged {
                if (it.hasFocus) onPaneFocus()
            },
    ) {
        Text(
            if (rail.moving != null) androidx.compose.ui.res.stringResource(R.string.apps_moving_hint)
            else androidx.compose.ui.res.stringResource(R.string.apps_title),
            fontSize = TextSize.Title,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            modifier = Modifier.padding(start = SAFE_H),
        )
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(Space.M),
            contentPadding = PaddingValues(start = SAFE_H, end = SAFE_H, top = Space.S, bottom = Space.S),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = bounce.offset.value * density }
                .then(moveKeys)
                .then(keys),
        ) {
            item(key = "__android_settings__") {
                SettingsTile(
                    onClick = onOpenAndroidSettings,
                    onFocused = { focused[0] = 0 },
                    modifier = Modifier.focusRequester(settingsFocus)
                        .then(edgeLock(first = true, last = total == 1)),
                )
            }
            itemsIndexed(visible, key = { _, app -> app.packageName }) { index, app ->
                AppTile(
                    app = app,
                    onClick = { onOpenApp(app) },
                    onFocused = { focused[0] = 1 + index },
                    onLongClick = { rail.menu = AppMenu(app, hidden = false, disabled = false) },
                    modifier = Modifier
                        .then(if (rail.moving == app.packageName) Modifier.focusRequester(moveFocus) else Modifier)
                        .then(edgeLock(first = false, last = index == visible.lastIndex && !addAppsTile && extra.isEmpty())),
                )
            }
            // Apps taken off the rail are not shown here; this tile lists them, to put one back.
            if (addAppsTile) {
                item(key = "__add_apps__") {
                    IconTile(
                        icon = Icons.Default.Add,
                        label = addAppsLabel,
                        onClick = { rail.picking = true },
                        onFocused = { focused[0] = addTile },
                        modifier = Modifier
                            .focusRequester(addAppsFocus)
                            .then(edgeLock(first = false, last = extra.isEmpty())),
                    )
                }
            }
            itemsIndexed(extra, key = { _, app -> app.packageName }) { index, app ->
                AppTile(
                    app = app,
                    // A disabled app cannot be started; App info is where it is turned back on.
                    onClick = { app.openInfo(ctx) },
                    onFocused = { focused[0] = addTile + (if (addAppsTile) 1 else 0) + index },
                    onLongClick = { rail.menu = AppMenu(app, hidden = app.packageName in rail.hidden, disabled = true) },
                    dimmed = true,
                    caption = disabledLabel,
                    modifier = Modifier.then(edgeLock(first = false, last = index == extra.lastIndex)),
                )
            }
        }
    }
}
