package com.example.tviptv

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable

@Immutable
data class Channel(val name: String, val url: String, val group: String, val logo: String?)

@Immutable
data class Playlist(val name: String, val url: String)

/** Reads an M3U playlist into channels (duplicate stream links are dropped). */
object M3u {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): List<Channel> {
        val out = mutableListOf<Channel>()
        var meta: String? = null
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("#EXTINF")) {
                meta = l
            } else if (l.isNotEmpty() && !l.startsWith("#") && meta != null) {
                val a = attr.findAll(meta).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                out += Channel(
                    meta.substringAfterLast(",").trim().ifEmpty { "Channel" }, l,
                    a["group-title"]?.ifBlank { null } ?: "Other", a["tvg-logo"]?.ifBlank { null }
                )
                meta = null
            }
        }
        return out.distinctBy { it.url }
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
 *  - Scores favour:
 *      · prefix matches (query is the start of the name)
 *      · tight clustering (query characters close together)
 *      · matches at word boundaries (after a space, dash, or underscore)
 *  - Returns 0 when the query is not a subsequence of the name.
 *
 * Examples (name, query → score band):
 *   "ESPN HD",       "espn"    → high    (prefix, tight cluster)
 *   "ESPN2 HD",      "espn"    → high    (prefix, tight cluster)
 *   "Fox Sports 1",  "fs1"     → medium  (boundary matches with gaps)
 *   "Extra Sports",  "espn"    → low     (matches spread far apart)
 *   "Discovery",     "xyz"     → 0       (no subsequence)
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

    // Score in three passes, each adding to a running total.
    var score = 100

    // Pass 1: prefix match.
    if (n.startsWith(q)) score += 500

    // Pass 2: boundary-aware subsequence match.
    // Prefer positions where the matched character is either at a word boundary
    // (start of name, or just after space / dash / underscore / dot / paren).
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
                val gap = idx - lastMatch - 1
                totalGap += gap
            }
            lastMatch = idx
            queryIdx++
        }
    }

    // Rewards
    score += boundaryHits * 80
    score -= totalGap * 3

    // Pass 3: full-name exact match gets a big bonus.
    if (n == q) score += 2000

    // Pass 4: prefer shorter names when all else is equal, so "ESPN" beats "ESPN Extra HD".
    // (Capped so long names aren't penalised infinitely.)
    score -= minOf(n.length, 60)

    return maxOf(score, 1)
}

/**
 * The channels of a list.
 *
 * "All", "Recent" and "Search" are built in; any other name is a playlist group.
 * Search uses [matchScore] to rank results — the best match comes first, so
 * typing "fs1" surfaces "Fox Sports 1" above other partial matches.
 */
fun filterChannels(g: String, channels: List<Channel>, recent: List<String>, q: String): List<Channel> = when (g) {
    "All" -> channels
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
                .take(300)   // cap results so huge playlists don't produce unwieldy lists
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
