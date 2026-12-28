package com.noircipher.ivytv

import androidx.tv.material3.Surface
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import kotlinx.coroutines.launch


/**
 * Size and typography of the search bar. The nav UI's pill and the search overlay's query box are both built
 * from [SearchBar] and sit at the same spot (top-centre, [VerticalMargin] from the top), so opening search
 * doesn't visibly change the bar at all — it just stays put while the rest of the screen changes around it.
 */
object SearchBarSpec {
    val Width = 560.dp
    val Height = 56.dp
    val VerticalMargin = 24.dp
    val ContentPadding = 22.dp
    val IconSize = 22.dp
    val IconGap = 14.dp
    val FontSize = 18.sp
}

/** The bar itself: icon + the typed [text], or the placeholder while [text] is empty. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchBar(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    placeholder: String = "Search channels…",
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = pillColors(Color(0xFF0D0D0D)),
        border = focusRingBorder(shape),
        modifier = modifier
            .width(SearchBarSpec.Width)
            .height(SearchBarSpec.Height),
    ) {
        val tint = androidx.tv.material3.LocalContentColor.current
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SearchBarSpec.ContentPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = "Search",
                tint = tint.copy(alpha = 0.6f),
                modifier = Modifier.size(SearchBarSpec.IconSize),
            )
            Spacer(Modifier.width(SearchBarSpec.IconGap))
            Text(
                text = if (text.isEmpty()) placeholder else text,
                color = if (text.isEmpty()) tint.copy(alpha = 0.6f) else tint,
                fontSize = SearchBarSpec.FontSize,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The search entry in the nav UI. Landing on it opens search straight away — no need to press OK.
 * (OK still works, in case focus was already there.)
 */
@Composable
fun SearchPill(
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val internalFocus = remember { FocusRequester() }
    val effectiveFocus = focusRequester ?: internalFocus
    val scope = rememberCoroutineScope()
    val opened = remember { booleanArrayOf(false) }

    fun open() {
        if (opened[0]) return
        opened[0] = true
        // Wait for the next frame so the focus system has finished the move that got us here before the nav
        // UI is torn down and the overlay attaches its own focus target; doing it synchronously throws
        // IllegalStateException from the focus system. A frame, not a fixed delay, so there's no extra lag.
        scope.launch {
            withFrameNanos { }
            onOpenSearch()
        }
    }

    SearchBar(
        text = "",
        onClick = { open() },
        modifier = modifier
            .focusRequester(effectiveFocus)
            // hasFocus, not isFocused: the focus target is the Surface inside SearchBar.
            .onFocusChanged { if (it.hasFocus) open() }
            .focusProperties { up = FocusRequester.Cancel },
    )
}
