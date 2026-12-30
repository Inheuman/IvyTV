package com.noircipher.ivytv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/** Shown in front of everything when the Home button override has stopped working. */
@Composable
fun HomeServiceWarning(message: String, onFix: () -> Unit, onDismiss: () -> Unit, onStopAsking: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(480.dp)
                .background(Surface1, RoundedCornerShape(Corner.Large))
                .padding(24.dp)
        ) {
            Text("Home button override stopped", fontSize = TextSize.Title, color = Color.White)
            Text(
                message,
                fontSize = TextSize.Body,
                color = Color(0xFFBBBBBB),
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Row2("Open accessibility settings", false, autoFocus = true, fillWidth = true) { onFix() }
            Row2("Not now", false, fillWidth = true) { onDismiss() }
            Row2("Don't warn me again", false, fillWidth = true) { onStopAsking() }
        }
    }
}
