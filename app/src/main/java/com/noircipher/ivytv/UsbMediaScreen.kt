package com.noircipher.ivytv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the user picked to play: the media files of one folder and where to start. */
class UsbPlayRequest(val queue: List<UsbEntry>, val start: Int, val folderFiles: List<UsbEntry>)

private fun mediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun formatSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1024.0 * 1024 * 1024))
    b >= 1L shl 20 -> "%.0f MB".format(b / (1024.0 * 1024))
    b > 0 -> "%.0f KB".format(b / 1024.0)
    else -> ""
}

/** The whole external-storage experience: a file browser, and the offline player once a file is picked. */
@Composable
fun UsbMediaScreen(volume: UsbVolume, prefs: android.content.SharedPreferences, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var source by remember(volume.id) { mutableStateOf<UsbSource?>(null) }
    var resolved by remember(volume.id) { mutableStateOf(false) }
    var permAsked by remember(volume.id) { mutableStateOf(false) }
    var play by remember(volume.id) { mutableStateOf<UsbPlayRequest?>(null) }
    var lastPlayedNode by remember(volume.id) { mutableStateOf<String?>(null) }
    var pathStack by remember(volume.id) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var notice by remember(volume.id) { mutableStateOf<String?>(null) }

    fun resolve() {
        val filtered = listingMayBeFiltered()
        val s: UsbSource? = when {
            // Full file access (older Android, or "all files access"): the plain listing is complete.
            !filtered && canListDirectly(volume.root) && (volume.root!!.listFiles()?.isNotEmpty() == true) ->
                UsbSource.Files(volume.root!!)
            // Scoped storage hides non-indexed videos from plain listings; a folder the user granted shows all.
            else -> UsbGrants.load(ctx, volume.id)?.let { UsbSource.Tree(ctx, it) }
                ?: volume.root?.takeIf { canListDirectly(it) }?.let { UsbSource.Files(it) }
        }
        source = s
        if (s != null) pathStack = listOf(s.rootId to volume.label)
        resolved = true
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resolve() }
    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            UsbGrants.save(ctx, volume.id, uri)
            resolve()
        } else {
            notice = "No folder was chosen."
        }
    }

    LaunchedEffect(volume.id) {
        resolve()
        if (source == null && !permAsked) {
            permAsked = true
            permLauncher.launch(mediaPermissions())
        }
    }

    fun chooseFolder() {
        val intent = if (Build.VERSION.SDK_INT >= 29 && volume.sdkVolume != null) volume.sdkVolume.createOpenDocumentTreeIntent()
        else Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        try {
            treeLauncher.launch(intent)
        } catch (_: Exception) {
            notice = "This TV has no file picker. Try 'Allow all files access' instead."
        }
    }

    // Most reliable on a TV without a document picker: the "All files access" switch, which makes plain file
    // listings complete. Returning from that screen re-reads the drive.
    val allFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        notice = null
        resolve()
    }
    fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val pkg = Uri.parse("package:${ctx.packageName}")
            val attempts = listOf(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            )
            for (i in attempts) {
                try {
                    allFilesLauncher.launch(i)
                    return
                } catch (_: Exception) {
                }
            }
        }
        notice = "This TV has no 'All files access' screen. From a computer you can grant it with:  " +
            "adb shell appops set ${ctx.packageName} MANAGE_EXTERNAL_STORAGE allow"
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val src = source
        val req = play
        when {
            req != null && src != null -> UsbPlayerScreen(
                request = req,
                prefs = prefs,
                onExit = { play = null },
            )
            src != null -> UsbBrowser(
                volume = volume,
                source = src,
                pathStack = pathStack,
                focusNode = lastPlayedNode,
                prefs = prefs,
                onPathChange = { pathStack = it },
                notice = notice,
                onAllFilesAccess = if (src is UsbSource.Files && listingMayBeFiltered()) ({ requestAllFilesAccess() }) else null,
                onChooseFolder = if (src is UsbSource.Files && listingMayBeFiltered()) ({ chooseFolder() }) else null,
                onPlay = { r ->
                    lastPlayedNode = r.queue[r.start].nodeId
                    play = r
                },
                onClose = onClose,
            )
            !resolved -> Text("Opening ${volume.label}…", color = Color.White, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center))
            else -> NoAccess(volume, notice, onChoose = { chooseFolder() }, onRetry = { permLauncher.launch(mediaPermissions()) }, onClose = onClose)
        }
    }
}

