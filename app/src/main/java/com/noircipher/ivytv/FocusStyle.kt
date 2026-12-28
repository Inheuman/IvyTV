package com.noircipher.ivytv

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api

/**
 * The app's one focus selector: a 2dp white ring around the item. The item's fill and content colour do NOT
 * change on focus (no white fill, no scale), so icons and text stay readable while focused.
 *
 * Every focusable control should use these instead of hand-rolling its own look.
 */
val FocusRingColor = Color.White
val FocusRingWidth = 2.dp

/** Border for a tv-material3 [androidx.tv.material3.Surface]: nothing at rest, the white ring when focused. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun focusRingBorder(shape: Shape) = ClickableSurfaceDefaults.border(
    border = Border.None,
    focusedBorder = Border(
        border = BorderStroke(FocusRingWidth, FocusRingColor),
        shape = shape,
    ),
)

/**
 * Colours for a tv-material3 Surface whose look doesn't change on focus (the ring does the work).
 * [focusedContainer] defaults to the resting container.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun focusRingColors(
    container: Color,
    content: Color = Color.White,
    focusedContainer: Color = container,
) = ClickableSurfaceDefaults.colors(
    containerColor = container,
    contentColor = content,
    focusedContainerColor = focusedContainer,
    focusedContentColor = content,
)

/** Pills, keys and list rows: filled white with black content while selected. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun pillColors(container: Color, content: Color = Color.White) = ClickableSurfaceDefaults.colors(
    containerColor = container,
    contentColor = content,
    focusedContainerColor = Color.White,
    focusedContentColor = Color.Black,
)
