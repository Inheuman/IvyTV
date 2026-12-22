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
 * Scores how well [query] matches [name]. Higher is better, 0 means no match.
 *
 * The algorithm:
 *  - Case-insensitive.
 *  - Subsequence match: every character of the query must appear in the name, in order.
 *  - Scores favour prefix matches, tight clusters, and matches at word boundaries.
 *  - Returns 0 when the query is not a subsequence of the name.
 */
fun matchScore(name: String, query: String): Int {
    if (query.isBlank()) return 0
    val n = name.lowercase()
    val q = query.lowercase()

    // Quick reject: every query char must be in the name.
    var qi = 0
    var i = 0
    while (i < n.length && qi < q.length) {
        if (n[i] == q[qi]) qi++
        i++
    }
    if (qi < q.length) return 0

    var score = 100

    // Prefix match bonus.
    if (n.startsWith(q)) score += 500

    // Boundary-aware subsequence scoring.
    var queryIdx = 0
    var lastMatch = -1
    var boundaryHits = 0
    var totalGap = 0
    for (idx in n.indices) {
        if (queryIdx >= q.length) break
        if (n[idx] == q[queryIdx]) {
            val prevChar = if (idx == 0) ' ' else n[idx - 1]
            val isBoundary = idx == 0 || prevChar in " -_.(/"
            if (isBoundary) boundaryHits++

            if (lastMatch >= 0) {
                totalGap += idx - lastMatch - 1
            }
            lastMatch = idx
            queryIdx++
        }
    }

    score += boundaryHits * 80
    score -= totalGap * 3

    // Exact full-name match gets a big bonus.
    if (n == q) score += 2000

    // Prefer shorter names when all else is equal.
    score -= minOf(n.length, 60)

    return maxOf(score, 1)
}

/**
 * The channels of a list.
 *
 * "All", "Favorites" and "Recent" are built in; any other name is a playlist group.
 * [favs] is the set of favourite channel URLs; it's used by the "Favorites" branch.
 */
fun filterChannels(
    g: String,
    channels: List<Channel>,
    recent: List<String>,
    favs: Set<String> = emptySet()
): List<Channel> = when (g) {
    "All" -> channels
    "Favorites" -> channels.filter { it.url in favs }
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
