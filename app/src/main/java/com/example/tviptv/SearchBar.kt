package com.example.tviptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text as TvText

/**
 * Top row of the overlay:
 *   - Settings gear at the far left.
 *   - Rounded search box centered horizontally.
 * The gear and search share the same vertical position; both are focusable siblings.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchBar(
    query: String,
    onQuery: (String) -> Unit,
    onOpenSettings: () -> Unit,
    searchFocus: FocusRequester,
    settingsFocus: FocusRequester,
    autoFocus: Boolean,
    onFocusChanged: (Boolean) -> Unit
) {
    val fr = remember { searchFocus }
    val sf = remember { settingsFocus }
    if (autoFocus) LaunchedEffect(Unit) { fr.requestWhenReady() }

    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xE6000000), Color.Transparent)))
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        // Settings gear, anchored left.
        Row(
            Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsButton(
                focusRequester = sf,
                onFocusChanged = onFocusChanged,
                onClick = onOpenSettings
            )
        }

        // Search box, centered.
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text("Search channels", color = Color(0x88FFFFFF)) },
            modifier = Modifier
                .align(Alignment.Center)
                .width(560.dp)
                .focusRequester(fr)
                .onFocusChanged { onFocusChanged(it.isFocused) },
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color(0xCC1C1C1C),
                unfocusedContainerColor = Color(0x991C1C1C),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = Color.White,
                focusedIndicatorColor = Color.White,
                unfocusedIndicatorColor = Color(0x55FFFFFF),
                focusedPlaceholderColor = Color(0x88FFFFFF),
                unfocusedPlaceholderColor = Color(0x66FFFFFF),
            )
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingsButton(
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x991C1C1C),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        modifier = Modifier
            .size(44.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
            // Unicode gear. Avoids a Compose icons dependency.
            TvText("⚙", fontSize = 22.sp, fontWeight = FontWeight.Normal)
        }
    }
}
