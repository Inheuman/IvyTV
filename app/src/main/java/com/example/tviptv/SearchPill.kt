package com.example.tviptv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

private val CardColor = Color(0xFF0D0D0D)

/**
 * Search pill that sits at the centre of the top bar.
 *
 * Behaviour:
 *  - On focus → fires [onOpenSearch] immediately (no OK press required).
 *  - Down → moves to the channel rail (handled by the caller via the
 *    focus-fallback spec, since the pill's target card is dynamic).
 *  - Left / Right / Up → do nothing (trapped).
 *
 * Focus never returns here on its own — after the overlay closes, focus
 * is explicitly restored to the first visible channel card so the pill
 * doesn't re-trigger.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchPill(
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(50)
    val internalFocus = remember { FocusRequester() }
    val effectiveFocus = focusRequester ?: internalFocus
    var triggered by remember { mutableStateOf(false) }

    // Guard: only fire once per focus session.
    LaunchedEffect(Unit) {
        // reset the trigger flag when the composable re-enters the tree
        triggered = false
    }

    Surface(
        onClick = { /* handled on focus — click is a no-op but keeps Surface happy */ },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = CardColor,
            contentColor = Color.White,
            focusedContainerColor = CardColor,
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = shape
            )
        ),
        modifier = modifier
            .width(360.dp)
            .height(48.dp)
            .focusRequester(effectiveFocus)
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = FocusRequester.Cancel
                down = FocusRequester.Cancel  // caller overrides via explicit fallback
            }
            .onFocusChanged { state ->
                if (state.isFocused && !triggered) {
                    triggered = true
                    onOpenSearch()
                }
                if (!state.isFocused) {
                    triggered = false
                }
            }
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = "Search",
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Search channels…",
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                color = Color.White.copy(alpha = 0.6f),
                style = TextStyle()
            )
        }
    }
}
