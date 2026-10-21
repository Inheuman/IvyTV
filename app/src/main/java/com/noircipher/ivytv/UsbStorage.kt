package com.noircipher.ivytv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.io.File

// ---------------------------------------------------------------------------------------------
// External (USB) storage: detection, hot-plug and folder listing.
// ---------------------------------------------------------------------------------------------

/** A mounted removable volume. [root] is null when the platform won't tell us its path (SAF only). */
data class UsbVolume(val id: String, val label: String, val root: File?, val sdkVolume: StorageVolume?)

private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "m4v", "ts", "m2ts", "mts", "webm", "wmv", "flv", "3gp", "mpg", "mpeg", "vob", "ogv", "divx")
private val AUDIO_EXT = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "oga", "opus", "wma", "mka", "ac3", "dts")
private val SUB_EXT = setOf("srt", "vtt", "ass", "ssa")

fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()
fun isVideoName(name: String) = extensionOf(name) in VIDEO_EXT
fun isAudioName(name: String) = extensionOf(name) in AUDIO_EXT
fun isMediaName(name: String) = isVideoName(name) || isAudioName(name)
fun isSubtitleName(name: String) = extensionOf(name) in SUB_EXT

/** One folder or file shown in the USB browser. [key] is stable for the file (used to remember the resume position). */
class UsbEntry(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val uri: Uri,
    /** Where to list from when opened: absolute path (File) or document id (SAF). */
    val nodeId: String,
    val key: String,
)

private fun volumePath(v: StorageVolume): File? {
    if (Build.VERSION.SDK_INT >= 30) return v.directory
    return runCatching {
        val m = StorageVolume::class.java.getMethod("getPath")
        (m.invoke(v) as? String)?.let { File(it) }
    }.getOrNull()
}

/** Removable volumes (USB sticks, drives, SD cards) that are mounted right now. */
fun scanUsbVolumes(ctx: Context): List<UsbVolume> {
    val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
    return runCatching {
        sm.storageVolumes
            .filter { it.isRemovable && !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }
            .mapIndexed { i, v ->
                val path = volumePath(v)
                val id = v.uuid ?: path?.absolutePath ?: "usb$i"
                val label = (v.getDescription(ctx) ?: "").ifBlank { "USB drive" }
                UsbVolume(id, label, path, v)
            }
    }.getOrDefault(emptyList())
}

/**
 * Mounted USB volumes as Compose state. Updates on mount/unmount broadcasts, when the app resumes, and
 * with a slow poll for TV firmware that doesn't send the broadcasts.
 */
@Composable
fun rememberUsbVolumes(): List<UsbVolume> {
    val ctx = LocalContext.current
    var volumes by remember { mutableStateOf(scanUsbVolumes(ctx)) }

    fun refresh() {
        val now = scanUsbVolumes(ctx)
        if (now.map { it.id to it.label } != volumes.map { it.id to it.label }) volumes = now
    }

    DisposableEffect(ctx) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = refresh()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else ctx.registerReceiver(receiver, filter)
        }
        onDispose { runCatching { ctx.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            refresh()
        }
    }
    return volumes
}

/** Natural ordering: "Episode 2" before "Episode 10"; folders first. */
private val entryOrder = Comparator<UsbEntry> { a, b ->
    if (a.isDir != b.isDir) return@Comparator if (a.isDir) -1 else 1
    naturalCompare(a.name, b.name)
}

fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

/** Where a volume's files are read from. */
sealed class UsbSource {
    abstract val rootId: String
    abstract fun list(nodeId: String): List<UsbEntry>

    /** Plain java.io.File access. */
    class Files(val root: File) : UsbSource() {
        override val rootId: String get() = root.absolutePath

        override fun list(nodeId: String): List<UsbEntry> {
            val items = File(nodeId).listFiles() ?: return emptyList()
            return items.asSequence()
                .filter { !it.name.startsWith(".") }
                .filter { it.isDirectory || isMediaName(it.name) || isSubtitleName(it.name) }
                .map {
                    UsbEntry(it.name, it.isDirectory, if (it.isDirectory) 0L else it.length(),
                        Uri.fromFile(it), it.absolutePath, "f:" + it.absolutePath + ":" + it.length())
                }
                .sortedWith(entryOrder)
                .toList()
        }
    }

    /** Storage Access Framework tree the user granted (works where direct file access is blocked). */
    class Tree(private val ctx: Context, private val tree: Uri) : UsbSource() {
        override val rootId: String get() = DocumentsContract.getTreeDocumentId(tree)

        override fun list(nodeId: String): List<UsbEntry> {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, nodeId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            val out = ArrayList<UsbEntry>()
            runCatching {
                ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val isDir = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                        if (name.startsWith(".")) continue
                        if (!isDir && !isMediaName(name) && !isSubtitleName(name)) continue
                        val size = if (c.isNull(3)) 0L else c.getLong(3)
                        out += UsbEntry(name, isDir, size, DocumentsContract.buildDocumentUriUsingTree(tree, id), id, "d:$id:$size")
                    }
                }
            }
            return out.sortedWith(entryOrder)
        }
    }
}

/**
 * True when plain file access to a USB volume goes through Android's scoped-storage filter (Android 11+ without
 * "all files access"): listings then show folders and only the media Android has indexed, so videos can be
 * missing. The folder picker (SAF) shows everything, so it's preferred there.
 */
@android.annotation.SuppressLint("NewApi")
fun listingMayBeFiltered(): Boolean =
    Build.VERSION.SDK_INT >= 30 && !runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

/** Can the app list this volume with plain file access? */
fun canListDirectly(root: File?): Boolean = root != null && runCatching { root.listFiles() != null }.getOrDefault(false)

/** Remembered SAF grants, per volume. */
object UsbGrants {
    private const val PREFS = "iptv"
    fun load(ctx: Context, volumeId: String): Uri? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("usb_tree_$volumeId", null)?.let(Uri::parse)

    fun save(ctx: Context, volumeId: String, uri: Uri) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("usb_tree_$volumeId", uri.toString()).apply()
    }
}

/** A small USB-plug glyph for the pill (the core icon set has none, so it is drawn here). */
val UsbIcon: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder(
        name = "Usb", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(
        pathData = androidx.compose.ui.graphics.vector.PathData {
            // Plug body with two contacts and a cable stub.
            moveTo(7f, 3f); horizontalLineTo(17f); verticalLineTo(11f); horizontalLineTo(7f); close()
            moveTo(9.5f, 5f); verticalLineTo(7f); horizontalLineTo(11f); verticalLineTo(5f); close()
            moveTo(13f, 5f); verticalLineTo(7f); horizontalLineTo(14.5f); verticalLineTo(5f); close()
            moveTo(10f, 11f); horizontalLineTo(14f); verticalLineTo(21f); horizontalLineTo(10f); close()
        },
        pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White),
    ).build()
}
