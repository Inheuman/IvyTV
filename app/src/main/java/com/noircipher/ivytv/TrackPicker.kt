package com.noircipher.ivytv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale

/** One selectable row of the track picker. */
private class TrackRow(val label: String, val selected: Boolean, val choose: () -> Unit)

/**
 * A panel for choosing one kind of track of the stream that is playing: its audio, or its subtitles.
 * Back closes it. It is drawn like every other dialog of the app, and the D-pad cannot leave it.
 */
@Composable
fun TrackPicker(player: Player, type: Int, onClose: () -> Unit) {
    BackHandler { onClose() }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    var parameters by remember(player) { mutableStateOf(player.trackSelectionParameters) }

    // Live streams can add or drop tracks while the panel is open.
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    fun choose(group: Tracks.Group, index: Int) {
        parameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(group.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            .build()
        player.trackSelectionParameters = parameters
        onClose()
    }

    fun subtitlesOff() {
        parameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        player.trackSelectionParameters = parameters
        onClose()
    }

    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusWhenAttached() }
    val subtitles = type == C.TRACK_TYPE_TEXT
    val offLabel = stringResource(R.string.tracks_off)
    val noneLabel = stringResource(R.string.tracks_none)
    val trackLabel = stringResource(R.string.tracks_track)
    val textOff = C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes

    // The rows: for subtitles, "Off" first; then one row per track. With no track at all, the list is empty and
    // the panel says so instead.
    val rows = remember(tracks, parameters, subtitles, offLabel, noneLabel, trackLabel) {
        val list = mutableListOf<TrackRow>()
        if (subtitles) list += TrackRow(offLabel, selected = textOff) { subtitlesOff() }
        var number = 0
        for (group in tracks.groups.filter { it.type == type }) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                number++
                val format = group.getTrackFormat(i)
                val language = format.language
                    ?.takeIf { it != "und" }
                    ?.let { Locale.forLanguageTag(it).displayLanguage }
                val name = listOfNotNull(format.label, language).distinct().joinToString(" · ")
                    .ifEmpty { String.format(trackLabel, number) }
                val selected = group.isTrackSelected(i) && !(subtitles && textOff)
                list += TrackRow(name, selected) { choose(group, i) }
            }
        }
        list
    }

    AppDialog(stringResource(if (subtitles) R.string.tracks_subtitles else R.string.tracks_audio), width = 480.dp) {
        Column(
            Modifier
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState())
                .padding(top = Space.M),
            verticalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            if (rows.isEmpty()) {
                androidx.tv.material3.Text(noneLabel, fontSize = TextSize.Label, color = TextSecondary)
            }
            rows.forEachIndexed { index, row ->
                // Up on the first row and Down on the last go nowhere, so focus stays in the dialog.
                val edge = Modifier.focusProperties {
                    left = FocusRequester.Cancel
                    right = FocusRequester.Cancel
                    if (index == 0) up = FocusRequester.Cancel
                    if (index == rows.lastIndex) down = FocusRequester.Cancel
                }
                DialogButton(
                    if (row.selected) "✓  ${row.label}" else row.label,
                    row.choose,
                    Modifier
                        .fillMaxWidth()
                        .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                        .then(edge),
                )
            }
        }
    }
}
