package com.noircipher.ivytv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

/**
 * A small vertical menu over the navigation, on the same card as every dialog. Focus stays inside it, and Back
 * closes it. Destructive rows come last, apart from the rest, and in red.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CategoryMenu(title: String, options: List<MenuOption>, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    // The menu opens while OK is still held. Ignore OK until it is pressed afresh.
    val armed = remember { BooleanArray(1) }
    LaunchedEffect(options.size) { first.requestWhenReady() }
    BackHandler { onDismiss() }

    val firstDestructive = options.indexOfFirst { it.destructive }

    AppDialog(title, width = 420.dp, modifier = Modifier.onPreviewKeyEvent { e ->
        val code = e.nativeKeyEvent.keyCode
        val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER ||
            code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) armed[0] = true
        ok && !armed[0]
    }) {
        Spacer(Modifier.height(Space.M))
        LazyColumn(
            Modifier.heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            itemsIndexed(options) { i, option ->
                Column {
                    // Destructive rows sit below a rule, apart from the everyday ones.
                    if (i == firstDestructive && i > 0) {
                        MenuDivider()
                        Spacer(Modifier.height(Space.S))
                    }
                    val shape = RoundedCornerShape(Corner.Small)
                    val danger = option.destructive
                    Surface(
                        onClick = option.action,
                        shape = ClickableSurfaceDefaults.shape(shape),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                        colors = if (danger) pillColors(Surface2, Destructive) else pillColors(Surface2),
                        border = focusRingBorder(shape),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .focusProperties {
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == options.lastIndex) down = FocusRequester.Cancel
                            },
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            androidx.tv.material3.Text(
                                option.label,
                                fontSize = TextSize.Body,
                                fontWeight = if (danger) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

    }
}
