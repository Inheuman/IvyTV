package com.noircipher.ivytv

import java.text.Normalizer

private val COMBINING_MARKS = Regex("\\p{Mn}+")

/** Lower-cases and strips accents, so "Télé" is found by "tele". */
fun normalizeForSearch(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(COMBINING_MARKS, "").lowercase()

private fun isBoundary(c: Char) = c == ' ' || c == '-' || c == '_' || c == '.' || c == '(' || c == '/' || c == '+'

/** How well one query word matches a name. 0 = no match. */
internal fun wordScore(name: String, word: String): Int {
    val at = name.indexOf(word)
    if (at >= 0) {
        var s = 400
        if (at == 0) s += 400
        else if (isBoundary(name[at - 1])) s += 250
        val end = at + word.length
        if ((at == 0 || isBoundary(name[at - 1])) && (end == name.length || isBoundary(name[end]))) s += 100
        return s
    }
    // Scattered-letter matching is only trustworthy for longer words ("hbo" would match half the list).
    if (word.length < 3) return 0
    return matchScore(name, word).coerceAtMost(350)
}

/**
 * Search over a fixed channel list. Normalisation happens once, in the constructor, so each keystroke only
 * scans plain strings.
 *
 * Every word of the query must match the channel's name or its group. A name match outranks a group match,
 * a match at the start of a word outranks one in the middle, and shorter names win ties — so "sports"
 * lists channels named "Sports ..." before channels that merely sit in a Sports group.
 */
class SearchIndex(private val channels: List<Channel>) {
    private val names = Array(channels.size) { normalizeForSearch(channels[it].name) }
    private val groups = Array(channels.size) { normalizeForSearch(channels[it].group) }

    fun search(query: String, limit: Int = 60): List<Channel> {
        val words = normalizeForSearch(query).split(' ', '\t').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()

        val scored = ArrayList<Pair<Int, Int>>() // (score, index)
        for (i in channels.indices) {
            var total = 0
            var ok = true
            for (w in words) {
                val byName = wordScore(names[i], w)
                val byGroup = if (groups[i].contains(w)) 120 else 0
                val best = maxOf(byName, byGroup)
                if (best == 0) { ok = false; break }
                total += best
            }
            if (ok) scored.add((total - minOf(names[i].length, 60)) to i)
        }
        // sortedByDescending is stable, so equal scores keep playlist order.
        return scored.sortedByDescending { it.first }.take(limit).map { channels[it.second] }
    }
}
