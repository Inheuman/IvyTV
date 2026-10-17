package com.noircipher.ivytv

/**
 * Which cards to warm for a row whose visible window is [first]..[last]: [ahead] cards past the edge it is
 * travelling towards and [behind] past the other one, clamped to the list. Empty when the list is empty.
 */
fun prefetchRange(first: Int, last: Int, forward: Boolean, lastIndex: Int, ahead: Int, behind: Int): IntRange {
    if (lastIndex < 0) return IntRange.EMPTY
    val from = if (forward) first - behind else first - ahead
    val to = if (forward) last + ahead else last + behind
    return from.coerceAtLeast(0)..to.coerceAtMost(lastIndex)
}
