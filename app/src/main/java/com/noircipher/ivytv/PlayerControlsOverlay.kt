package com.noircipher.ivytv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import kotlinx.coroutines.delay

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    paused: Boolean,
    onBackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
) {
    val playPauseFocus = remember { FocusRequester() }

    // Delay matches the enter animation so the Surface is laid out
    // and focusable before we try to grab focus.
    LaunchedEffect(visible) {
        if (visible) {
            delay(250)
            runCatching { playPauseFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 250)),
        exit = fadeOut(animationSpec = tween(durationMillis = 300)),
    ) {
        Box(Modifier.fillMaxSize()) {
            // Invisible focusable backdrop so the first D-pad press always has
            // a target even before the Play/Pause button is ready.
            Box(
                Modifier
                    .fillMaxSize()
                    .focusable()
            )

            Surface(
                onClick = onBackClick,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = focusRingColors(container = Color(0xCC1C1C1C)),
                border = focusRingBorder(RoundedCornerShape(50)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(24.dp)
                    .size(48.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.ArrowBack,
                        contentDescription = "Back to navigation",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Surface(
                onClick = onPlayPauseClick,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = focusRingColors(container = Color(0xAA000000)),
                border = focusRingBorder(RoundedCornerShape(50)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(72.dp)
                    .focusRequester(playPauseFocus),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (paused) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "Play",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .width(8.dp)
                                    .height(32.dp)
                                    .background(Color.White, RoundedCornerShape(2.dp)),
                            )
                            Box(
                                Modifier
                                    .width(8.dp)
                                    .height(32.dp)
                                    .background(Color.White, RoundedCornerShape(2.dp)),
                            )
                        }
                    }
                }
            }
        }
    }
}
