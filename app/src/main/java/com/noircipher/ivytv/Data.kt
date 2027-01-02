package com.noircipher.ivytv

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

@Immutable
data class Channel(val name: String, val url: String, val group: String, val logo: String?)

@Immutable
data class Playlist(val name: String, val url: String)

/**
 * The playlist the app offers out of the box. It is not written to the saved list on its own: the
 * start screen offers to continue with it, and once added it is a playlist like any other, so it
 * can be removed again through the usual "Remove playlist" and stays removed.
 */
val DefaultPlaylist = Playlist("Global", "https://iptv-org.github.io/iptv/index.m3u")

/** The native functions of rust/src/table.rs, reached through [ChannelTable]. */
private object NativeTable {
    init { System.loadLibrary("ivytv_core") }

    @JvmStatic external fun parse(path: ByteArray): Long
    @JvmStatic external fun fromPacked(packed: ByteArray): Long
    @JvmStatic external fun close(id: Long)
    @JvmStatic external fun size(id: Long): Int
    /** Writes name, link, group and logo of one channel into [out]; all null when there is no such channel. */
    @JvmStatic external fun row(id: Long, index: Int, out: Array<String?>)
    @JvmStatic external fun url(id: Long, index: Int): String?
    @JvmStatic external fun indexOfUrl(id: Long, url: ByteArray): Int
    @JvmStatic external fun group(id: Long, name: ByteArray): IntArray
    @JvmStatic external fun groupNames(id: Long): Array<String>
    @JvmStatic external fun positions(id: Long, urls: ByteArray): IntArray
    @JvmStatic external fun rows(id: Long, positions: IntArray): ByteArray

    /** One reusable row buffer per thread, so copying a channel out needs no new String[4] each time. */
    internal val rowBuffer = object : ThreadLocal<Array<String?>>() {
        override fun initialValue(): Array<String?> = arrayOfNulls(4)
    }
}

/**
 * A parsed playlist held in native memory (rust/src/table.rs). The Java heap holds only this object: a
 * channel is copied out when it is shown, with [get], [url] or [window], and groups, favourites and
 * recent channels are handled as positions.
 */
class ChannelTable private constructor(private var id: Long, val size: Int) : AutoCloseable {

    /** The channel at [index]. */
    operator fun get(index: Int): Channel {
        val fields = NativeTable.rowBuffer.get()
        fields.fill(null)
        NativeTable.row(id, index, fields)
        check(fields[0] != null) { "This channel table has been closed" }
        return Channel(fields[0]!!, fields[1]!!, fields[2]!!, fields[3]!!.ifEmpty { null })
    }

    /** The link of the channel at [index]. */
    fun url(index: Int): String =
        NativeTable.url(id, index) ?: throw IllegalStateException("This channel table has been closed")

    /** The position of the channel with this link, or -1. */
    fun indexOfUrl(link: String): Int = NativeTable.indexOfUrl(id, link.toByteArray())

    /** The whole playlist. */
    fun all(): ChannelList = ChannelList(this)

    /** The channels of one group, in playlist order. A group that is not in the playlist gives an empty list. */
    fun group(name: String): ChannelList = ChannelList(this, NativeTable.group(id, name.toByteArray()))

    /** Every group in the playlist, in name order. */
    fun groupNames(): List<String> = NativeTable.groupNames(id).toList()

    /** The channels with these links, in the order given. Links that are not in the playlist are skipped. */
    fun withLinks(links: Collection<String>): ChannelList =
        ChannelList(this, NativeTable.positions(id, pack(links)))

    /** The channels whose link is in [links], in playlist order. */
    fun favourites(links: Set<String>): ChannelList =
        ChannelList(this, NativeTable.positions(id, pack(links)).sortedArray())

    /** Up to [count] channels from [start] on, copied out of the table for a row of cards. */
    fun window(start: Int, count: Int): List<Channel> {
        val from = start.coerceIn(0, size)
        val until = (start + count).coerceIn(from, size)
        return rows(IntArray(until - from) { from + it })
    }

    /** Names and groups of every channel, in the form the search index is built from. */
    internal val handle: Long get() = id

    /** Several channels with one call into Rust. */
    internal fun rows(positions: IntArray): List<Channel> {
        if (positions.isEmpty()) return emptyList()
        val data = NativeTable.rows(id, positions)
        var start = 0
        fun next(): String {
            var end = start
            while (data[end] != 0.toByte()) end++
            val text = String(data, start, end - start)
            start = end + 1
            return text
        }
        val out = ArrayList<Channel>(positions.size)
        while (start < data.size) {
            val name = next()
            val url = next()
            val group = next()
            out.add(Channel(name, url, group, next().ifEmpty { null }))
        }
        check(out.size == positions.size) { "This channel table has been closed" }
        return out
    }

