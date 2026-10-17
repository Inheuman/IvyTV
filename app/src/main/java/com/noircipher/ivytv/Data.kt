package com.noircipher.ivytv

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import java.io.File

@Immutable
data class Channel(val name: String, val url: String, val group: String, val logo: String?)

@Immutable
data class Playlist(val name: String, val url: String)

/** Reads an M3U playlist into channels (duplicate stream links are dropped). */
object M3u {

    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    /** URL schemes we consider valid stream URLs. */
    private val URL_SCHEMES = listOf(
        "http://", "https://",
        "rtsp://", "rtmp://", "rtmps://",
        "udp://", "rtp://", "rtp+udp://",
        "mms://", "mmsh://",
        "file://"
    )

    /** Streams the file line-by-line so a large playlist never loads fully into memory. */
    fun parseFile(file: File): List<Channel> =
        file.bufferedReader().use { reader -> parse(reader.lineSequence()) }

    /** Convenience for callers that already have the text in memory. */
    fun parse(text: String): List<Channel> = parse(text.lineSequence())

    /**
     * Streams lines and yields one [Channel] per URL. Holds at most one pending
     * [Channel]'s metadata in memory at a time, so it stays efficient on very
     * large playlists.
     */
    private fun parse(lines: Sequence<String>): List<Channel> {
        val out = ArrayList<Channel>(1024)

        // Metadata collected from the most recent #EXTINF (and possibly a follow-up
        // #EXTGRP), waiting for the URL line that will complete the entry.
        var pendingName: String? = null
        var pendingGroup: String? = null
        var pendingLogo: String? = null
        var pendingExtGrp: String? = null

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue

            when {
                // File header — nothing to collect.
                line.startsWith("#EXTM3U") -> Unit

                // Main channel metadata line.
                line.startsWith("#EXTINF") -> {
                    val a = attr.findAll(line).associate {
                        it.groupValues[1].lowercase() to it.groupValues[2]
                    }
                    pendingName = line.substringAfterLast(",").trim().ifEmpty { null }
                    pendingGroup = a["group-title"]?.ifBlank { null }
                    pendingLogo = a["tvg-logo"]?.ifBlank { null }
                }

                // Alternative group directive that appears on its own line.
                line.startsWith("#EXTGRP:") -> {
                    pendingExtGrp = line.substringAfter(":").trim().ifBlank { null }
                }

                // Any other directive — ignore.
                line.startsWith("#") -> Unit

                // Stream URL — completes the entry.
                isStreamUrl(line) -> {
                    if (pendingName != null) {
                        out += Channel(
                            name = pendingName,
                            url = line,
                            group = pendingGroup ?: pendingExtGrp ?: "Other",
                            logo = pendingLogo
                        )
                    }
                    pendingName = null
                    pendingGroup = null
                    pendingLogo = null
                    pendingExtGrp = null
                }
            }
        }

        return out.distinctBy { it.url }
    }

    private fun isStreamUrl(line: String): Boolean =
        URL_SCHEMES.any { line.startsWith(it, ignoreCase = true) }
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
 * "All", "Favorites", "Recent" and "Search" are built in; any other name is a playlist group.
 * Search uses [matchScore] to rank results — the best match comes first.
 * [favs] is the set of favourite channel URLs; it's used by the "Favorites" branch.
 */
fun filterChannels(
    g: String,
    channels: List<Channel>,
    recent: List<String>,
    q: String,
    favs: Set<String> = emptySet()
): List<Channel> = when (g) {
    "All" -> channels
    "Favorites" -> channels.filter { it.url in favs }
    "Recent" -> {
        val byUrl = channels.associateBy { it.url }
        recent.mapNotNull { byUrl[it] }
    }
    "Search" -> {
        if (q.isBlank()) emptyList() else {
            channels
                .asSequence()
                .mapNotNull { ch ->
                    val s = matchScore(ch.name, q)
                    if (s > 0) ch to s else null
                }
                .sortedByDescending { it.second }
                .take(300)
                .map { it.first }
                .toList()
        }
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
