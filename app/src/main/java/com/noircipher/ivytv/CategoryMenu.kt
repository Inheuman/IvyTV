package com.noircipher.ivytv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

/** A small vertical menu over the navigation. Focus stays inside it, and Back closes it. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CategoryMenu(title: String, options: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    // The menu opens while OK is still held. Ignore OK until it is pressed afresh.
    val armed = remember { BooleanArray(1) }
    LaunchedEffect(options.size) { first.requestWhenReady() }
    BackHandler { onDismiss() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xDD000000))
            .onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                val ok = code == KEYCODE_DPAD_CENTER || code == KEYCODE_ENTER || code == KEYCODE_NUMPAD_ENTER
                if (ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) armed[0] = true
                ok && !armed[0]
            },
        contentAlignment = Alignment.Center,
    ) {
        LazyColumn(
            Modifier
                .width(420.dp)
                .heightIn(max = 440.dp)
                .background(Color(0xFF1A1A1A), RoundedCornerShape(16.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(title, fontSize = 22.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            itemsIndexed(options) { i, (label, action) ->
                val shape = RoundedCornerShape(50)
                Surface(
                    onClick = action,
                    shape = ClickableSurfaceDefaults.shape(shape),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = GlassFill,
                        contentColor = Color.White,
                        focusedContainerColor = Color.White,
                        focusedContentColor = SelectedContent,
                    ),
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
                        androidx.tv.material3.Text(label, fontSize = 16.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
