package com.noircipher.ivytv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale

/** A panel for choosing the audio track and subtitles of the stream that is playing. Back closes it. */
@Composable
fun TrackPicker(player: Player, onClose: () -> Unit) {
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

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .width(420.dp)
                .heightIn(max = 440.dp)
                .background(Surface1, RoundedCornerShape(Corner.Large))
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            var focusGiven = false
            for ((type, title) in listOf(C.TRACK_TYPE_AUDIO to "Audio", C.TRACK_TYPE_TEXT to "Subtitles")) {
                Text(title, fontSize = TextSize.Title, color = Color.White, modifier = Modifier.padding(vertical = 8.dp))
                val textOff = C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes
                if (type == C.TRACK_TYPE_TEXT) {
                    val first = !focusGiven
                    focusGiven = true
                    Row2("Off", textOff, autoFocus = first, fillWidth = true) { subtitlesOff() }
                }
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
                            .ifEmpty { "Track $number" }
                        val selected = group.isTrackSelected(i) && !(type == C.TRACK_TYPE_TEXT && textOff)
                        val first = !focusGiven
                        focusGiven = true
                        Row2(if (selected) "✓  $name" else name, selected, autoFocus = first, fillWidth = true) {
                            choose(group, i)
                        }
                    }
                }
                if (number == 0) Text("None in this stream", fontSize = TextSize.Label, color = Color(0xFFAAAAAA))
            }
        }
    }
}
