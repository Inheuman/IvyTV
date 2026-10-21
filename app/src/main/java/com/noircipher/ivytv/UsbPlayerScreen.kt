package com.noircipher.ivytv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.util.Locale

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private val SLEEP_MINUTES = listOf(0, 15, 30, 60, 90)
private val ASPECTS = listOf("Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT, "Zoom" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL)
private const val SKIP_MS = 10_000L

private fun speedLabel(s: Float) = (if (s % 1f == 0f) s.toInt().toString() else s.toString().trimEnd('0')) + "x"

private fun trackLabel(g: Tracks.Group, i: Int): String {
    val f = g.getTrackFormat(0)
    val lang = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotBlank() }
    return f.label ?: lang ?: "Track ${i + 1}"
}

/** Subtitle files next to [media] whose name starts with the media's name ("Movie.en.srt" for "Movie.mkv"). */
private fun sidecarSubtitles(media: UsbEntry, folder: List<UsbEntry>): List<MediaItem.SubtitleConfiguration> {
    val base = media.name.substringBeforeLast('.')
    return folder.filter { !it.isDir && isSubtitleName(it.name) && it.name.startsWith(base, ignoreCase = true) }
        .map { s ->
            val tag = s.name.substringBeforeLast('.').removePrefix(base).trim('.', ' ', '_', '-')
            val mime = when (extensionOf(s.name)) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            MediaItem.SubtitleConfiguration.Builder(s.uri)
                .setMimeType(mime)
                .setLanguage(tag.ifEmpty { null })
                .setLabel(tag.ifEmpty { "Subtitles" })
                .build()
        }
}

