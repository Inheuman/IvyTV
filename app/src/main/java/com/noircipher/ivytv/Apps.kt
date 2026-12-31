package com.noircipher.ivytv

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One Android app that can be opened from the launcher row. */
data class AppEntry(val label: String, val packageName: String, val activity: ComponentName, val icon: Drawable?)

/** A long-press on an app tile: which app, and where it sits in the rail. */
data class AppMenu(val app: AppEntry, val hidden: Boolean, val disabled: Boolean)

/** Opens the app's TV launcher activity. */
fun AppEntry.launchIntent(): Intent =
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setComponent(activity)

/** Opens the TV's own settings app. */
fun openAndroidSettings(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
}

/** Opens the system page where "Display over other apps" is granted, for the app itself. */
fun openOverlaySettings(ctx: Context) {
    val withApp = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
    if (!runCatching { ctx.startActivity(withApp) }.isSuccess) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }
}

/**
 * The Android apps a TV can open, in name order, except Ivy TV itself. Call it off the main thread:
 * reading every app's icon and label is disk work.
 */
fun tvApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
    return pm.queryIntentActivities(main, 0)
        .asSequence()
        .filter { it.activityInfo.packageName != ctx.packageName }
        .mapNotNull { info ->
            runCatching {
                AppEntry(
                    label = info.loadLabel(pm).toString().ifBlank { info.activityInfo.packageName },
                    packageName = info.activityInfo.packageName,
                    activity = ComponentName(info.activityInfo.packageName, info.activityInfo.name),
                    icon = info.loadIcon(pm),
                )
            }.getOrNull()
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
        .toList()
}

// ─────────────────────────────────────────────────────────────────────────────
// The long-press actions of the launcher row
// ─────────────────────────────────────────────────────────────────────────────

/** Offers the app for uninstall through the system dialog. */
fun AppEntry.uninstall(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Opens the system's App info page for the app. */
fun AppEntry.openInfo(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}

/** Disables the app, like App info does. Returns false when the system refuses (then App info is the way). */
fun AppEntry.disable(ctx: Context): Boolean = runCatching {
    ctx.packageManager.setApplicationEnabledSetting(packageName, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0)
    true
}.getOrDefault(false)

/** Turns a disabled app back on. Returns false when the system refuses (then App info is the way). */
fun AppEntry.enable(ctx: Context): Boolean = runCatching {
    ctx.packageManager.setApplicationEnabledSetting(packageName, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0)
    true
}.getOrDefault(false)

/** Ends the app's background processes; a full force-stop is reserved to the system. */
fun forceStop(ctx: Context, packageName: String) {
    runCatching {
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(packageName)
    }
}

/** Rebuilds an app that the query no longer sees, because it is disabled. */
fun disabledApp(ctx: Context, packageName: String): AppEntry? = runCatching {
    val pm = ctx.packageManager
    val info = pm.getApplicationInfo(packageName, 0)
    AppEntry(
        label = pm.getApplicationLabel(info).toString().ifBlank { packageName },
        packageName = packageName,
        activity = ComponentName(packageName, ""),
        icon = pm.getApplicationIcon(info),
    )
}.getOrNull()

// ─────────────────────────────────────────────────────────────────────────────
// Icons
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The app icon at [sizePx], drawn the way the TV's home screen draws it. Adaptive icons are full bleed: their
 * background and foreground fill the square and the tile's rounded shape masks them, the way a launcher would
 * (their safe zone fits the tile almost exactly). Legacy artwork is first scaled to fit the square instead of
 * being stretched to it, so wide banners keep their shape, then trimmed to the artwork; it goes full bleed too
 * when it is wide enough that filling the tile crops only a thin band, and is centred whole otherwise.
 */
private fun Drawable.iconBitmap(sizePx: Int): AppIcon {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && this is AdaptiveIconDrawable) {
        setBounds(0, 0, sizePx, sizePx)
        draw(canvas)
        return AppIcon(bitmap.asImageBitmap(), fullBleed = true)
    }
    // Legacy: scale to fit the square, then trim the empty margins away.
    val w = intrinsicWidth
    val h = intrinsicHeight
    if (w <= 0 || h <= 0) {
        setBounds(0, 0, sizePx, sizePx)
    } else {
        val scale = minOf(sizePx.toFloat() / w, sizePx.toFloat() / h)
        val dw = (w * scale).toInt().coerceAtLeast(1)
        val dh = (h * scale).toInt().coerceAtLeast(1)
        setBounds((sizePx - dw) / 2, (sizePx - dh) / 2, (sizePx - dw) / 2 + dw, (sizePx - dh) / 2 + dh)
    }
    draw(canvas)
    val trimmed = trimTransparent(bitmap)
    if (trimmed == null) return AppIcon(bitmap.asImageBitmap(), fullBleed = false)
    val aspect = trimmed.width.toFloat() / trimmed.height
    return AppIcon(trimmed.asImageBitmap(), fullBleed = aspect >= APP_ICON_FULL_BLEED_ASPECT)
}

