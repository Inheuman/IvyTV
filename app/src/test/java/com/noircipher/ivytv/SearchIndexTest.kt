package com.noircipher.ivytv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexTest {

    private fun ch(name: String, group: String = "General") = Channel(name, "http://x/$name", group, null)

    private val list = listOf(
        ch("BBC One", "UK"),
        ch("BBC News", "News"),
        ch("CNN International", "News"),
        ch("Sky Sports Main Event", "Sports"),
        ch("Eurosport 1", "Sports"),
        ch("Télé Paris", "France"),
        ch("HBO", "Movies"),
        ch("Hallmark Best Of", "Movies"),
    )
    private val index = SearchIndex(list)

    private fun names(q: String) = index.search(q).map { it.name }

    @Test fun blankQueryFindsNothing() {
        assertTrue(names("").isEmpty())
        assertTrue(names("   ").isEmpty())
    }

    @Test fun matchAtWordStartBeatsMatchInsideAWord() {
        // "sport" starts a word in "Sky Sports ..." but sits inside "Eurosport 1".
        assertEquals(listOf("Sky Sports Main Event", "Eurosport 1"), names("sport"))
    }

    @Test fun nameMatchOutranksGroupMatch() {
        // BBC News matches by name; CNN International only because it sits in the News group.
        assertEquals(listOf("BBC News", "CNN International"), names("news"))
    }

    @Test fun allWordsMustMatch() {
        assertEquals(listOf("BBC News"), names("bbc news"))
        assertTrue(names("bbc cnn").isEmpty())
    }

    @Test fun groupNameIsSearchable() {
        val r = names("movies")
        assertTrue(r.containsAll(listOf("HBO", "Hallmark Best Of")))
    }

    @Test fun accentsAreIgnoredBothWays() {
        assertEquals(listOf("Télé Paris"), names("tele"))
        assertEquals(listOf("Télé Paris"), names("télé"))
    }

    @Test fun shortQueryDoesNotMatchScatteredLetters() {
        // "hb" is a prefix of HBO but must not match "Hallmark Best Of" by scattering h..b.
        assertEquals(listOf("HBO"), names("hb"))
    }

    @Test fun longerWordAllowsFuzzyMatchButExactComesFirst() {
        assertEquals(listOf("HBO", "Hallmark Best Of"), names("hbo"))
    }

    @Test fun limitIsRespected() {
        assertEquals(2, index.search("b", 2).size)
    }

    @Test fun equalScoresKeepPlaylistOrder() {
        val same = SearchIndex(listOf(ch("Alpha 1"), ch("Alpha 2"), ch("Alpha 3")))
        assertEquals(listOf("Alpha 1", "Alpha 2", "Alpha 3"), same.search("alpha").map { it.name })
    }
}
