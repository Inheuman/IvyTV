package com.noircipher.ivytv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme as M3Dark
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.ProvideTextStyle as TvProvideTextStyle
import androidx.tv.material3.Typography as TvTypography
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.darkColorScheme as TvDark

/** Roboto, the typeface of YouTube on Android TV. One variable file covers every weight. */
@OptIn(ExperimentalTextApi::class)
val Roboto = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(R.font.roboto, weight = it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    }
)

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

    val tv = TvTypography()
    val m3 = Typography()
    val tvType = tv.copy(
        displayLarge = tv.displayLarge.copy(fontFamily = Roboto),
        displayMedium = tv.displayMedium.copy(fontFamily = Roboto),
        displaySmall = tv.displaySmall.copy(fontFamily = Roboto),
        headlineLarge = tv.headlineLarge.copy(fontFamily = Roboto),
        headlineMedium = tv.headlineMedium.copy(fontFamily = Roboto),
        headlineSmall = tv.headlineSmall.copy(fontFamily = Roboto),
        titleLarge = tv.titleLarge.copy(fontFamily = Roboto),
        titleMedium = tv.titleMedium.copy(fontFamily = Roboto),
        titleSmall = tv.titleSmall.copy(fontFamily = Roboto),
        bodyLarge = tv.bodyLarge.copy(fontFamily = Roboto),
        bodyMedium = tv.bodyMedium.copy(fontFamily = Roboto),
        bodySmall = tv.bodySmall.copy(fontFamily = Roboto),
        labelLarge = tv.labelLarge.copy(fontFamily = Roboto),
        labelMedium = tv.labelMedium.copy(fontFamily = Roboto),
        labelSmall = tv.labelSmall.copy(fontFamily = Roboto),
    )
    val m3Type = m3.copy(
        displayLarge = m3.displayLarge.copy(fontFamily = Roboto),
        displayMedium = m3.displayMedium.copy(fontFamily = Roboto),
        displaySmall = m3.displaySmall.copy(fontFamily = Roboto),
        headlineLarge = m3.headlineLarge.copy(fontFamily = Roboto),
        headlineMedium = m3.headlineMedium.copy(fontFamily = Roboto),
        headlineSmall = m3.headlineSmall.copy(fontFamily = Roboto),
        titleLarge = m3.titleLarge.copy(fontFamily = Roboto),
        titleMedium = m3.titleMedium.copy(fontFamily = Roboto),
        titleSmall = m3.titleSmall.copy(fontFamily = Roboto),
        bodyLarge = m3.bodyLarge.copy(fontFamily = Roboto),
        bodyMedium = m3.bodyMedium.copy(fontFamily = Roboto),
        bodySmall = m3.bodySmall.copy(fontFamily = Roboto),
        labelLarge = m3.labelLarge.copy(fontFamily = Roboto),
        labelMedium = m3.labelMedium.copy(fontFamily = Roboto),
        labelSmall = m3.labelSmall.copy(fontFamily = Roboto),
    )

    TvMaterialTheme(colorScheme = tvColors, typography = tvType) {
        MaterialTheme(colorScheme = m3Colors, typography = m3Type) {
            ProvideTextStyle(TextStyle(fontFamily = Roboto)) {
                TvProvideTextStyle(TextStyle(fontFamily = Roboto), content)
            }
        }
    }
}
