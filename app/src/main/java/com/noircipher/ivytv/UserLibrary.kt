package com.noircipher.ivytv

import android.content.SharedPreferences
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private const val MAX_HISTORY = 50
private const val MAX_SEARCH_PICKS = 6

/** The viewer's favourites, watch history and search picks, saved as they change. */
@Stable
class UserLibrary(private val prefs: SharedPreferences) {
    var favourites: Set<String> by mutableStateOf(prefs.getStringSet(Keys.FAVOURITES, emptySet()).orEmpty().toSet())
        private set

    /** Links of watched channels, newest first. */
    var recent: List<String> by mutableStateOf(prefs.lines(Keys.RECENT))
        private set

    /** Links of channels picked from search, newest first. */
    var searchPicks: List<String> by mutableStateOf(prefs.lines(Keys.RECENT_SEARCHES))
        private set

    fun toggleFavourite(url: String) {
        favourites = if (url in favourites) favourites - url else favourites + url
        prefs.edit().putStringSet(Keys.FAVOURITES, favourites).apply()
    }

    fun watched(url: String) {
        val updated = pushFront(recent, url, MAX_HISTORY)
        if (updated == recent) return
        recent = updated
        prefs.putLines(Keys.RECENT, updated)
    }

    fun pickedInSearch(url: String) {
        searchPicks = pushFront(searchPicks, url, MAX_SEARCH_PICKS)
        prefs.putLines(Keys.RECENT_SEARCHES, searchPicks)
    }

    fun clearSearchPicks() {
        searchPicks = emptyList()
        prefs.edit().remove(Keys.RECENT_SEARCHES).apply()
    }

    /** Forgets every watched channel: the "Recent" row and category empty out. */
    fun clearRecent() {
        recent = emptyList()
        prefs.edit().remove(Keys.RECENT).apply()
    }
}
