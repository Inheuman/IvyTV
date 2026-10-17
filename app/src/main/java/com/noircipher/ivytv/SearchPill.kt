package com.noircipher.ivytv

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
import kotlinx.coroutines.delay

private val SearchPillColor = Color(0xFF0D0D0D)

/**
 * Search pill at the centre of the top bar.
 *
 * Behaviour:
 *  - On focus → fires [onOpenSearch] (after a 200 ms guard window so the
 *    initial nav-UI focus assignment doesn't accidentally trigger it).
 *  - Up → cancelled; nothing is above the pill.
 *  - Down / Left / Right → propagate normally so the channel rail can
 *    receive focus when the user presses Down.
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

    // Guard: don't fire on the very first focus assignment when the nav UI
    // opens. The channel rail claims focus in ~150 ms; after 200 ms any focus
    // arriving here is a deliberate user action.
    var guardArmed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(200)
        guardArmed = true
    }

    Surface(
        onClick = { /* handled on focus */ },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = SearchPillColor,
            contentColor = Color.White,
            focusedContainerColor = SearchPillColor,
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
                // Only cancel Up — nothing lives above the pill.
                // Down is intentionally left open so the channel rail can
                // receive focus when the user presses Down.
                up = FocusRequester.Cancel
            }
            .onFocusChanged { state ->
                if (state.isFocused && guardArmed && !triggered) {
                    triggered = true
                    onOpenSearch()
                }
                if (!state.isFocused) triggered = false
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
