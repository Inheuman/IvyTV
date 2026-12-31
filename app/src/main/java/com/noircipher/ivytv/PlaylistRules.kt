package com.noircipher.ivytv

import android.content.SharedPreferences

/** The position of another playlist with the same link, or -1. [except] is the one being edited. */
fun duplicatePlaylist(playlists: List<Playlist>, url: String, except: Int = -1): Int {
    val link = url.trim()
    return playlists.indices.firstOrNull { it != except && playlists[it].url.trim() == link } ?: -1
}

/** One entry per link; the first one wins. */
fun distinctPlaylists(playlists: List<Playlist>): List<Playlist> = playlists.distinctBy { it.url.trim() }

/** Carries what is remembered about a playlist over to its new link. */
fun movePlaylistSettings(prefs: SharedPreferences, oldHash: Int, newHash: Int) {
    val e = prefs.edit()
    prefs.getString(Keys.lastUrl(oldHash), null)?.let { e.putString(Keys.lastUrl(newHash), it) }
    prefs.getString(Keys.context(oldHash), null)?.let { e.putString(Keys.context(newHash), it) }
    e.remove(Keys.lastUrl(oldHash)).remove(Keys.context(oldHash)).remove(Keys.fetched(oldHash)).apply()
}

/** Carries the pinned and hidden channel sets of a category over to its new link. */
fun moveCategorySets(prefs: SharedPreferences, oldUrl: String, newUrl: String) {
    val e = prefs.edit()
    prefs.getStringSet(Keys.pinned(oldUrl), null)?.let { e.putStringSet(Keys.pinned(newUrl), it) }
    prefs.getStringSet(Keys.hidden(oldUrl), null)?.let { e.putStringSet(Keys.hidden(newUrl), it) }
    e.remove(Keys.pinned(oldUrl)).remove(Keys.hidden(oldUrl)).apply()
}

/** [value] moved to the front of [list], without repeats, keeping at most [max]. */
fun pushFront(list: List<String>, value: String, max: Int): List<String> =
    (listOf(value) + list).distinct().take(max)

/** What a playlist's last channel and category are stored under: its link, so it survives reordering. */
fun playlistId(url: String): Int = url.trim().hashCode()

/**
 * Earlier versions stored the last channel and category by the playlist's position. This moves them to its
 * link, once. [saved] must be the list as stored, duplicates included, so that the positions still match.
 */
fun moveMemoryToLinks(prefs: SharedPreferences, saved: List<Playlist>) {
    if (prefs.getBoolean(Keys.MEMORY_BY_LINK, false)) return
    // Read everything before writing anything.
    val old = saved.indices.map { i ->
        prefs.getString(Keys.lastUrl(i), null) to prefs.getString(Keys.context(i), null)
    }
    val e = prefs.edit()
    saved.indices.forEach { i -> e.remove(Keys.lastUrl(i)).remove(Keys.context(i)) }
    saved.forEachIndexed { i, playlist ->
        // A link saved twice keeps what its first entry remembered.
        if (duplicatePlaylist(saved.take(i), playlist.url) >= 0) return@forEachIndexed
        val id = playlistId(playlist.url)
        old[i].first?.let { e.putString(Keys.lastUrl(id), it) }
        old[i].second?.let { e.putString(Keys.context(id), it) }
    }
    e.putBoolean(Keys.MEMORY_BY_LINK, true).apply()
}

/** Drops what was remembered about a removed playlist. */
fun forgetPlaylist(prefs: SharedPreferences, url: String) {
    val id = playlistId(url)
    prefs.edit()
        .remove(Keys.lastUrl(id)).remove(Keys.context(id)).remove(Keys.fetched(id))
        .remove(Keys.pinned(url)).remove(Keys.hidden(url))
        .apply()
}
