package com.example.tviptv

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DECODER_NAMES = listOf("Automatic", "Hardware first", "Software first")
private val SECTIONS = listOf("Playlist", "General", "Backup & restore", "Advanced", "About")

/** Two-column Settings window: sections on the left, the selected section's content on the right. */
@Composable
fun SettingsWindow(
    prefs: SharedPreferences, playlists: List<Playlist>, active: Int, confirm: Int?,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onAskRemove: (Int) -> Unit,
    onCancel: () -> Unit, onConfirm: (Int) -> Unit, onClose: () -> Unit,
    onPlayerSettingsChanged: () -> Unit
) {
    val ctx = LocalContext.current
    val target = confirm?.let { playlists.getOrNull(it) }

    var advanced by remember { mutableStateOf(prefs.getBoolean("adv_features", false)) }
    var eqOn by remember { mutableStateOf(prefs.getBoolean("eq_on", false)) }
    var gains by remember { mutableStateOf(parseGains(prefs.getString("eq_gains2", null))) }
    var decoder by remember { mutableIntStateOf(prefs.getInt("decoder_mode", 0).coerceIn(0, 2)) }
    var delayMs by remember { mutableIntStateOf(prefs.getInt("audio_delay_ms", 0).coerceIn(-500, 500)) }
    var bootOn by remember { mutableStateOf(prefs.getBoolean("start_on_boot", false)) }
    var overlayOk by remember { mutableStateOf(canOverlay(ctx)) }
    var section by remember { mutableStateOf("Playlist") }
    var page by remember { mutableStateOf("main") }
    var returned by remember { mutableStateOf(false) }

    fun save() {
        prefs.edit()
            .putBoolean("adv_features", advanced).putBoolean("eq_on", eqOn)
            .putString("eq_gains2", formatGains(gains))
            .putInt("decoder_mode", decoder).putInt("audio_delay_ms", delayMs)
            .apply()
        AppEqualizer.update(advanced && eqOn, gains)
        val beforeDecoder = AppAdvanced.effectiveDecoder
        AppAdvanced.enabled = advanced
        AppAdvanced.decoderMode = decoder
        AppAdvanced.audioDelayMs = delayMs
        if (AppAdvanced.effectiveDecoder != beforeDecoder) onPlayerSettingsChanged()
    }

    DisposableEffect(ctx) {
        val lifecycle = (ctx as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) overlayOk = canOverlay(ctx)
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    BackHandler(enabled = page == "eq") { page = "main"; returned = true }

    // Confirmation overlay for playlist removal.
    if (confirm != null && target != null) {
        Box(Modifier.fillMaxSize().background(Color(0xDD000000))) {
            RemoveConfirm(target.name, onCancel = onCancel, onRemove = { onConfirm(confirm) })
        }
        return
    }

    // Equalizer subpage.
    if (page == "eq" && advanced) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
            Text("Equalizer", fontSize = 40.sp, modifier = Modifier.padding(bottom = 24.dp))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                EqualizerView(
                    eqOn, gains,
                    onToggle = { eqOn = !eqOn; save() },
                    onGains = { gains = it; save() },
                    onBack = { page = "main"; returned = true }
                )
            }
        }
        return
    }

    // ── Main two-column layout ──
    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text("Settings", fontSize = 40.sp, modifier = Modifier.padding(bottom = 24.dp), fontWeight = FontWeight.SemiBold)

        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            // Section column (left) - YouTube-style minimal
            val sectionFocus = remember { FocusRequester() }
            LazyColumn(
                Modifier
                    .width(200.dp)
                    .fillMaxHeight()
                    .focusRestorer()
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
            ) {
                items(SECTIONS, key = { it }) { s ->
                    SettingsSectionTab(
                        label = s,
                        isSelected = s == section,
                        autoFocus = !returned && s == section,
                        focusRequester = if (s == section) sectionFocus else null,
                        onFocus = { if (s != section) { section = s; returned = false } },
                        onClick = { section = s; returned = false }
                    )
                }
            }

            // Content column (right)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusProperties {
                        left = sectionFocus
                    }
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    when (section) {
                        "Playlist" -> PlaylistSection(
                            playlists.getOrNull(active)?.name ?: "",
                            focusFirst = !returned,
                            onRefresh = onRefresh,
                            onEdit = onEdit,
                            onRemove = { onAskRemove(active) }
                        )
                        "General" -> GeneralSection(
                            bootOn = bootOn,
                            overlayOk = overlayOk,
                            ctx = ctx,
                            onToggleBoot = {
                                bootOn = !bootOn
                                prefs.edit().putBoolean("start_on_boot", bootOn).apply()
                                if (bootOn && !overlayOk) {
                                    try {
                                        ctx.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${ctx.packageName}")
                                            )
                                        )
                                    } catch (_: Exception) { /* some TVs have no such screen */ }
                                }
                            }
                        )
                        "Backup & restore" -> BackupSection(
                            prefs = prefs,
                            autoFocusFirst = !returned,
                            onRestored = onPlayerSettingsChanged
                        )
                        "Advanced" -> AdvancedSection(
                            advanced = advanced,
                            eqOn = eqOn,
                            decoder = decoder,
                            delayMs = delayMs,
                            onToggleAdvanced = {
                                advanced = !advanced
                                if (!advanced) page = "main"
                                save()
                            },
                            onOpenEq = { page = "eq" },
                            onDecoderCycle = { decoder = (decoder + 1) % 3; save() },
                            onDelayStep = { d -> delayMs = (delayMs + d * 10).coerceIn(-500, 500); save() },
                            onDelayReset = { delayMs = 0; save() }
                        )
                        "About" -> AboutSection(autoFocusFirst = !returned)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SettingsCloseButton(onClose)
    }
}

