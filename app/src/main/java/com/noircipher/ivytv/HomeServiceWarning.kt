package com.noircipher.ivytv

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Shown in front of everything when the Home button override has stopped working. Back closes it. */
@Composable
fun HomeServiceWarning(message: String, onFix: () -> Unit, onDismiss: () -> Unit, onStopAsking: () -> Unit) {
    androidx.activity.compose.BackHandler { onDismiss() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestWhenReady() }
    val sides = Modifier.focusProperties {
        left = FocusRequester.Cancel
        right = FocusRequester.Cancel
    }
    AppDialog(stringResource(R.string.home_warning_title), width = 480.dp) {
        DialogText(message)
        Spacer(Modifier.height(Space.L))
        // A list of three: Up on the first and Down on the last go nowhere, so focus stays in the dialog.
        Column(Modifier.fillMaxWidth(), androidx.compose.foundation.layout.Arrangement.spacedBy(Space.S)) {
            DialogButton(
                stringResource(R.string.home_warning_open_settings), onFix,
                sides.then(Modifier.focusRequester(first)).then(Modifier.focusProperties { up = FocusRequester.Cancel }),
            )
            DialogButton(stringResource(R.string.home_warning_not_now), onDismiss, sides)
            DialogButton(
                stringResource(R.string.home_warning_stop_asking), onStopAsking,
                sides.then(Modifier.focusProperties { down = FocusRequester.Cancel }),
            )
        }
    }
}
