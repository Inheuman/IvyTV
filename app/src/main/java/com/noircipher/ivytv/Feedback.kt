package com.noircipher.ivytv

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ─────────────────────────────────────────────────────────────────────────────
// Messages to the viewer
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A short message for the viewer ("Added BBC One to favourites"). [NoticeHost] shows it at the bottom of the
 * screen for a few seconds. Anything can post one, from any thread, including the Home button service.
 * These take the place of Android's toasts, which are not styled for this app and land wherever the TV puts them.
 */
object Notices {
    private val state = mutableStateOf<String?>(null)
    val current: String? get() = state.value

    fun show(text: String) {
        state.value = text
    }

    fun clear(text: String) {
        if (state.value == text) state.value = null
    }
}

private const val NOTICE_MS = 3000L

/** Draws the current [Notices] message where it is placed, and clears it after three seconds. */
@Composable
fun NoticeHost(modifier: Modifier = Modifier) {
    val text = Notices.current
    // The text is kept while the notice fades out, so the bubble doesn't empty first.
    var shown by remember { mutableStateOf("") }
    if (text != null) shown = text
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn(motionTween(150)),
        exit = fadeOut(motionTween(100)),
        modifier = modifier,
    ) {
        LaunchedEffect(text) {
            delay(NOTICE_MS)
            Notices.clear(shown)
        }
        Box(
            Modifier
                .background(Surface2, RoundedCornerShape(Corner.Pill))
                .padding(horizontal = Space.Row, vertical = Space.M)
        ) {
            androidx.tv.material3.Text(shown, fontSize = TextSize.Body, maxLines = 2)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Dialogs and menus
// ─────────────────────────────────────────────────────────────────────────────

/** The title bar of every page (Settings, Equalizer, Limiter): one size and one weight. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    androidx.compose.material3.Text(
        text,
        fontSize = TextSize.Display,
        fontWeight = FontWeight.Medium,
        color = Color.White,
        modifier = modifier,
    )
}

/** A dialog's rounded card: its title in the dialog style, then [content]. Every dialog and menu is drawn on one. */
@Composable
fun DialogPanel(title: String, width: Dp = 560.dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .width(width)
            .background(Surface1, RoundedCornerShape(Corner.Large))
            .padding(Space.Xxl)
    ) {
        androidx.tv.material3.Text(
            title,
            fontSize = TextSize.DialogTitle,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        content()
    }
}

/**
 * A dialog over the app's own screens: the screen dims and one card sits in the middle. The D-pad cannot leave
 * the card, so the screen underneath (such as the player's hidden controls) is never reached by accident.
 */
@Composable
fun AppDialog(title: String, width: Dp = 560.dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(Scrim)
            .focusProperties { onExit = { FocusRequester.Cancel } },
        contentAlignment = Alignment.Center,
    ) {
        DialogPanel(title, width, content = content)
    }
}

/** The explanatory line under a dialog's title. */
@Composable
fun DialogText(text: String) {
    androidx.compose.material3.Text(
        text,
        color = TextSecondary,
        fontSize = TextSize.Body,
        modifier = Modifier.padding(top = Space.S),
    )
}

/** One of a dialog's actions: a pill that fills white when focused. A destructive action is dark red at rest. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DialogButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, destructive: Boolean = false) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(if (destructive) DestructiveContainer else Surface2),
        border = focusRingBorder(shape),
        modifier = modifier.height(48.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.tv.material3.Text(label, fontSize = TextSize.Body, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * A row of a menu. Destructive rows are drawn last, apart from the others, and in red. The action comes last,
 * so a row reads as `MenuOption("App info") { … }`.
 */
data class MenuOption(val label: String, val destructive: Boolean = false, val action: () -> Unit)

/** A rule between groups of menu rows. */
@Composable
fun MenuDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
}

// ─────────────────────────────────────────────────────────────────────────────
// Shared rows
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A settings row that leads somewhere: the setting's name, its current value in a lighter colour, and an arrow.
 * The value is its own text, so it always sits in the same place whatever it says.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val tint = LocalContentColor.current
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(Color.Transparent),
        border = focusRingBorder(shape),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(vertical = Design.RowGap),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Design.PadH),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.tv.material3.Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Space.L))
            androidx.tv.material3.Text(
                value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = tint.copy(alpha = 0.6f),
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.padding(start = Space.S).size(18.dp),
            )
        }
    }
}

/** The time, in the TV's own 12- or 24-hour style, updated on the minute. */
@Composable
fun ClockText(modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val ctx = LocalContext.current
    val fmt = remember(ctx) {
        SimpleDateFormat(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "hh:mm a", Locale.getDefault())
    }
    androidx.compose.material3.Text(fmt.format(Date(now)), fontSize = TextSize.Title, color = Color.White, modifier = modifier)
}
