package com.noircipher.ivytv

import java.io.ByteArrayOutputStream
import java.text.Normalizer

private val COMBINING_MARKS = Regex("\\p{Mn}+")

/** Lower-cases and strips accents, so "Télé" is found by "tele". */
fun normalizeForSearch(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(COMBINING_MARKS, "").lowercase()

/** The matching and ranking in rust/src/search.rs. */
private object NativeSearch {
    init { System.loadLibrary("ivytv_core") }

    @JvmStatic external fun nonAscii(table: Long): ByteArray
    @JvmStatic external fun create(table: Long, originals: ByteArray, normalised: ByteArray): Long
    @JvmStatic external fun destroy(id: Long)
    @JvmStatic external fun search(id: Long, query: ByteArray, limit: Int): IntArray
}

/**
 * Search over a fixed channel list. The names and groups are normalised here once, then matched and
 * ranked in Rust.
 *
 * Every word of the query must match the channel's name or its group. A name match outranks a group match,
 * a match at the start of a word outranks one in the middle, and shorter names win ties.
 */
class SearchIndex(private val table: ChannelTable) {
    private val id: Long = run {
        // Only names that are not plain ASCII come here, so accents and capitals follow Kotlin's own rules.
        val originals = NativeSearch.nonAscii(table.handle)
        NativeSearch.create(table.handle, originals, normalised(originals))
    }

    fun search(query: String, limit: Int = 60): List<Channel> =
        NativeSearch.search(id, normalizeForSearch(query).toByteArray(), limit).map { table[it] }

    /** Lower-cases and strips accents from each zero-terminated entry. */
    private fun normalised(packed: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(packed.size)
        var start = 0
        for (i in packed.indices) {
            if (packed[i] == 0.toByte()) {
                val field = normalizeForSearch(String(packed, start, i - start)).replace("\u0000", "")
                out.write(field.toByteArray())
                out.write(0)
                start = i + 1
            }
        }
        return out.toByteArray()
    }

    /** Frees the Rust copy; searching afterwards finds nothing. */
    fun close() = NativeSearch.destroy(id)

    protected fun finalize() = close()
}
