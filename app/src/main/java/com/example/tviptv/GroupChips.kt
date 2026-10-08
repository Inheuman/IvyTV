package com.example.tviptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/**
 * Top row of group chips: All, Favorites, Recent, Search, then each group from the playlist.
 * Focus moves horizontally through the chips, one per category. Selecting a chip changes
 * the channel list shown in the rail below.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun GroupChips(
    groupNames: List<String>,
    group: String,
    favCount: Int,
    onSelect: (String) -> Unit,
    firstChipFocus: FocusRequester,
    onAnyFocus: () -> Unit
) {
    val listState = rememberLazyListState()

    // Scroll the selected chip into view when it changes (e.g. after zapping via CH+/CH-).
    LaunchedEffect(group) {
        val i = groupNames.indexOf(group)
        if (i >= 0) listState.animateScrollToItem(i)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xE6000000), Color.Transparent)))
    ) {
        LazyRow(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 16.dp)
                .focusRestorer(firstChipFocus),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(groupNames, key = { it }) { g ->
                val label = when (g) {
                    "Favorites" -> "★ Favorites ($favCount)"
                    else -> g
                }
                val selected = g == group
                GroupChip(
                    label = label,
                    selected = selected,
                    onFocus = onAnyFocus,
                    onClick = { onSelect(g) },
                    focusRequester = if (g == group) firstChipFocus else null
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun GroupChip(
    label: String,
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    focusRequester: FocusRequester?
) {
    val colors = ClickableSurfaceDefaults.colors(
        containerColor = if (selected) Color.White else Color(0x33FFFFFF),
        contentColor = if (selected) Color.Black else Color.White,
        focusedContainerColor = Color.White,
        focusedContentColor = Color.Black,
    )
    val shape = RoundedCornerShape(50)

    Surface(
        onClick = onClick,
        colors = colors,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { if (it.isFocused) onFocus() }
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}