@Composable
private fun NoAccess(volume: UsbVolume, notice: String?, onChoose: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    BackHandler { onClose() }
    Column(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 48.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Text(volume.label, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        Text(
            "Ivy TV can't read this drive yet. Allow access to media, or pick the folder that holds your videos.",
            color = Color(0xFFAAAAAA), fontSize = 17.sp,
        )
        notice?.let { Text(it, color = Color(0xFFFFB74D), fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(24.dp))
        Column(Modifier.width(420.dp)) {
            Row2("Allow access to media", false, null, autoFocus = true) { onRetry() }
            Row2("Choose a folder…", false, null) { onChoose() }
            Row2("Back", false, null) { onClose() }
        }
    }
}

@Composable
private fun UsbBrowser(
    volume: UsbVolume,
    source: UsbSource,
    pathStack: List<Pair<String, String>>,
    focusNode: String?,
    prefs: android.content.SharedPreferences,
    onPathChange: (List<Pair<String, String>>) -> Unit,
    notice: String?,
    /** Non-null while the listing may be incomplete (scoped storage): opens the "All files access" screen. */
    onAllFilesAccess: (() -> Unit)?,
    /** Same condition: switches to the folder picker (not every TV has one). */
    onChooseFolder: (() -> Unit)?,
    onPlay: (UsbPlayRequest) -> Unit,
    onClose: () -> Unit,
) {
    val current = pathStack.lastOrNull() ?: (source.rootId to volume.label)
    var entries by remember(current.first) { mutableStateOf<List<UsbEntry>?>(null) }
    // The row to land on: the folder we just came out of, or the file that was playing.
    var cameFrom by remember { mutableStateOf(focusNode) }

    // Entries the folder really holds (plain file access only), vs. the ones shown: lets the screen say when
    // Android is returning less than is on the drive.
    var rawCount by remember(current.first) { mutableStateOf<Int?>(null) }
    LaunchedEffect(current.first, source) {
        entries = withContext(Dispatchers.IO) { runCatching { source.list(current.first) }.getOrDefault(emptyList()) }
        rawCount = if (source is UsbSource.Files) {
            withContext(Dispatchers.IO) { runCatching { java.io.File(current.first).list()?.size }.getOrNull() }
        } else null
    }

    BackHandler {
        if (pathStack.size > 1) {
            cameFrom = pathStack.last().first
            onPathChange(pathStack.dropLast(1))
        } else onClose()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text(volume.label, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Text(
            pathStack.drop(1).joinToString("  /  ") { it.second }.ifEmpty { "Storage root" },
            fontSize = 15.sp, color = Color(0xFFAAAAAA), maxLines = 1,
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
        )
        notice?.let { Text(it, color = Color(0xFFFFB74D), fontSize = 15.sp, modifier = Modifier.padding(bottom = 12.dp)) }
        val list = entries
        when {
            list == null -> Text("Loading…", color = Color(0xFFAAAAAA), fontSize = 18.sp)
            list.none { it.isDir || isMediaName(it.name) } -> Column {
                Text("No videos or music found here.", color = Color(0xFFAAAAAA), fontSize = 18.sp)
                if (onAllFilesAccess != null) {
                    Text(
                        "Android may be hiding files it hasn't indexed" +
                            (rawCount?.let { " (it reports $it items in this folder)" } ?: "") +
                            ". Allowing all files access shows everything on the drive.",
                        color = Color(0xFFAAAAAA), fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Column(Modifier.width(520.dp)) {
                    if (onAllFilesAccess != null) Row2("Allow all files access…", false, null, autoFocus = true) { onAllFilesAccess() }
                    if (onChooseFolder != null) Row2("Choose folder…", false, null) { onChooseFolder() }
                    Row2("Back", false, null, autoFocus = onAllFilesAccess == null) {
                        if (pathStack.size > 1) onPathChange(pathStack.dropLast(1)) else onClose()
                    }
                }
            }
            else -> key(current.first) {
                val shown = list.filter { it.isDir || isMediaName(it.name) }
                val target = shown.indexOfFirst { it.nodeId == cameFrom }.let { if (it < 0) 0 else it }
                val state = rememberLazyListState(initialFirstVisibleItemIndex = (target - 3).coerceAtLeast(0))
                val files = remember(list) { list.filter { !it.isDir && isMediaName(it.name) } }
                LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(shown, key = { _, e -> e.nodeId }) { i, e ->
                        val resume = if (e.isDir) 0L else UsbResume.get(prefs, e.key)
                        val prefix = when {
                            e.isDir -> "▸  "
                            isAudioName(e.name) -> "♪  "
                            else -> "▶  "
                        }
                        val tail = buildString {
                            if (resume > 0) append("   · resume ${formatClock(resume)}")
                            if (!e.isDir && e.size > 0) append("   ${formatSize(e.size)}")
                        }
                        Row2(prefix + e.name + tail, false, null, autoFocus = i == target) {
                            if (e.isDir) {
                                onPathChange(pathStack + (e.nodeId to e.name))
                            } else {
                                val q = files
                                onPlay(UsbPlayRequest(q, q.indexOfFirst { it.nodeId == e.nodeId }.coerceAtLeast(0), list))
                            }
                        }
                    }
                    if (onAllFilesAccess != null) {
                        item(key = "__all_files__") {
                            Row2("Not seeing all your files?  Allow all files access…", false, null) { onAllFilesAccess() }
                        }
                    }
                    if (onChooseFolder != null) {
                        item(key = "__choose_folder__") {
                            Row2("…or choose a folder", false, null) { onChooseFolder() }
                        }
                    }
                }
            }
        }
    }
}

fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