/** Cuts away fully transparent margins, leaving a little padding. */
private fun trimTransparent(bitmap: Bitmap): Bitmap? {
    val w = bitmap.width
    val h = bitmap.height
    val px = IntArray(w * h)
    bitmap.getPixels(px, 0, w, 0, 0, w, h)
    var left = w
    var top = h
    var right = 0
    var bottom = 0
    for (y in 0 until h) {
        for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) >= 16) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
    }
    if (right <= left || bottom <= top) return null
    val inset = 2
    val l = (left - inset).coerceAtLeast(0)
    val t = (top - inset).coerceAtLeast(0)
    val r = (right + inset + 1).coerceAtMost(w)
    val b = (bottom + inset + 1).coerceAtMost(h)
    if (r - l >= w && b - t >= h) return null
    return Bitmap.createBitmap(bitmap, l, t, r - l, b - t)
}

@Composable
private fun rememberedIcon(app: AppEntry): AppIcon? {
    // Rendered at the tile's width, so a full-bleed icon is drawn 1:1 and a centred one only scales down.
    val iconPx = with(LocalDensity.current) { APP_TILE_WIDTH.roundToPx() }
    val icon = produceState<AppIcon?>(null, app) {
        value = withContext(Dispatchers.IO) { runCatching { app.icon?.iconBitmap(iconPx) }.getOrNull() }
    }
    return icon.value
}

/**
 * One app of the launcher row: a full-bleed icon tile and its name, drawn as the channel cards are (the same
 * shape, colour, label size and spacing, so the rows read as one family). A long press opens the app's menu.
 * An app that can't be started is dimmed, and [caption] says why.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AppTile(
    app: AppEntry,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    dimmed: Boolean = false,
    caption: String? = null,
) {
    val icon = rememberedIcon(app)
    Column(
        Modifier
            .onFocusChanged { if (it.hasFocus) onFocused() }
            .width(APP_TILE_WIDTH)
            .graphicsLayer { alpha = if (dimmed) 0.55f else 1f }
            .then(modifier),
    ) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            shape = ClickableSurfaceDefaults.shape(APP_TILE_SHAPE),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = Surface1),
            border = focusRingBorder(APP_TILE_SHAPE),
            modifier = Modifier.width(APP_TILE_WIDTH).height(APP_TILE_HEIGHT),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    icon == null -> PlaceholderTile(app.label)
                    // Full bleed: the artwork fills the tile and the tile's shape masks it, like a launcher icon.
                    icon.fullBleed -> Image(
                        bitmap = icon.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(APP_TILE_SHAPE),
                    )
                    else -> Image(
                        bitmap = icon.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(64.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(Space.S))
        Text(app.label, fontSize = TextSize.Label, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption != null) {
            Text(caption, fontSize = TextSize.Small, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A tile of the launcher row that carries one of the app's own icons instead of an app: Android settings,
 * which comes first, and "Add apps", which comes last. The label under the tile names it.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun IconTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.width(APP_TILE_WIDTH).then(modifier)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(APP_TILE_SHAPE),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = Surface1),
            border = focusRingBorder(APP_TILE_SHAPE),
            modifier = Modifier.width(APP_TILE_WIDTH).height(APP_TILE_HEIGHT),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
        Spacer(Modifier.height(Space.S))
        Text(label, fontSize = TextSize.Label, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The tile that opens the TV's own settings, sitting first in the apps row. */
@Composable
internal fun SettingsTile(onClick: () -> Unit, onFocused: () -> Unit, modifier: Modifier = Modifier) =
    IconTile(Icons.Default.Settings, stringResource(R.string.apps_android_settings), onClick, onFocused, modifier)

/** Shown until the app's icon has been drawn: its initial on a raised tile, in the card's shape. */
@Composable
private fun PlaceholderTile(label: String) {
    Box(
        Modifier.size(56.dp).background(Surface2, RoundedCornerShape(Corner.Card)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.trim().take(1).uppercase(),
            fontSize = TextSize.Headline,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

// The launcher row's tiles are the channel cards' size, shape and colour, so both rows read as one family. The
// shape doubles as the mask for full-bleed icons, the way a launcher masks adaptive icons; the icon bitmaps are
// rendered at the tile's width so they are drawn 1:1.
private val APP_TILE_SHAPE = RoundedCornerShape(Corner.Card)
private val APP_TILE_WIDTH = 132.dp
private val APP_TILE_HEIGHT = 76.dp

/** One rendered app icon: the bitmap, and whether it may fill the tile edge to edge. */
private data class AppIcon(val bitmap: ImageBitmap, val fullBleed: Boolean)

/** Artwork at least this wide against its height fills the tile by cropping only a thin band (the tile is 132x76). */
private const val APP_ICON_FULL_BLEED_ASPECT = 1.5f
