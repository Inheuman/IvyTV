package com.noircipher.ivytv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

/**
 * "Exit Ivy TV?" confirmation. Cancel holds focus when it opens, so a stray OK press never quits the app.
 *
 * Focus is kept inside the dialog: it sits on top of the player screen, whose own focus target (and the
 * hidden player controls) are still in the tree underneath, so Up/Down/Left/Right must not be able to
 * walk out of it onto those.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ExitConfirmDialog(
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancelFocus.requestWhenReady() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xDD000000))
            .onPreviewKeyEvent { e ->
                // Two buttons side by side: nothing above or below them to move to.
                e.type == KeyEventType.KeyDown &&
                    (e.nativeKeyEvent.keyCode == KEYCODE_DPAD_UP || e.nativeKeyEvent.keyCode == KEYCODE_DPAD_DOWN)
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(560.dp)
                .background(Surface1, RoundedCornerShape(Corner.Large))
                .padding(32.dp),
        ) {
            Text(
                "Exit Ivy TV?",
                fontSize = TextSize.Headline,
                fontWeight = FontWeight.Medium,
                color = Color.White,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Playback will stop and the app will close.",
                color = Color(0xFFAAAAAA),
                fontSize = TextSize.Body,
            )
            Spacer(Modifier.height(24.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DialogButton(
                    label = "Cancel",
                    onClick = onCancel,
                    container = Surface2,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(cancelFocus)
                        .focusProperties { left = FocusRequester.Cancel },
                )
                DialogButton(
                    label = "Exit",
                    onClick = onConfirm,
                    container = Color(0xFF6B2222),
                    modifier = Modifier
                        .weight(1f)
                        .focusProperties { right = FocusRequester.Cancel },
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DialogButton(
    label: String,
    onClick: () -> Unit,
    container: Color,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(container),
        border = focusRingBorder(shape),
        modifier = modifier.height(48.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, color = androidx.tv.material3.LocalContentColor.current)
        }
    }
}
