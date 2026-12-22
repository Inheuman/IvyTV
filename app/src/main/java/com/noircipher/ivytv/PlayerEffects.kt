package com.noircipher.ivytv

import android.widget.Toast

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The player and everything that keeps it healthy: released when replaced,
 * paused while the app is in the background (jumps to live on return), and a
 * dropped stream — or no network yet right after start-up — is retried every
 * 3 s, up to 20 times.
 */
@Composable
fun rememberAppPlayer(): Pair<ExoPlayer, IntArray> {
    val ctx = LocalContext.current
    val player = remember { PlayerPool.take(ctx) }
    val retries = remember { intArrayOf(0) }

    DisposableEffect(player) { onDispose { player.release() } }

    DisposableEffect(player) {
        val handler = Handler(Looper.getMainLooper())
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // A bad certificate will not fix itself, so say why instead of retrying.
                val certificate = certificateMessage(error)
                if (certificate != null) {
                    Toast.makeText(ctx, certificate, Toast.LENGTH_LONG).show()
                    return
                }
                if (retries[0] < 20) {
                    retries[0]++
                    handler.postDelayed({ player.prepare() }, 3000)
                }
            }

            // A pending retry belongs to the previous channel; drop it on a switch.
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                handler.removeCallbacksAndMessages(null)
                retries[0] = 0
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retries[0] = 0
            }
        }
        player.addListener(listener)
        onDispose {
            handler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
        }
    }

    DisposableEffect(ctx, player) {
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        var resume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                resume = player.playWhenReady
                player.pause()
            } else if (event == Lifecycle.Event.ON_START && resume) {
                // Live jumps to the live edge; a movie carries on where it was.
                if (player.isCurrentMediaItemLive) player.seekToDefaultPosition()
                player.play()
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    return player to retries
}

/** Playback flags the UI reads. Backed by Compose state, so a change repaints the spinner and pause icon. */
@Stable
class PlayerUiState {
    var buffering by mutableStateOf(false)
    var playWhenReady by mutableStateOf(true)
}

/** Mirrors [player]'s buffering / play-pause flags into [PlayerUiState] for as long as [player] is in use. */
@Composable
fun rememberPlayerUiState(player: ExoPlayer): PlayerUiState {
    val state = remember(player) {
        PlayerUiState().also {
            it.buffering = player.playbackState == Player.STATE_BUFFERING
            it.playWhenReady = player.playWhenReady
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                state.buffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                state.playWhenReady = playWhenReady
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return state
}

/**
 * What the seek bar draws, sampled from the player. All times are ms inside the current window: for a live
 * stream with a rewind buffer (HLS/DASH) that is the buffer, with the live edge at the end; for on-demand
 * media it is the whole programme.
 */
@Stable
class PlaybackProgress {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)    // 0 = unknown
    var bufferedMs by mutableLongStateOf(0L)
    var behindLiveMs by mutableLongStateOf(0L)  // how far behind the live edge (live only)
    var seekable by mutableStateOf(false)
    var live by mutableStateOf(false)

    private val window = Timeline.Window()

    fun update(player: ExoPlayer) {
        val dur = player.duration
        val known = dur != C.TIME_UNSET && dur > 0
        seekable = known && player.isCurrentMediaItemSeekable
        live = player.isCurrentMediaItemLive || player.isCurrentMediaItemDynamic || !known
        durationMs = if (known) dur else 0L
        positionMs = if (known) player.currentPosition.coerceIn(0L, dur) else 0L
        bufferedMs = if (known) player.bufferedPosition.coerceIn(0L, dur) else 0L

        behindLiveMs = if (!live || !known) {
            0L
        } else {
            // A player that is "live" still sits a few segments behind the edge on purpose (the live target
            // offset), so measure against that rather than against the very end of the window.
            val offset = player.currentLiveOffset
            val timeline = player.currentTimeline
            val target = if (timeline.isEmpty) C.TIME_UNSET else
                timeline.getWindow(player.currentMediaItemIndex, window).liveConfiguration?.targetOffsetMs ?: C.TIME_UNSET
            if (offset != C.TIME_UNSET && target != C.TIME_UNSET) (offset - target).coerceAtLeast(0L)
            else (dur - positionMs).coerceAtLeast(0L)
        }
    }
}

/** Samples [player] four times a second, but only while [active] (the controls are on screen). */
@Composable
fun rememberPlaybackProgress(player: ExoPlayer, active: Boolean): PlaybackProgress {
    val progress = remember(player) { PlaybackProgress() }
    LaunchedEffect(player, active) {
        if (!active) return@LaunchedEffect
        while (true) {
            progress.update(player)
            delay(250)
        }
    }
    return progress
}

/**
 * Keeps the "Recently Watched" row on the TV home screen current.
 *
 * Debounced: the effect is keyed on [recent], so a rapid channel sweep cancels
 * the previous pending write instead of queueing dozens of TvProvider calls.
 * Everything is wrapped in runCatching — a failed insert never crashes the app.
 */
@Composable
fun HomeRowsEffect(channels: List<Channel>, recent: List<String>) {
    val ctx = LocalContext.current

    LaunchedEffect(recent) {
        delay(6000)
        withContext(Dispatchers.IO) {
            runCatching {
                val byUrl = channels.associateBy { it.url }
                val list = recent.mapNotNull { byUrl[it] }.take(20)
                HomeChannels.sync(ctx, "recent", "Recently Watched", list)
            }
        }
    }
}
