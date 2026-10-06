package com.example.tviptv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Column 1: playlists, "+ Add playlist" and the Settings entry. */
@Composable
fun PlaylistColumn(
    playlists: List<Playlist>, active: Int, focusSettings: Boolean,
    onSelect: (Int) -> Unit, onAdd: () -> Unit, onOpenSettings: () -> Unit, onAskRemove: (Int) -> Unit
) {
    val activeFocus = remember { FocusRequester() }
    LazyColumn(Modifier.width(170.dp).fillMaxHeight().padding(12.dp).focusRestorer(activeFocus)) {
        itemsIndexed(playlists, key = { i, _ -> i }) { i, p ->
            Row2(
                p.name, i == active, null,
                onLong = { onAskRemove(i) },
                focusRequester = if (i == active) activeFocus else null,
                onClick = { if (i != active) onSelect(i) }
            )
        }
        item { Row2("+ Add playlist", false, null) { onAdd() } }
        item { Spacer(Modifier.height(8.dp)) }
        item { Row2("Settings", false, null, autoFocus = focusSettings) { onOpenSettings() } }
    }
}

/**
 * Column 2: the lists. Moving onto a list shows it at once (no OK needed).
 * Coming back from the channels always lands on the list that is showing, so the view never jumps.
 */
@Composable
fun ListsColumn(groupNames: List<String>, group: String, autoFocusSelected: Boolean, onSelect: (String) -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    LazyColumn(Modifier.width(200.dp).fillMaxHeight().padding(12.dp).focusRestorer(selectedFocus)) {
        items(groupNames, key = { it }) { g ->
            Row2(
                g, g == group, null,
                autoFocus = autoFocusSelected && g == group,
                onFocus = { onSelect(g) },
                focusRequester = if (g == group) selectedFocus else null
            ) { onSelect(g) }
        }
    }
}

/** Column 3: the channels of the shown list (plus the search box for the Search list). */
@Composable
fun ChannelsColumn(
    group: String, query: String, onQuery: (String) -> Unit, visible: List<Channel>, currentUrl: String,
    listState: LazyListState, focusCurrent: Boolean, onFocusDone: () -> Unit, onPick: (Channel) -> Unit
) {
    val currentFocus = remember { FocusRequester() }

    LaunchedEffect(focusCurrent, currentUrl, visible) {
        if (focusCurrent && visible.any { it.url == currentUrl }) {
            val i = visible.indexOfFirst { it.url == currentUrl }
            listState.scrollToItem(i)
            currentFocus.requestWhenReady()
            onFocusDone()
        }
    }

    Column(Modifier.width(360.dp).fillMaxHeight().padding(12.dp)) {
        if (group == "Search") {
            OutlinedTextField(
                query, onQuery, singleLine = true, label = { Text("Search channels") },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        }
        if (visible.isEmpty()) {
            Text(
                when (group) {
                    "Recent" -> "Nothing watched yet."
                    "Search" -> if (query.isBlank()) "Type to search." else "No matches."
                    else -> "Empty"
                },
                color = Color.Gray, modifier = Modifier.padding(12.dp)
            )
        }
        LazyColumn(state = listState) {
            items(visible, key = { it.url }) { ch ->
                Row2(
                    ch.name, ch.url == currentUrl, ch.logo,
                    autoFocus = false,
                    focusRequester = if (ch.url == currentUrl) currentFocus else null,
                    onClick = { onPick(ch) }
                )
            }
        }
    }
}

/** Column 4: the playing channel and the clock (top right). */
@Composable
fun RowScope.InfoColumn(current: Channel) {
    Box(Modifier.weight(1f).fillMaxHeight().padding(24.dp)) {
        ClockText(Modifier.align(Alignment.TopEnd))
        Column(Modifier.padding(top = 44.dp)) {
            Text(current.name, fontSize = 22.sp, maxLines = 2)
            Text(current.group, color = Color.Gray)
        }
    }
}
