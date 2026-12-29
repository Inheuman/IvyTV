package com.noircipher.ivytv

import org.junit.After
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Exercises the native channel table (rust/src/table.rs). Skipped where the native library cannot be loaded. */
class FilterChannelsTest {

    private val a = Channel("A", "u/a", "News", null)
    private val b = Channel("B", "u/b", "Sports", null)
    private val c = Channel("C", "u/c", "News", null)
    private var opened: ChannelTable? = null

    /** A table with the three channels, or the test is skipped. */
    private fun table(): ChannelTable {
        val table = runCatching { ChannelTable.of(listOf(a, b, c)) }.getOrNull()
        assumeTrue("the native library is not available on this machine", table != null)
        opened = table
        return table!!
    }

    @After fun closeTable() {
        opened?.close()
    }

    @Test fun rowsComeBackAsWritten() {
        val t = table()
        assertEquals(listOf(a, b, c), t.window(0, 10))
        assertEquals(b, t[1])
        assertEquals("u/c", t.url(2))
        assertEquals(1, t.indexOfUrl("u/b"))
        assertEquals(-1, t.indexOfUrl("gone"))
    }

    @Test fun allReturnsEverything() =
        assertEquals(listOf(a, b, c), filterChannels("All", table(), emptyList()).window(0, 10))

    @Test fun favouritesKeepOnlyFavouritesInPlaylistOrder() {
        val t = table()
        assertEquals(listOf(b), filterChannels("Favourites", t, emptyList(), setOf("u/b")).window(0, 10))
        assertEquals(listOf(a, c), t.favourites(setOf("u/c", "u/a")).window(0, 10))
    }

    @Test fun recentFollowsRecentOrderAndSkipsMissing() =
        assertEquals(listOf(c, a), filterChannels("Recent", table(), listOf("u/c", "gone", "u/a")).window(0, 10))

    @Test fun playlistGroupFiltersByGroup() {
        val t = table()
        val news = filterChannels("News", t, emptyList())
        assertEquals(listOf(a, c), news.window(0, 10))
        assertEquals(listOf("News", "Sports"), t.groupNames())
        // Positions in a group are relative to the group, and its links are found through the table.
        assertEquals(1, news.indexOfUrl("u/c"))
        assertEquals("u/a", news.urlAt(0))
        assertEquals(-1, news.indexOfUrl("u/b"))
    }

    @Test fun unknownGroupIsEmpty() =
        assertTrue(filterChannels("Gone", table(), emptyList()).isEmpty())

    @Test fun parsesAPlaylistFileAndSearchesIt() {
        val file = File.createTempFile("ivy", ".m3u")
        try {
            file.writeText(
                "#EXTM3U\n#EXTINF:-1 group-title=\"UK\",BBC One\nhttp://x/1\n" +
                    "#EXTINF:-1 group-title=\"News\",BBC News\nhttp://x/2\n#EXTINF:-1 group-title=\"News\",CNN\nhttp://x/2\n"
            )
            val table = runCatching { ChannelTable.parse(file) }.getOrNull()
            assumeTrue("the native library is not available on this machine", table != null)
            opened = table
            // A link that appears twice is kept once, as before.
            assertEquals(2, table!!.size)
            assertEquals(listOf("News", "UK"), table.groupNames())
            assertEquals(Channel("BBC News", "http://x/2", "News", null), table[1])
            val index = SearchIndex(table)
            try {
                assertEquals(listOf("BBC One", "BBC News"), index.search("bbc").map { it.name })
                assertEquals(listOf(Channel("BBC One", "http://x/1", "UK", null)), index.search("uk"))
            } finally {
                index.close()
            }
        } finally {
            file.delete()
        }
    }

    @Test fun closingFreesTheTable() {
        val t = table()
        t.close()
        assertTrue(runCatching { t[0] }.isFailure)
        opened = null
    }
}
