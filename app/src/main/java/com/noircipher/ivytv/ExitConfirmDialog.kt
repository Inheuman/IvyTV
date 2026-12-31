package com.noircipher.ivytv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.view.KeyEvent

/**
 * "Exit Ivy TV?" confirmation. Cancel holds focus when it opens, so a stray OK press never quits the app.
 * The D-pad stays on the two buttons: nothing above or below them is reachable while the dialog is up.
 */
@Composable
fun ExitConfirmDialog(
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    androidx.activity.compose.BackHandler { onCancel() }
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancelFocus.requestFocusWhenAttached() }

    AppDialog(
        stringResource(R.string.exit_title),
        modifier = Modifier.onPreviewKeyEvent { e ->
            e.type == KeyEventType.KeyDown &&
                (e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP || e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
        },
    ) {
        DialogText(stringResource(R.string.exit_body))
        Spacer(Modifier.height(Space.Xl))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.M)) {
            DialogButton(
                stringResource(R.string.action_cancel), onCancel,
                Modifier
                    .weight(1f)
                    .focusRequester(cancelFocus)
                    .focusProperties { left = FocusRequester.Cancel },
            )
            DialogButton(
                stringResource(R.string.nav_exit), onConfirm,
                Modifier
                    .weight(1f)
                    .focusProperties { right = FocusRequester.Cancel },
                destructive = true,
            )
        }
    }
}
