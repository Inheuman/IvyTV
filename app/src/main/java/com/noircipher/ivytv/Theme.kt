package com.noircipher.ivytv

import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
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
        surfaceVariant = Surface1,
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
        surfaceVariant = Surface1,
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

/** Background is pure black; these two greys sit on it. */
val Surface1 = Color(0xFF141414) // cards, panels and dialogs
val Surface2 = Color(0xFF262626) // controls and anything raised on a panel

// Semantic colours. Screens use these names; the literal colour values of the app live in this file only.
/** Secondary text: hints, current values, captions. */
val TextSecondary = Color(0xFFAAAAAA)
/** Text nothing depends on, such as a disabled button's label. */
val TextDisabled = Color(0xFF777777)
/** The resting label of an unselected pill: brighter than a hint, because it is something to pick. */
val TextPill = Color(0xFFDDDDDD)
/** The live indicator: the dot of the "Live" chip and of the streaming badge. */
val LiveColor = Color(0xFFE53935)
/** A destructive action: exit, remove, uninstall. */
val Destructive = Color(0xFFFF3B30)
/** The fill of a destructive button. */
val DestructiveContainer = Color(0xFF6B2222)
/** What dims the screen behind a dialog or a menu. */
val Scrim = Color(0xDD000000)
/** A faint outline, for a text field at rest. */
val OutlineFaint = Color(0x33FFFFFF)
/** The dark chip behind a small mark (the favourite heart), so it reads over any artwork. */
val MarkChip = Color(0xB3000000)
/** A thin rule between groups of things: a divider in a row, or in a menu. */
val DividerFaint = Color(0x55FFFFFF)
/** The light chip behind a small mark on a card, such as the streaming symbol. */
val BadgeChip = Color(0xCCFFFFFF)
/** The seek bar at rest, and the part of it that is buffered. */
val SeekTrack = Color(0x40FFFFFF)
val SeekBuffered = Color(0x66FFFFFF)
/** The "Live" dot once the viewer has rewound: no longer at the live edge. */
val LiveBehind = Color(0xFF9E9E9E)

/** Spacing on a 4 dp grid. Paddings, gaps and spacers use these; the sizes of things do not. */
object Space {
    val Xs = 4.dp     // a mark and its label
    val S = 8.dp      // inside a row
    val M = 12.dp     // between controls
    val L = 16.dp     // inside a card
    val Row = 20.dp   // between cards in a row
    val Xl = 24.dp    // between sections
    val Xxl = 32.dp   // inside a dialog
    val Page = 48.dp  // a page's margin, the same as the safe area
}

/** Google TV corner radii. */
object Corner {
    val Small = 8.dp   // badges and small controls
    val Card = 12.dp   // content cards
    val Large = 16.dp  // dialogs and featured cards
    val Pill = 24.dp
}

/** One type scale for the whole app, following Google TV's roles. No screen names a size of its own. */
object TextSize {
    val Small = 12.sp     // tight labels, such as equalizer bands
    val Label = 14.sp     // buttons, badges, details
    val Body = 16.sp      // descriptions
    val Title = 18.sp     // card titles, tabs, list items
    val Headline = 28.sp  // section and dialog headings
    val DialogTitle = 28.sp // the title of a dialog (the size of a heading, its own role)
    val Display = 40.sp   // page titles and large numbers
}
