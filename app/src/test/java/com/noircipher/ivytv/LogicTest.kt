package com.noircipher.ivytv

import org.junit.Assert.assertEquals
import org.junit.Test

class LogicTest {
    private val list = listOf(Playlist("One", "http://a"), Playlist("Two", "http://b"))

    @Test fun sameLinkIsFoundEvenWithSpaces() {
        assertEquals(1, duplicatePlaylist(list, "  http://b "))
        assertEquals(-1, duplicatePlaylist(list, "http://c"))
    }

    @Test fun editingAPlaylistIgnoresItself() {
        assertEquals(-1, duplicatePlaylist(list, "http://a", except = 0))
        assertEquals(0, duplicatePlaylist(list, "http://a", except = 1))
    }

    @Test fun savedDuplicatesAreDropped() =
        assertEquals(list, distinctPlaylists(list + Playlist("Again", "http://a")))

    @Test fun memoryMovesFromPositionToLink() {
        val prefs = FakePrefs()
        prefs.edit().putString(Keys.lastUrl(0), "ch-a").putString(Keys.context(0), "News")
            .putString(Keys.lastUrl(1), "ch-b").apply()
        moveMemoryToLinks(prefs, list)
        assertEquals("ch-a", prefs.getString(Keys.lastUrl(playlistId("http://a")), null))
        assertEquals("News", prefs.getString(Keys.context(playlistId("http://a")), null))
        assertEquals("ch-b", prefs.getString(Keys.lastUrl(playlistId("http://b")), null))
        assertEquals(null, prefs.getString(Keys.lastUrl(0), null))

        // Removing the first playlist leaves the second one's memory alone.
        forgetPlaylist(prefs, "http://a")
        moveMemoryToLinks(prefs, list.drop(1))
        assertEquals("ch-b", prefs.getString(Keys.lastUrl(playlistId("http://b")), null))
        assertEquals(null, prefs.getString(Keys.context(playlistId("http://a")), null))
    }

    @Test fun historyIsNewestFirstWithoutRepeats() =
        assertEquals(listOf("c", "a"), pushFront(listOf("a", "c", "b"), "c", 2))

    @Test fun arrangedAppsKeepNewOnesAtTheEnd() =
        assertEquals(listOf("c", "a", "b", "d"), arranged(listOf("a", "b", "c", "d"), listOf("c", "a")) { it })

    @Test fun movingStopsAtTheEnds() {
        assertEquals(listOf("b", "a", "c"), moved(listOf("a", "b", "c"), "b", -1))
        assertEquals(listOf("a", "c", "b"), moved(listOf("a", "b", "c"), "b", 9))
        assertEquals(listOf("a"), moved(listOf("a"), "gone", 1))
    }
}
