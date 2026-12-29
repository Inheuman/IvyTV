package com.noircipher.ivytv

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import java.io.File
import java.io.IOException

@Immutable
data class Channel(val name: String, val url: String, val group: String, val logo: String?)

@Immutable
data class Playlist(val name: String, val url: String)

/** Reads an M3U playlist into channels (duplicate stream links are dropped). The reading is done in Rust. */
object M3u {

    init { System.loadLibrary("ivytv_core") }

    @JvmStatic private external fun nativeParse(path: ByteArray): ByteArray?

    fun parseFile(file: File): List<Channel> {
        val data = nativeParse(file.absolutePath.toByteArray())
            ?: throw IOException("Could not read the playlist file")

        // The data is name, url, group, logo for every channel, each ending in a zero byte.
        var start = 0
        fun next(): String {
            var end = start
            while (data[end] != 0.toByte()) end++
            val text = String(data, start, end - start)
            start = end + 1
            return text
        }

        val groups = HashMap<String, String>() // one shared copy of each group name
        val out = ArrayList<Channel>(1024)
        while (start < data.size) {
            val name = next()
            val url = next()
            val group = next().let { groups.getOrPut(it) { it } }
            val logo = next().ifEmpty { null }
            out += Channel(name, url, group, logo)
        }
        return out
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Fuzzy search
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The channels of a list.
 *
 * "All", "Favourites" and "Recent" are built in; any other name is a playlist group.
 * [favs] is the set of favourite channel URLs; it's used by the "Favourites" branch.
 */
fun filterChannels(
    g: String,
    channels: List<Channel>,
    recent: List<String>,
    favs: Set<String> = emptySet()
): List<Channel> = when (g) {
    "All" -> channels
    "Favourites" -> channels.filter { it.url in favs }
    "Recent" -> {
        val byUrl = channels.associateBy { it.url }
        recent.mapNotNull { byUrl[it] }
    }
    else -> channels.filter { it.group == g }
}

fun loadPlaylists(p: SharedPreferences): List<Playlist> {
    val raw = p.getString("playlists", "") ?: ""
    val list = raw.lines().filter { it.contains("\t") }
        .map { Playlist(it.substringBefore("\t"), it.substringAfter("\t")) }
    if (list.isNotEmpty()) return list
    val old = p.getString("url", "") ?: ""
    return if (old.isNotBlank()) listOf(Playlist("Playlist 1", old)) else emptyList()
}

fun savePlaylists(p: SharedPreferences, l: List<Playlist>) {
    p.edit().putString("playlists", l.joinToString("\n") {
        it.name.replace(Regex("[\t\n]"), " ") + "\t" + it.url.trim()
    }).remove("url").apply()
}
