package com.example.tviptv

import android.content.SharedPreferences

data class Channel(val name: String, val url: String, val group: String, val logo: String?)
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

/** The channels of a list. "All", "Recent" and "Search" are built in; any other name is a playlist group. */
fun filterChannels(g: String, channels: List<Channel>, recent: List<String>, q: String): List<Channel> = when (g) {
    "All" -> channels
    "Recent" -> {
        val byUrl = channels.associateBy { it.url }
        recent.mapNotNull { byUrl[it] }
    }
    "Search" -> if (q.isBlank()) emptyList() else channels.filter { it.name.contains(q, true) }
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