@Composable
private fun SettingsSectionTab(
    label: String,
    isSelected: Boolean,
    autoFocus: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "sectionTabScale"
    )

    LaunchedEffect(autoFocus) {
        if (autoFocus && focusRequester != null) focusRequester.requestFocus()
    }

    LaunchedEffect(focused) {
        if (focused) onFocus()
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(vertical = 4.dp)
            .background(
                if (isSelected) Color(0xFF2A2A2A) else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .focusable()
            .clickable { onClick() },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) Color.White else Color(0xFFAAAAAA)
            )
            if (isSelected) {
                Box(
                    Modifier
                        .size(4.dp)
                        .background(Color.White, RoundedCornerShape(50))
                )
            }
        }
    }
}

@Composable
private fun SettingsCloseButton(onClose: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "closeButtonScale"
    )

    Box(
        Modifier
            .width(120.dp)
            .height(44.dp)
            .background(Color(0xFF2A2A2A), RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(remember { FocusRequester() })
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .focusable()
            .clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        Text("Close", fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = Color(0xFF888888),
        modifier = Modifier.padding(horizontal = 0.dp, vertical = 8.dp)
    )
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier.padding(bottom = 16.dp)
    )
}

// ────────────────────────────────────────────────────────────────[...]
// Backup & restore section
// ────────────────────────────────────────────────────────────────[...]

private enum class BackupPage { MAIN, RESTORE_LIST, RESTORE_CONFIRM }

