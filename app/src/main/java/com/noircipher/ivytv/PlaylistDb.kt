package com.noircipher.ivytv

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.Executors

/**
 * Channels saved in a database, so a playlist does not have to be read from its file again.
 * The file stays the source: if anything here fails, the app simply reads the file.
 */
class PlaylistDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "playlists.db", null, 1) {

    /** All writes go through one thread, so they happen in the order they were asked for. */
    private val writer = Executors.newSingleThreadExecutor()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE channels (playlist TEXT NOT NULL, pos INTEGER NOT NULL, name TEXT NOT NULL, " +
                "url TEXT NOT NULL, grp TEXT NOT NULL, logo TEXT, PRIMARY KEY (playlist, pos))"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS channels")
        onCreate(db)
    }

    /** The saved channels in playlist order, or null if there are none. */
    fun read(playlist: String): List<Channel>? = runCatching {
        readableDatabase.rawQuery(
            "SELECT name, url, grp, logo FROM channels WHERE playlist = ? ORDER BY pos",
            arrayOf(playlist)
        ).use { c ->
            val groups = HashMap<String, String>()
            val out = ArrayList<Channel>()
            while (c.moveToNext()) {
                val group = c.getString(2).let { groups.getOrPut(it) { it } }
                out += Channel(c.getString(0), c.getString(1), group, c.getString(3))
            }
            out.ifEmpty { null }
        }
    }.getOrNull()

    /** Replaces the saved channels in the background. All or nothing. */
    fun save(playlist: String, channels: List<Channel>) {
        writer.execute {
            runCatching {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    db.delete("channels", "playlist = ?", arrayOf(playlist))
                    val row = ContentValues()
                    channels.forEachIndexed { i, ch ->
                        row.put("playlist", playlist)
                        row.put("pos", i)
                        row.put("name", ch.name)
                        row.put("url", ch.url)
                        row.put("grp", ch.group)
                        row.put("logo", ch.logo)
                        db.insertOrThrow("channels", null, row)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    fun delete(playlist: String) {
        writer.execute {
            runCatching { writableDatabase.delete("channels", "playlist = ?", arrayOf(playlist)) }
        }
    }

    /** Waits until earlier writes are done. Never call this on the main thread. */
    fun await() {
        runCatching { writer.submit {}.get() }
    }

    companion object {
        @Volatile private var instance: PlaylistDb? = null

        fun get(ctx: Context): PlaylistDb = instance ?: synchronized(this) {
            instance ?: PlaylistDb(ctx.applicationContext).also { instance = it }
        }
    }
}
