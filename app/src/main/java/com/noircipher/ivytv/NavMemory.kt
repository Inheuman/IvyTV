package com.noircipher.ivytv

import android.os.SystemClock

/** The last focused channel in each category, kept until the navigation has been closed for 6 seconds. */
internal object NavMemory {
    private const val KEEP_MS = 6_000L
    private val playlists = HashMap<String, HashMap<String, String>>()
    private var closedAt: Long? = null

    /** Category name to channel URL, for one playlist. Call when the navigation opens. */
    fun open(playlist: String): HashMap<String, String> {
        val closed = closedAt
        if (closed != null && SystemClock.elapsedRealtime() - closed > KEEP_MS) playlists.clear()
        closedAt = null
        return playlists.getOrPut(playlist) { HashMap() }
    }

    fun close() {
        closedAt = SystemClock.elapsedRealtime()
    }
}
