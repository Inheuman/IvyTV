package com.noircipher.ivytv

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Small grey heading used at the top of a settings section. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        color = Color(0xFFBDBDBD),
        fontSize = TextSize.Body,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
    )
}

/** Muted explanatory text shown under rows. */
@Composable
internal fun Hint(text: String) {
    Text(
        text,
        color = Color(0xFFAAAAAA),
        fontSize = TextSize.Body,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
