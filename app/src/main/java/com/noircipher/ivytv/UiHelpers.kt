package com.noircipher.ivytv

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A section heading inside a page: as prominent as the rows under it, so the hierarchy reads the right way up. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = TextSize.Body,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = Space.M, bottom = Space.S)
    )
}

/** Muted explanatory text shown under rows. One line where it can be: a TV is read from three metres. */
@Composable
internal fun Hint(text: String) {
    Text(
        text,
        color = TextSecondary,
        fontSize = TextSize.Body,
        modifier = Modifier.padding(horizontal = Space.M, vertical = Space.S)
    )
}
