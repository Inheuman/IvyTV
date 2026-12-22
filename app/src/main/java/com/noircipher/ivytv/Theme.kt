package com.noircipher.ivytv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme as M3Dark
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.darkColorScheme as TvDark

/**
 * Single source of truth for the app's colors.
 *
 * Compose for TV (androidx.tv.material3) and mobile Compose Material 3 are separate libraries
 * with separate ColorScheme types. Both must be provided — TV components read from the TV
 * theme, mobile components (OutlinedTextField, etc.) read from the mobile theme.
 * Mapping the TV scheme to the mobile one keeps the two in sync.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val tvColors = TvDark(
        primary = Color(0xFFBDBDBD),
        onPrimary = Color.Black,
        secondary = Color(0xFF9E9E9E),
        onSecondary = Color.Black,
        background = Color.Black,
        onBackground = Color.White,
        surface = Color.Black,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF1C1C1C),
        onSurfaceVariant = Color.Gray,
        border = Color.Gray,
    )

    val m3Colors = M3Dark(
        primary = Color(0xFFBDBDBD),
        onPrimary = Color.Black,
        secondary = Color(0xFF9E9E9E),
        onSecondary = Color.Black,
        background = Color.Black,
        onBackground = Color.White,
        surface = Color.Black,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF1C1C1C),
        onSurfaceVariant = Color.Gray,
        outline = Color.Gray,
        error = Color(0xFFBDBDBD),
        onError = Color.Black,
    )

    TvMaterialTheme(colorScheme = tvColors) {
        MaterialTheme(colorScheme = m3Colors) {
            content()
        }
    }
}
