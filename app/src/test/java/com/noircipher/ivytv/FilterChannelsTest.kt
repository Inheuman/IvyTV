package com.noircipher.ivytv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterChannelsTest {

    private val a = Channel("A", "u/a", "News", null)
    private val b = Channel("B", "u/b", "Sports", null)
    private val c = Channel("C", "u/c", "News", null)
    private val all = listOf(a, b, c)

    @Test fun allReturnsEverything() =
        assertEquals(all, filterChannels("All", all, emptyList(), ""))

    @Test fun favoritesKeepsOnlyFavourites() =
        assertEquals(listOf(b), filterChannels("Favorites", all, emptyList(), "", setOf("u/b")))

    @Test fun recentFollowsRecentOrderAndSkipsMissing() =
        assertEquals(listOf(c, a), filterChannels("Recent", all, listOf("u/c", "gone", "u/a"), ""))

    @Test fun playlistGroupFiltersByGroup() =
        assertEquals(listOf(a, c), filterChannels("News", all, emptyList(), ""))

    @Test fun unknownGroupIsEmpty() =
        assertTrue(filterChannels("Gone", all, emptyList(), "").isEmpty())
}

class MatchScoreTest {
    @Test fun nonSubsequenceIsZero() = assertEquals(0, matchScore("Eurosport", "xyz"))
    @Test fun prefixOutscoresScattered() =
        assertTrue(matchScore("Sports One", "spo") > matchScore("Eurosport", "spo"))
    @Test fun exactNameWins() = assertTrue(matchScore("HBO", "hbo") > matchScore("HBO Max", "hbo"))
}