@Composable
private fun UsbVideoSurface(exo: ExoPlayer, resizeMode: Int) {
    AndroidView(
        factory = {
            PlayerView(it).apply {
                useController = false
                player = exo
            }
        },
        update = {
            it.player = exo
            it.resizeMode = resizeMode
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Plays [request] with the offline controls. Uses its own player and its own equalizer, never the IPTV ones. */
@Composable
fun UsbPlayerScreen(request: UsbPlayRequest, prefs: android.content.SharedPreferences, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val handle = remember {
        UsbEqualizer.load(prefs)
        UsbAudioDelay.load(prefs)
        buildUsbPlayer(ctx.applicationContext)
    }
    val player = handle.player
    val byId = remember(request) { request.queue.associateBy { it.nodeId } }

    fun saveResume() {
        val e = player.currentMediaItem?.mediaId?.let { byId[it] } ?: return
        UsbResume.put(prefs, e.key, player.currentPosition, player.duration.takeIf { it != C.TIME_UNSET } ?: 0L)
    }

    var currentIndex by remember { mutableIntStateOf(request.start) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var error by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var shuffle by remember { mutableStateOf(false) }
    var aspect by remember { mutableIntStateOf(0) }
    var subIndex by remember { mutableIntStateOf(-1) }
    var sleepMin by remember { mutableIntStateOf(0) }
    var eqOn by remember { mutableStateOf(UsbEqualizer.on) }
    var gains by remember { mutableStateOf(UsbEqualizer.gains.copyOf()) }
    var delayMs by remember { mutableIntStateOf(UsbAudioDelay.ms) }
    var panelOpen by remember { mutableStateOf(false) }

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val ui = rememberPlayerUiState(player)
    val progress = rememberPlaybackProgress(player, active = controlsVisible)

    // Queue the folder's files, start on the picked one, and pick up where it was left.
    LaunchedEffect(player) {
        val items = request.queue.map { e ->
            MediaItem.Builder()
                .setUri(e.uri)
                .setMediaId(e.nodeId)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(e.name.substringBeforeLast('.')).build())
                .setSubtitleConfigurations(sidecarSubtitles(e, request.folderFiles))
                .build()
        }
        val startEntry = request.queue[request.start]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        player.setMediaItems(items, request.start, UsbResume.get(prefs, startEntry.key))
        player.prepare()
        player.playWhenReady = true
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlayerError(e: PlaybackException) { error = "Can't play this file" }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                error = null
                currentIndex = player.currentMediaItemIndex
                subIndex = -1
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                // Moving on to another file resumes it too; a repeated or restarted one starts from the top.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    val e = item?.mediaId?.let { byId[it] }
                    val saved = e?.let { UsbResume.get(prefs, it.key) } ?: 0L
                    if (saved > 0L) player.seekTo(saved)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) controlsVisible = true
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    // Keep the resume position fresh, and save it when leaving.
    LaunchedEffect(player) {
        while (true) {
            delay(5000)
            saveResume()
        }
    }
    DisposableEffect(player) {
        val lifecycle = (ctx as? androidx.activity.ComponentActivity)?.lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) { saveResume(); player.pause() }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            saveResume()
            handle.release()
        }
    }

    LaunchedEffect(sleepMin) {
        if (sleepMin > 0) {
            delay(sleepMin * 60_000L)
            player.pause()
            sleepMin = 0
        }
    }

    fun setPlaying(play: Boolean) {
        if (play) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        } else player.pause()
        lastInteraction = System.currentTimeMillis()
    }
    fun toggle() = setPlaying(!player.playWhenReady)
    fun skip(ms: Long) {
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0L, dur))
        lastInteraction = System.currentTimeMillis()
    }

    // Controls: stay up while paused or while a panel is open, otherwise hide after a few seconds.
    LaunchedEffect(ui.playWhenReady, panelOpen) { if (!ui.playWhenReady && !panelOpen) controlsVisible = true }
    LaunchedEffect(controlsVisible, lastInteraction, ui.playWhenReady, panelOpen) {
        if (controlsVisible && ui.playWhenReady && !panelOpen) {
            delay(4000L)
            controlsVisible = false
        }
    }
    LaunchedEffect(controlsVisible) { if (controlsVisible) lastInteraction = System.currentTimeMillis() }

    val root = remember { FocusRequester() }
    LaunchedEffect(controlsVisible, panelOpen) { if (!controlsVisible && !panelOpen) root.requestWhenReady() }

    BackHandler {
        when {
            panelOpen -> panelOpen = false
            controlsVisible && ui.playWhenReady -> controlsVisible = false
            else -> onExit()
        }
    }

    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val audioSel = audioGroups.indexOfFirst { it.isSelected }

    fun applySubtitle(i: Int) {
        subIndex = i
        val b = player.trackSelectionParameters.buildUpon()
        if (i < 0 || i >= textGroups.size) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            b.setOverrideForType(TrackSelectionOverride(textGroups[i].mediaTrackGroup, 0))
        }
        player.trackSelectionParameters = b.build()
    }

    val entry = request.queue.getOrNull(currentIndex)
    val options = listOf(
        OfflineOption("Speed", speedLabel(speed)) {
            speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
            player.setPlaybackSpeed(speed)
        },
        OfflineOption("Audio", if (audioSel >= 0) trackLabel(audioGroups[audioSel], audioSel) else "—") {
            if (audioGroups.size > 1) {
                val next = (audioSel + 1) % audioGroups.size
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(audioGroups[next].mediaTrackGroup, 0)).build()
            }
        },
        OfflineOption(
            "Subtitles",
            when {
                textGroups.isEmpty() -> "None found"
                subIndex < 0 -> "Off"
                else -> trackLabel(textGroups[subIndex.coerceAtMost(textGroups.lastIndex)], subIndex)
            }
        ) {
            if (textGroups.isNotEmpty()) applySubtitle(if (subIndex + 1 >= textGroups.size) -1 else subIndex + 1)
        },
        OfflineOption("Aspect", ASPECTS[aspect].first) { aspect = (aspect + 1) % ASPECTS.size },
        OfflineOption(
            "Repeat",
            when (repeat) { Player.REPEAT_MODE_ONE -> "One"; Player.REPEAT_MODE_ALL -> "All"; else -> "Off" }
        ) {
            repeat = when (repeat) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            player.repeatMode = repeat
        },
        OfflineOption("Shuffle", if (shuffle) "On" else "Off") {
            shuffle = !shuffle
            player.shuffleModeEnabled = shuffle
        },
        OfflineOption("Sleep", if (sleepMin == 0) "Off" else "$sleepMin min") {
            sleepMin = SLEEP_MINUTES[(SLEEP_MINUTES.indexOf(sleepMin) + 1) % SLEEP_MINUTES.size]
        },
        OfflineOption("Equalizer", if (eqOn) "On" else "Off") { panelOpen = true; controlsVisible = true },
        OfflineOption("Files", "") { onExit() },
    )

    val hasPrev = player.hasPreviousMediaItem() || repeat != Player.REPEAT_MODE_OFF
    val hasNext = player.hasNextMediaItem() || repeat != Player.REPEAT_MODE_OFF

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { e ->
                val kc = e.nativeKeyEvent.keyCode
                if (kc == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || kc == KeyEvent.KEYCODE_MEDIA_PLAY ||
                    kc == KeyEvent.KEYCODE_MEDIA_PAUSE || kc == KeyEvent.KEYCODE_HEADSETHOOK
                ) {
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        when (kc) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> setPlaying(true)
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> setPlaying(false)
                            else -> toggle()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                when (kc) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> { if (e.type == KeyEventType.KeyDown && player.hasNextMediaItem()) player.seekToNextMediaItem(); return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (e.type == KeyEventType.KeyDown) player.seekToPreviousMediaItem(); return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (e.type == KeyEventType.KeyDown) skip(SKIP_MS); return@onPreviewKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> { if (e.type == KeyEventType.KeyDown) skip(-SKIP_MS); return@onPreviewKeyEvent true }
                }
                if (e.type != KeyEventType.KeyDown || panelOpen) return@onPreviewKeyEvent false
                val isOk = kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER
                if (!controlsVisible) {
                    when {
                        isOk -> { if (e.nativeKeyEvent.repeatCount == 0) toggle(); true }
                        kc == KeyEvent.KEYCODE_DPAD_LEFT -> { skip(-SKIP_MS); controlsVisible = true; true }
                        kc == KeyEvent.KEYCODE_DPAD_RIGHT -> { skip(SKIP_MS); controlsVisible = true; true }
                        kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_DOWN -> { controlsVisible = true; true }
                        else -> false
                    }
                } else {
                    lastInteraction = System.currentTimeMillis()
                    false
                }
            }
            .focusRequester(root)
            .focusable()
    ) {
        UsbVideoSurface(player, ASPECTS[aspect].second)
        BufferingOverlay(visible = ui.buffering)

        error?.let {
            Text(it, color = Color.White, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center))
        }

        PlayerControlsOverlay(
            visible = controlsVisible,
            paused = !ui.playWhenReady,
            progress = progress,
            onBackClick = { onExit() },
            onPlayPauseClick = { toggle() },
            onSeekTo = { ms -> player.seekTo(ms); lastInteraction = System.currentTimeMillis() },
            onGoLive = {},
            offline = OfflineControls(
                title = entry?.name?.substringBeforeLast('.') ?: "",
                hasPrev = hasPrev,
                hasNext = hasNext,
                onPrev = {
                    // Like most players: within the first seconds go to the previous file, otherwise restart this one.
                    if (player.currentPosition > 4000 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem()
                },
                onNext = { if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.seekTo(0, 0L) },
                onRewind = { skip(-SKIP_MS) },
                onForward = { skip(SKIP_MS) },
                options = options,
            ),
        )

        if (panelOpen) {
            UsbEqPanel(
                eqOn = eqOn,
                gains = gains,
                delayMs = delayMs,
                onToggle = {
                    eqOn = !eqOn
                    UsbEqualizer.update(eqOn, gains); UsbEqualizer.save(prefs)
                },
                onGains = {
                    gains = it
                    UsbEqualizer.update(eqOn, gains); UsbEqualizer.save(prefs)
                },
                onDelayStep = { d ->
                    delayMs = (delayMs + d * 10).coerceIn(-500, 500)
                    UsbAudioDelay.ms = delayMs; UsbAudioDelay.save(prefs)
                },
                onDelayReset = {
                    delayMs = 0
                    UsbAudioDelay.ms = 0; UsbAudioDelay.save(prefs)
                },
                onClose = { panelOpen = false },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** The equalizer of the external-storage player. Not the IPTV equalizer: it has its own bands and on/off. */
@Composable
private fun UsbEqPanel(
    eqOn: Boolean, gains: FloatArray, delayMs: Int,
    onToggle: () -> Unit, onGains: (FloatArray) -> Unit,
    onDelayStep: (Int) -> Unit, onDelayReset: () -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .fillMaxHeight(0.82f)
            .background(Color(0xF2000000))
            .padding(horizontal = 48.dp, vertical = 24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("Equalizer — external media", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(bottom = 12.dp))
        EqualizerView(eqOn, gains, onToggle = onToggle, onGains = onGains, onBack = onClose)
        AdjustRow(
            "◀  Audio sync delay: ${if (delayMs > 0) "+$delayMs" else "$delayMs"} ms  ▶",
            onStep = onDelayStep,
            onReset = onDelayReset,
        )
        Hint("Audio delay: ◀ ▶ changes it in 10 ms steps, OK resets. These settings only affect media from external storage.")
    }
}
