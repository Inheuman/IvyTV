package com.noircipher.ivytv

import android.os.SystemClock
import android.content.Context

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
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        var played = false      // this channel has shown video at least once
        var liveStream = false
        var seeking = false
        var stalledAt = 0L

        val reconnect = object : Runnable {
            override fun run() {
                // Don't use the network while the app is in the background.
                if (lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false) {
                    handler.postDelayed(this, 3000)
                    return
                }
                when (player.playbackState) {
                    Player.STATE_IDLE -> player.prepare()
                    Player.STATE_ENDED -> {
                        player.stop()
                        player.seekToDefaultPosition()
                        player.prepare()
                    }
                    else -> Unit
                }
            }
        }

        // Keeps trying until the channel is changed: often at first, then less often.
        // The viewer is told by the playback error banner (PlayerUiState.error), not by a toast.
        fun scheduleReconnect() {
            handler.removeCallbacks(reconnect)
            retries[0]++
            val wait = when {
                retries[0] <= 10 -> 3_000L
                retries[0] <= 20 -> 10_000L
                else -> 30_000L
            }
            handler.postDelayed(reconnect, wait)
        }

        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // A bad certificate will not fix itself, so say why instead of retrying.
                if (certificateMessage(error) != null) return
                // The old position no longer exists on the server: only the live point can play.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && retries[0] < 3) {
                    retries[0]++
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                if (stayAtLive(ctx) && player.isCurrentMediaItemLive) player.seekToDefaultPosition()
                // The seek that led here is over; a reconnect starts from a clean state.
                seeking = false
                scheduleReconnect()
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                handler.removeCallbacksAndMessages(null)
                retries[0] = 0
                played = false
                liveStream = false
                seeking = false
                stalledAt = 0L
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    seeking = true
                    stalledAt = 0L
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING ->
                        if (played && !seeking && player.playWhenReady) stalledAt = SystemClock.elapsedRealtime()
                    Player.STATE_READY -> {
                        retries[0] = 0
                        if (!played) {
                            liveStream = player.isCurrentMediaItemLive || player.duration == C.TIME_UNSET
                        } else if (stalledAt > 0L && SystemClock.elapsedRealtime() - stalledAt > 10_000L &&
                            stayAtLive(ctx) && player.isCurrentMediaItemLive
                        ) {
                            player.seekToDefaultPosition()
                        }
                        played = true
                        seeking = false
                        stalledAt = 0L
                    }
                    // A live stream should never finish, so the server dropped it.
                    Player.STATE_ENDED -> if (liveStream) scheduleReconnect()
                    else -> Unit
                }
            }
        }
        player.addListener(listener)
        onDispose {
            handler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
        }
    }

    // Leaving the app pauses; returning carries on unless the viewer had paused.
    DisposableEffect(ctx, player) {
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        var resume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                resume = player.playWhenReady
                player.pause()
            } else if (event == Lifecycle.Event.ON_START && resume) {
                // Live jumps to the live edge; a movie carries on where it was.
                if (stayAtLive(ctx) && player.isCurrentMediaItemLive) player.seekToDefaultPosition()
                player.play()
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    return player to retries
}

/** The "Stay at live" setting. */
private fun stayAtLive(ctx: Context): Boolean =
    ctx.getSharedPreferences(Keys.FILE, Context.MODE_PRIVATE).stayLive

/** Playback flags the UI reads. Backed by Compose state, so a change repaints the spinner, the pause icon and the error banner. */
@Stable
class PlayerUiState {
    var buffering by mutableStateOf(false)
    var playWhenReady by mutableStateOf(true)
    /** Why the stream failed, in one line, while it is failing; null whenever it is not. */
    var error by mutableStateOf<String?>(null)
}

/** One line on why a stream failed, for the playback error banner. The reason a viewer can act on, not an error name. */
internal fun failureDetail(ctx: Context, error: PlaybackException): String = certificateMessage(error) ?: when {
    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> ctx.getString(R.string.play_error_http)
    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT -> ctx.getString(R.string.play_error_network)
    error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> ctx.getString(R.string.play_error_not_found)
    error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
        ctx.getString(R.string.play_error_not_a_stream)
    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED -> ctx.getString(R.string.play_error_format)
    else -> ctx.getString(R.string.play_error_unknown)
}

/**
 * Mirrors [player]'s buffering, play-pause and error flags into [PlayerUiState] for as long as [player] is in use.
 *  While [active] — the controls are on screen — the flags are also re-read a few times a second, so the
 *  play/pause button can never stay out of step with the video if a player event went missing.
 */
@Composable
fun rememberPlayerUiState(player: ExoPlayer, active: Boolean = false): PlayerUiState {
    val ctx = LocalContext.current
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
                if (playbackState == Player.STATE_READY) state.error = null
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                state.playWhenReady = playWhenReady
            }

            override fun onPlayerError(error: PlaybackException) {
                state.error = failureDetail(ctx, error)
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                state.error = null
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    if (active) {
        LaunchedEffect(player, active) {
            while (true) {
                state.playWhenReady = player.playWhenReady
                state.buffering = player.playbackState == Player.STATE_BUFFERING
                delay(500)
            }
        }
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
fun HomeRowsEffect(table: ChannelTable, recent: List<String>) {
    val ctx = LocalContext.current

    LaunchedEffect(table, recent) {
        delay(6000)
        withContext(Dispatchers.IO) {
            runCatching {
                // Only these few channels are copied out of the table.
                val list = table.withLinks(recent).window(0, 20)
                HomeChannels.sync(ctx, "recent", ctx.getString(R.string.home_row_recent), list)
            }
        }
    }
}