@Composable
private fun BackupSection(
    prefs: SharedPreferences,
    autoFocusFirst: Boolean,
    onRestored: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var page by remember { mutableStateOf(BackupPage.MAIN) }
    var status by remember { mutableStateOf<String?>(null) }
    var backups by remember { mutableStateOf<List<File>>(emptyList()) }
    var pendingRestore by remember { mutableStateOf<File?>(null) }

    val browseLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = "Reading file…"
            val ok = withContext(Dispatchers.IO) {
                try {
                    val temp = File(ctx.cacheDir, "import_temp.ivbr")
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    BackupRestore.import(ctx, temp)
                } catch (_: Exception) {
                    false
                }
            }
            status = if (ok) "Restored. Restart Ivy TV to apply all changes." else "Could not read that file."
            if (ok) onRestored()
        }
    }

    fun startBrowse() {
        try {
            browseLauncher.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            status = "File picker isn't available on this device."
        }
    }

    fun startRestorePick() {
        scope.launch {
            backups = withContext(Dispatchers.IO) { BackupRestore.listBackups(ctx) }
            page = BackupPage.RESTORE_LIST
        }
    }

    when (page) {
        BackupPage.MAIN -> {
            val dirLabel = remember { BackupRestore.backupDirLabel(ctx) }
            SectionTitle("Backup & restore")
            Row2("Export backup    ▶", false, null, autoFocus = autoFocusFirst) {
                scope.launch {
                    status = "Writing backup…"
                    val file = withContext(Dispatchers.IO) { BackupRestore.export(ctx) }
                    status = if (file != null) "Saved: ${file.name}" else "Could not write backup."
                }
            }
            Row2("Restore from backup…    ▶", false, null) { startRestorePick() }
            Row2("Browse for file…    ▶", false, null) { startBrowse() }
            Spacer(Modifier.height(8.dp))
            status?.let { Hint(it) }
            Hint("Backups are saved to:\n$dirLabel")
            Hint(
                "A backup contains your playlists, favorites, recent channels, and app settings " +
                    "(including the equalizer). Keep the file private — it contains your playlist " +
                    "credentials in a form a determined person can read."
            )
        }

        BackupPage.RESTORE_LIST -> {
            SectionTitle("Choose a backup")
            if (backups.isEmpty()) {
                Hint("No backups found in the backup folder.")
                Row2("Browse for file…    ▶", false, null, autoFocus = true) { startBrowse() }
                Row2("Back    ◀", false, null) { page = BackupPage.MAIN }
            } else {
                val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
                LazyColumn(Modifier.fillMaxWidth().height(300.dp).focusRestorer()) {
                    items(backups, key = { it.absolutePath }) { f ->
                        Row2(
                            "${f.name}    (${fmt.format(Date(f.lastModified()))})",
                            false, null,
                            autoFocus = f == backups.first()
                        ) {
                            pendingRestore = f
                            page = BackupPage.RESTORE_CONFIRM
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row2("Back    ◀", false, null) { page = BackupPage.MAIN }
            }
        }

        BackupPage.RESTORE_CONFIRM -> {
            val f = pendingRestore
            SectionTitle("Restore this backup?")
            Text(f?.name ?: "", fontSize = 20.sp, modifier = Modifier.padding(horizontal = Design.PadH, vertical = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row2("Restore    ▶", false, null, autoFocus = true) {
                if (f != null) {
                    scope.launch {
                        status = "Restoring…"
                        val ok = withContext(Dispatchers.IO) { BackupRestore.import(ctx, f) }
                        status = if (ok) "Restored. Restart Ivy TV to apply all changes." else "Restore failed — file may be corrupted."
                        if (ok) onRestored()
                        page = BackupPage.MAIN
                    }
                } else {
                    page = BackupPage.MAIN
                }
            }
            Row2("Cancel    ◀", false, null) { pendingRestore = null; page = BackupPage.RESTORE_LIST }
            Hint("This replaces your current playlists, favorites, recent channels and settings.")
        }
    }
}

// ────────────────────────────────────────────────────────────────[...]
// Settings sections
// ────────────────────────────────────────────────────────────────[...]

@Composable
private fun PlaylistSection(
    name: String, focusFirst: Boolean,
    onRefresh: suspend () -> Boolean, onEdit: () -> Unit, onRemove: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    SectionTitle("Playlist")
    Text(name, fontSize = 16.sp, modifier = Modifier.padding(vertical = 4.dp), color = Color(0xFFCCCCCC))
    status?.let { Hint(it) }
    Spacer(Modifier.height(12.dp))
    Row2("Refresh playlist now    ▶", false, null, autoFocus = focusFirst) {
        scope.launch {
            status = "Refreshing…"
            status = if (onRefresh()) "Playlist updated" else "Couldn't refresh - using the saved copy"
        }
    }
    Row2("Edit playlist link    ▶", false, null) { onEdit() }
    Row2("Remove this playlist…    ▶", false, null) { onRemove() }
}

@Composable
private fun GeneralSection(
    bootOn: Boolean, overlayOk: Boolean, ctx: android.content.Context, onToggleBoot: () -> Unit
) {
    SectionTitle("Startup")
    Row2(
        "Start last channel when TV turns on    [ ${if (bootOn) "ON" else "OFF"} ]",
        false, null, autoFocus = true
    ) { onToggleBoot() }
    if (bootOn) {
        Hint(
            if (overlayOk) "Ivy TV opens by itself when the TV starts up and plays your last channel. Works after a full start-up, not after a wake from standby."
            else "Allow \"Display over other apps\" for Ivy TV in the TV's Settings > Apps > Special app access. If your TV has no such screen, run: adb shell appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow"
        )
    }
}

@Composable
private fun AdvancedSection(
    advanced: Boolean, eqOn: Boolean, decoder: Int, delayMs: Int,
    onToggleAdvanced: () -> Unit, onOpenEq: () -> Unit,
    onDecoderCycle: () -> Unit, onDelayStep: (Int) -> Unit, onDelayReset: () -> Unit
) {
    SectionTitle("Advanced")
    Row2(
        "Advanced features    [ ${if (advanced) "ON" else "OFF"} ]",
        false, null, autoFocus = true
    ) { onToggleAdvanced() }
    if (advanced) {
        Spacer(Modifier.height(12.dp))
        Row2("Equalizer (${if (eqOn) "on" else "off"})…    ▶", false, null) { onOpenEq() }
        AdjustRow(
            "◀  Audio sync delay: ${if (delayMs > 0) "+$delayMs" else "$delayMs"} ms  ▶",
            onStep = onDelayStep,
            onReset = onDelayReset
        )
        Row2("Video decoder    < ${DECODER_NAMES[decoder]} >", false, null) { onDecoderCycle() }
        Spacer(Modifier.height(4.dp))
        Hint(
            "Audio delay: ◀ ▶ changes it in 10 ms steps, OK resets. Positive = sound later, negative = sound earlier. " +
                "Decoder changes apply immediately; software decoding is slower but can fix a black or garbled picture."
        )
    } else {
        Spacer(Modifier.height(4.dp))
        Hint("Turn on Advanced features to access the equalizer, audio sync delay and decoder options.")
    }
}

@Composable
private fun RemoveConfirm(name: String, onCancel: () -> Unit, onRemove: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); armed = true }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(560.dp)
                .background(Color(0xFF1A1A1A), shape = RoundedCornerShape(16.dp))
                .padding(32.dp)
        ) {
            Text("Remove playlist?", fontSize = 26.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("Only the playlist link for \"$name\" is removed from the app.", color = Color(0xFFAAAAAA), fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            Row2("Cancel", false, null, autoFocus = true) { if (armed) onCancel() }
            Row2("Remove", false, null) { if (armed) onRemove() }
        }
    }
}

@Composable
private fun AboutSection(autoFocusFirst: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { UpdateChecker.installedVersionName(ctx) }

    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    fun runCheck() {
        scope.launch {
            checking = true
            status = "Checking for updates…"
            val info = UpdateChecker.check(ctx)
            update = info
            checking = false
            status = if (info == null) "You're on the latest version ($currentVersion)." 
                     else "Update available: ${info.tagName}"
        }
    }

    SectionTitle("About")
    Text(
        "Ivy TV $currentVersion",
        fontSize = 16.sp,
        modifier = Modifier.padding(vertical = 4.dp),
        color = Color(0xFFCCCCCC)
    )
    Spacer(Modifier.height(16.dp))

    Row2(
        if (checking) "Checking…" else "Check for updates    ▶",
        false, null,
        autoFocus = autoFocusFirst && !checking
    ) { if (!checking) runCheck() }

    status?.let { 
        Spacer(Modifier.height(8.dp))
        Hint(it) 
    }

    AnimatedVisibility(
        visible = update != null,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        update?.let { info ->
            Spacer(Modifier.height(16.dp))
            
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0x1A2A7F), RoundedCornerShape(8.dp))
                    .padding(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = Color(0xFF4A9FFF),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        "Update available: ${info.tagName}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF4A9FFF)
                    )
                }
                
                if (info.changelog.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "What's new",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        info.changelog,
                        fontSize = 12.sp,
                        color = Color(0xFFBBBBBB),
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                
                Spacer(Modifier.height(12.dp))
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
        }
    }
}

@Composable
private fun clickable(onClick: () -> Unit): Modifier {
    return Modifier
        .focusable()
}