    /** Frees the native memory. The table cannot be read afterwards. */
    override fun close() {
        synchronized(this) {
            if (id != 0L) {
                NativeTable.close(id)
                id = 0L
            }
        }
    }

    // No finalizer. A table is owned by whoever parsed it and closed through the retire path or a
    // DisposableEffect; a finalizer could free the native memory while a reader on another thread
    // is still using it, which is worse than the leak of a table nobody closed.

    companion object {
        /** Reads a saved playlist. Throws [IOException] when the file cannot be read. */
        fun parse(file: File): ChannelTable {
            val id = NativeTable.parse(file.absolutePath.toByteArray())
            if (id == 0L) throw IOException("Could not read the playlist file")
            return ChannelTable(id, NativeTable.size(id))
        }

        /** A table built from channels that are already in memory, such as the one playing last time. */
        fun of(channels: List<Channel>): ChannelTable {
            val packed = ByteArrayOutputStream()
            for (channel in channels) {
                for (field in listOf(channel.name, channel.url, channel.group, channel.logo.orEmpty())) {
                    packed.write(field.replace("\u0000", "").toByteArray())
                    packed.write(0)
                }
            }
            val id = NativeTable.fromPacked(packed.toByteArray())
            return ChannelTable(id, NativeTable.size(id))
        }

        /** Links as one block of UTF-8, each followed by a zero byte. */
        private fun pack(links: Collection<String>): ByteArray =
            links.joinToString("\u0000") { it.replace("\u0000", "") }.toByteArray()
    }
}

/**
 * A run of channels of a [ChannelTable], by position: the whole playlist, one group, the favourites.
 * Only the positions are kept; a channel is copied out of the table when it is read.
 */
class ChannelList(val table: ChannelTable, private val positions: IntArray?) {
    /** The whole table. */
    constructor(table: ChannelTable) : this(table, null)

    val size: Int get() = positions?.size ?: table.size
    val lastIndex: Int get() = size - 1

    fun isEmpty() = size == 0
    fun isNotEmpty() = !isEmpty()

    /** The channel at [index]. */
    operator fun get(index: Int): Channel = table[tableIndex(index)]

    /** The position, in the table, of the channel at [index]. */
    fun tableIndex(index: Int): Int = positions?.get(index) ?: index

    /** The link of the channel at [index]. */
    fun urlAt(index: Int): String = table.url(tableIndex(index))

    /** The position, in this list, of the channel with this link, or -1. */
    fun indexOfUrl(link: String): Int {
        val row = table.indexOfUrl(link)
        if (row < 0) return -1
        return positions?.indexOf(row) ?: row
    }

    /** Up to [count] channels from [start] on, copied out of the table. */
    fun window(start: Int, count: Int): List<Channel> {
        val from = start.coerceIn(0, size)
        val until = (start + count).coerceIn(from, size)
        return table.rows(IntArray(until - from) { tableIndex(from + it) })
    }

    override fun equals(other: Any?): Boolean =
        other is ChannelList && other.table === table &&
            (if (positions == null) other.positions == null
            else other.positions != null && positions.contentEquals(other.positions))

    override fun hashCode(): Int = 31 * System.identityHashCode(table) + (positions?.contentHashCode() ?: 0)
}

// ─────────────────────────────────────────────────────────────────────────────
// Categories
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The channels of a category.
 *
 * "All", "Favourites" and "Recent" are built in; any other name is a playlist group.
 * [recent] and [favs] hold links; they are used by the "Recent" and "Favourites" categories.
 */
fun filterChannels(
    g: String,
    table: ChannelTable,
    recent: List<String>,
    favs: Set<String> = emptySet()
): ChannelList = when (g) {
    "All" -> ChannelList(table)
    "Favourites" -> table.favourites(favs)
    "Recent" -> table.withLinks(recent)
    else -> table.group(g)
}

fun loadPlaylists(p: SharedPreferences): List<Playlist> {
    val raw = p.getString(Keys.PLAYLISTS, "") ?: ""
    val list = raw.lines().filter { it.contains("\t") }
        .map { Playlist(it.substringBefore("\t"), it.substringAfter("\t")) }
    if (list.isNotEmpty()) {
        moveMemoryToLinks(p, list)
        return distinctPlaylists(list) // older versions could save a link twice
    }
    val old = p.getString(Keys.LEGACY_URL, "") ?: ""
    val single = if (old.isNotBlank()) listOf(Playlist("Playlist 1", old)) else emptyList()
    moveMemoryToLinks(p, single)
    return single
}

fun savePlaylists(p: SharedPreferences, l: List<Playlist>) {
    // A tab or newline inside a field would break the one-line-per-playlist format; keep both clean.
    val bad = Regex("[\t\n\r]")
    p.edit().putString(Keys.PLAYLISTS, l.joinToString("\n") {
        it.name.replace(bad, " ") + "\t" + it.url.replace(bad, " ").trim()
    }).remove(Keys.LEGACY_URL).apply()
}
