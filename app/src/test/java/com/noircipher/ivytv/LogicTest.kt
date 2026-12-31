package com.noircipher.ivytv

import java.io.File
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
        prefs.edit().putString(Keys.lastUrl("0"), "ch-a").putString(Keys.context("0"), "News")
            .putString(Keys.lastUrl("1"), "ch-b").apply()
        moveMemoryToLinks(prefs, list)
        assertEquals("ch-a", prefs.getString(Keys.lastUrl(playlistId("http://a")), null))
        assertEquals("News", prefs.getString(Keys.context(playlistId("http://a")), null))
        assertEquals("ch-b", prefs.getString(Keys.lastUrl(playlistId("http://b")), null))
        assertEquals(null, prefs.getString(Keys.lastUrl("0"), null))

        // Removing the first playlist leaves the second one's memory alone.
        forgetPlaylist(prefs, "http://a")
        moveMemoryToLinks(prefs, list.drop(1))
        assertEquals("ch-b", prefs.getString(Keys.lastUrl(playlistId("http://b")), null))
        assertEquals(null, prefs.getString(Keys.context(playlistId("http://a")), null))
    }

    @Test fun hashIdsMigrateToFingerprints() {
        val prefs = FakePrefs()
        // What an older version wrote: keys and freshness under the 32-bit link hash.
        val link = "http://a"
        prefs.edit().putString("lasturl_${link.hashCode()}", "ch-a")
            .putString("ctx_${link.hashCode()}", "News")
            .putLong("fetched_${link.hashCode()}", 123L).apply()
        migrateHashIds(prefs, File("no-such-dir"), list)
        assertEquals("ch-a", prefs.getString(Keys.lastUrl(playlistId(link)), null))
        assertEquals("News", prefs.getString(Keys.context(playlistId(link)), null))
        assertEquals(123L, prefs.getLong(Keys.fetched(playlistId(link)), 0L))
        assertEquals(null, prefs.getString("lasturl_${link.hashCode()}", null))
        // A second run is a no-op.
        migrateHashIds(prefs, File("no-such-dir"), list)
        assertEquals("ch-a", prefs.getString(Keys.lastUrl(playlistId(link)), null))
    }

    @Test fun aPlaylistRecordKeepsItsShapeWithOddInput() {
        val prefs = FakePrefs()
        savePlaylists(prefs, listOf(Playlist("A\tB\nC", "http://x\n")))
        assertEquals("A B C\thttp://x", prefs.getString(Keys.PLAYLISTS, null))
        assertEquals(listOf(Playlist("A B C", "http://x")), loadPlaylists(prefs))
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
