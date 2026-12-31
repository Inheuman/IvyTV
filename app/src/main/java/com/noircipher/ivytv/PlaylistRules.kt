package com.noircipher.ivytv

import android.content.SharedPreferences
import java.io.File
import java.security.MessageDigest

/** The position of another playlist with the same link, or -1. [except] is the one being edited. */
fun duplicatePlaylist(playlists: List<Playlist>, url: String, except: Int = -1): Int {
    val link = url.trim()
    return playlists.indices.firstOrNull { it != except && playlists[it].url.trim() == link } ?: -1
}

/** One entry per link; the first one wins. */
fun distinctPlaylists(playlists: List<Playlist>): List<Playlist> = playlists.distinctBy { it.url.trim() }

/** Carries what is remembered about a playlist over to its new link. */
fun movePlaylistSettings(prefs: SharedPreferences, oldId: String, newId: String) {
    val e = prefs.edit()
    prefs.getString(Keys.lastUrl(oldId), null)?.let { e.putString(Keys.lastUrl(newId), it) }
    prefs.getString(Keys.context(oldId), null)?.let { e.putString(Keys.context(newId), it) }
    e.remove(Keys.lastUrl(oldId)).remove(Keys.context(oldId)).remove(Keys.fetched(oldId)).apply()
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

/** What a playlist's last channel, category and freshness are stored under: a SHA-256 fingerprint
 *  of its link, so it survives reordering. (A 32-bit link hash was used before; two different
 *  links can share one, and they would then read and overwrite each other's saved copy.) */
fun playlistId(url: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray())
    val out = CharArray(64)
    for ((i, byte) in digest.withIndex()) {
        out[i * 2] = HEX_DIGITS[byte.toInt() shr 4 and 0xF]
        out[i * 2 + 1] = HEX_DIGITS[byte.toInt() and 0xF]
    }
    return String(out)
}

private const val HEX_DIGITS = "0123456789abcdef"

/** The saved copy of a playlist, keyed like everything else about it. */
fun playlistCache(dir: File, url: String): File = File(dir, "pl_${playlistId(url)}.m3u")

/**
 * Older versions keyed everything about a playlist by its 32-bit link hash. This runs once and
 * moves what was remembered, and the saved copy, over to the fingerprint names.
 */
fun migrateHashIds(prefs: SharedPreferences, filesDir: File, saved: List<Playlist>) {
    if (prefs.getBoolean(Keys.HASHED_IDS, false)) return
    for (playlist in distinctPlaylists(saved)) {
        val link = playlist.url.trim()
        val oldId = link.hashCode().toString()
        val newId = playlistId(link)
        val e = prefs.edit()
        prefs.getString(Keys.lastUrl(oldId), null)?.let { e.putString(Keys.lastUrl(newId), it) }
        prefs.getString(Keys.context(oldId), null)?.let { e.putString(Keys.context(newId), it) }
        prefs.getLong(Keys.fetched(oldId), 0L).takeIf { it != 0L }?.let { e.putLong(Keys.fetched(newId), it) }
        e.remove(Keys.lastUrl(oldId)).remove(Keys.context(oldId)).remove(Keys.fetched(oldId)).apply()
        // The saved copy moves with it; a rename that finds either side missing is simply skipped.
        File(filesDir, "pl_$oldId.m3u").renameTo(playlistCache(filesDir, link))
    }
    prefs.edit().putBoolean(Keys.HASHED_IDS, true).apply()
}

/**
 * Earlier versions stored the last channel and category by the playlist's position. This moves them to its
 * link, once. [saved] must be the list as stored, duplicates included, so that the positions still match.
 */
fun moveMemoryToLinks(prefs: SharedPreferences, saved: List<Playlist>) {
    if (prefs.getBoolean(Keys.MEMORY_BY_LINK, false)) return
    // Read everything before writing anything.
    val old = saved.indices.map { i ->
        prefs.getString(Keys.lastUrl(i.toString()), null) to prefs.getString(Keys.context(i.toString()), null)
    }
    val e = prefs.edit()
    saved.indices.forEach { i -> e.remove(Keys.lastUrl(i.toString())).remove(Keys.context(i.toString())) }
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
