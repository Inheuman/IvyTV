package com.noircipher.ivytv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefetchRangeTest {

    @Test fun forwardLooksFarAheadAndLittleBehind() =
        assertEquals(46..74, prefetchRange(first = 50, last = 60, forward = true, lastIndex = 200, ahead = 14, behind = 4))

    @Test fun backwardLooksFarBehindAndLittleAhead() =
        assertEquals(36..64, prefetchRange(first = 50, last = 60, forward = false, lastIndex = 200, ahead = 14, behind = 4))

    @Test fun clampsAtTheStart() =
        assertEquals(0..4, prefetchRange(first = 0, last = 0, forward = false, lastIndex = 200, ahead = 14, behind = 4))

    @Test fun clampsAtTheEnd() =
        assertEquals(191..200, prefetchRange(first = 195, last = 199, forward = true, lastIndex = 200, ahead = 14, behind = 4))

    @Test fun neverExceedsTheList() {
        val r = prefetchRange(first = 2, last = 8, forward = true, lastIndex = 10, ahead = 14, behind = 4)
        assertEquals(0, r.first)
        assertEquals(10, r.last)
    }

    @Test fun emptyListGivesEmptyRange() =
        assertTrue(prefetchRange(0, 0, true, -1, 14, 4).isEmpty())
}
