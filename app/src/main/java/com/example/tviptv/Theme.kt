package com.example.tviptv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Black, white and greys only. Pure white is used for text and icons, never for backgrounds. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFBDBDBD), onPrimary = Color.Black,
            secondary = Color(0xFF9E9E9E), onSecondary = Color.Black,
            background = Color.Black, onBackground = Color.White,
            surface = Color.Black, onSurface = Color.White,
            surfaceVariant = Color(0xFF1C1C1C), onSurfaceVariant = Color.Gray,
            outline = Color.Gray,
            error = Color(0xFFBDBDBD), onError = Color.Black
        ),
        content = content
    )
}
