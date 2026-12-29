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

    @JvmStatic external fun create(packed: ByteArray): Long
    @JvmStatic external fun destroy(id: Long)
    @JvmStatic external fun search(id: Long, query: ByteArray, limit: Int): IntArray
}

/**
 * Search over a fixed channel list. Names are normalised here once, then matched and ranked in Rust.
 *
 * Every word of the query must match the channel's name or its group. A name match outranks a group match,
 * a match at the start of a word outranks one in the middle, and shorter names win ties.
 */
class SearchIndex(private val channels: List<Channel>) {
    private val id: Long = run {
        val packed = ByteArrayOutputStream()
        val groups = HashMap<String, ByteArray>()
        fun encode(s: String) = normalizeForSearch(s).replace("\u0000", "").toByteArray()
        for (channel in channels) {
            packed.write(encode(channel.name))
            packed.write(0)
            packed.write(groups.getOrPut(channel.group) { encode(channel.group) })
            packed.write(0)
        }
        NativeSearch.create(packed.toByteArray())
    }

    fun search(query: String, limit: Int = 60): List<Channel> =
        NativeSearch.search(id, normalizeForSearch(query).toByteArray(), limit).map { channels[it] }

    /** Frees the Rust copy; searching afterwards finds nothing. */
    fun close() = NativeSearch.destroy(id)

    protected fun finalize() = close()
}
