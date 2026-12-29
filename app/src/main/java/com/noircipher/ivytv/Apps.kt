package com.noircipher.ivytv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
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

/** Opens the app's TV launcher activity. */
fun AppEntry.launchIntent(): Intent =
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setComponent(activity)

/** Opens the TV's own settings app. */
fun openAndroidSettings(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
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

/** The icon of an app, drawn into a square of [size] pixels. */
private fun Drawable.squareBitmap(size: Int): ImageBitmap {
    if (this is BitmapDrawable && bitmap != null && bitmap.width == size && bitmap.height == size) {
        return bitmap.asImageBitmap()
    }
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap.asImageBitmap()
}

@Composable
private fun rememberedIcon(app: AppEntry): ImageBitmap? {
    val iconPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val icon = produceState<ImageBitmap?>(null, app) {
        value = withContext(Dispatchers.IO) { runCatching { app.icon?.squareBitmap(iconPx) }.getOrNull() }
    }
    return icon.value
}

/** One app of the launcher row, in the shape of a recents card: a square icon and its name. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AppTile(
    app: AppEntry,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = rememberedIcon(app)
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.width(132.dp).then(modifier)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = AppTileColor),
            border = focusRingBorder(shape),
            modifier = Modifier.width(132.dp).height(76.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (icon == null) PlaceholderTile(app.label)
                else Image(
                    bitmap = icon,
                    contentDescription = app.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(48.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(app.label, fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The tile that opens the TV's own settings, sitting beside the apps. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SettingsTile(
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.width(132.dp).then(modifier)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = focusRingColors(container = AppTileColor),
            border = focusRingBorder(shape),
            modifier = Modifier.width(132.dp).height(76.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "Android settings",
                    tint = Color.White,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Android settings", fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaceholderTile(label: String) {
    Box(
        Modifier.size(48.dp).background(Color(0xFF2A2A2A), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.trim().take(1).uppercase(),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

private val AppTileColor = Color(0xFF0D0D0D)
