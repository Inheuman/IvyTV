package com.noircipher.ivytv

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.res.stringResource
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
    val ContentPadding = 24.dp
    val IconSize = 22.dp
    val IconGap = 16.dp
    val FontSize = TextSize.Title
}

/** The bar itself: icon + the typed [text], or the placeholder while [text] is empty. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchBar(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    placeholder: String = "",
) {
val shape = RoundedCornerShape(50)
val placeholderText = if (placeholder.isEmpty()) stringResource(R.string.search_placeholder) else placeholder
val searchLabel = stringResource(R.string.top_search)
    Surface(
    onClick = onClick,
    shape = ClickableSurfaceDefaults.shape(shape),
    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    colors = pillColors(Surface1),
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
                contentDescription = searchLabel,
                tint = TextSecondary,
                modifier = Modifier.size(SearchBarSpec.IconSize),
            )
            Spacer(Modifier.width(SearchBarSpec.IconGap))
            Text(
                text = if (text.isEmpty()) placeholderText else text,
                color = if (text.isEmpty()) TextSecondary else tint,
                fontSize = SearchBarSpec.FontSize,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the one search bar shares with the search screen. */
@Stable
class SearchState(val query: MutableState<String>) {
    val barFocus = FocusRequester()
    val keyboardFocus = FocusRequester()

    // Filled in by the search screen while it is open.
    var listening by mutableStateOf(false)
    var onVoice: () -> Unit = {}
    var onTyping: (KeyEvent) -> Boolean = { false }
}

/**
 * The only search bar. It is drawn above both the navigation UI and the search screen and never moves or gets
 * rebuilt, so focus and colour stay put while the screen behind it changes.
 */
@Composable
fun SharedSearchBar(state: SearchState, navOpen: Boolean, searchOpen: Boolean, onOpenSearch: () -> Unit) {
    val scope = rememberCoroutineScope()
    SearchBar(
        text = if (searchOpen) state.query.value else "",
        placeholder = when {
            !searchOpen -> stringResource(R.string.search_placeholder)
            state.listening -> stringResource(R.string.search_listening)
            else -> stringResource(R.string.search_speak)
        },
        onClick = { if (searchOpen) state.onVoice() else onOpenSearch() },
        modifier = Modifier
            .focusRequester(state.barFocus)
            .onFocusChanged {
                // hasFocus, not isFocused: the focus target is the Surface inside SearchBar.
                if (it.hasFocus && navOpen && !searchOpen) {
                    scope.launch {
                        // Let the focus move finish before the navigation UI is torn down.
                        withFrameNanos { }
                        onOpenSearch()
                    }
                }
            }
            .focusProperties {
                canFocus = navOpen || searchOpen
                up = FocusRequester.Cancel
                if (searchOpen) {
                    left = FocusRequester.Cancel
                    right = FocusRequester.Cancel
                    down = state.keyboardFocus
                }
            }
            .onPreviewKeyEvent { searchOpen && state.onTyping(it) },
    )
}
