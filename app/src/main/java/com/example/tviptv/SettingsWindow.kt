package com.example.tviptv

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun AboutSection(autoFocusFirst: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { appVersion(ctx) }

    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var crashFiles by remember { mutableStateOf(CrashLogger.listCrashes(ctx)) }

    fun runCheck() {
        scope.launch {
            checking = true
            status = "Checking…"
            val info = UpdateChecker.check(currentVersion)
            update = info
            status = if (info == null) "You're on the latest version ($currentVersion)."
                     else "Update available: ${info.tagName}"
            checking = false
        }
    }

    SectionTitle("About")
    Text(
        "Ivy TV $currentVersion",
        fontSize = 22.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
    )
    Spacer(Modifier.height(12.dp))

    Row2(
        if (checking) "Checking…" else "Check for updates    ▶",
        false, null,
        autoFocus = autoFocusFirst && !checking
    ) { if (!checking) runCheck() }

    status?.let { Hint(it) }

    update?.let { info ->
        Spacer(Modifier.height(12.dp))
        Text(
            "What's new in ${info.tagName}",
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        Text(
            info.changelog.ifBlank { "No release notes provided." },
            fontSize = 13.sp,
            color = Color(0xFFCCCCCC),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row2("Download update    ▶", false, null) {
            try {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                status = "Couldn't open a browser on this device."
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    SectionTitle("Crash logs")
    if (crashFiles.isEmpty()) {
        Hint("No crash logs found.")
    } else {
        Hint("Found ${crashFiles.size} crash log(s) in:\n${CrashLogger.crashDir(ctx).absolutePath}")
        crashFiles.take(5).forEach { f ->
            Row2("Share: ${f.name}    ▶", false, null) {
                shareFile(ctx, f)
            }
        }
        Row2("Delete all crash logs    ▶", false, null) {
            crashFiles.forEach { it.delete() }
            crashFiles = CrashLogger.listCrashes(ctx)
        }
    }
}

private fun shareFile(ctx: android.content.Context, file: java.io.File) {
    try {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            ctx,
            "${ctx.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(intent, "Share crash log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        // If FileProvider isn't set up, fall back to a simple "open with" intent
    }
}

private fun appVersion(ctx: android.content.Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
} catch (_: Exception) {
    "unknown"
}
