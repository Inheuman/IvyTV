package com.noircipher.ivytv

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

const val SIX_HOURS = 6L * 60 * 60 * 1000

/** One HTTP stack for playlists, streams and logos (shared connections, HTTP/2, gzip, redirects). */
object Net {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Same connection pool as [client], but tuned for live streams:
     *
     *  - connectTimeout 8 s  — a dead host fails fast so the retry can start.
     *  - readTimeout 20 s    — live streams often go quiet for 5–15 s during
     *    ad breaks, keyframe gaps, or brief server stalls. An 8 s timeout was
     *    cutting streams mid-playback and forcing ExoPlayer to reconnect,
     *    which showed up to the user as a stutter.
     *  - retryOnConnectionFailure true — OkHttp silently tries the next
     *    address (IPv6 → IPv4, or a second A record) instead of failing.
     */
    val streamClient: OkHttpClient = client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
            StreamHeaders.current.forEach { (name, value) -> request.header(name, value) }
            chain.proceed(request.build())
        }
        .build()

    /** Logos are cached for a week even when the host sends no-cache headers. */
    val logoClient: OkHttpClient = client.newBuilder()
        .addNetworkInterceptor { chain ->
            chain.proceed(chain.request()).newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", "public, max-age=604800")
                .build()
        }
        .build()

    /**
     * Streams the response body directly to [target] so we never hold the whole playlist
     * in memory. Throws IOException on HTTP errors or empty responses.
     */
    fun downloadTo(url: String, target: File) {
        val request = Request.Builder().url(url).header("User-Agent", "IvyTV").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty response body")
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
        }
    }
}

/** The saved channels from the database, or read from [file] and then saved. */
private fun savedChannels(db: PlaylistDb, url: String, file: File): List<Channel> {
    db.await()
    return db.read(url) ?: M3u.parseFile(file).also { db.save(url, it) }
}

/**
 * Uses the saved copy while it is under 6 hours old; otherwise downloads again
 * (falls back to the saved copy offline).
 *
 * The playlist is never loaded into a String — both the download and the parse
 * stream line-by-line, so playlists with tens of thousands of channels parse
 * with a small, bounded memory footprint.
 */
suspend fun loadChannels(ctx: Context, prefs: SharedPreferences, url: String, force: Boolean): List<Channel> =
    withContext(Dispatchers.IO) {
        val file = File(ctx.filesDir, "pl_${url.hashCode()}.m3u")
        val key = "fetched_${url.hashCode()}"
        val fresh = file.exists() && System.currentTimeMillis() - prefs.getLong(key, 0L) < SIX_HOURS

        val db = PlaylistDb.get(ctx)

        if (!force && fresh) {
            return@withContext savedChannels(db, url, file)
        }

        try {
            // Download to a temp file first, then rename, so a failed download
            // never overwrites a good cached copy.
            val temp = File(ctx.filesDir, "pl_${url.hashCode()}.tmp")
            Net.downloadTo(url, temp)
            if (temp.length() == 0L) throw IOException("Empty playlist")

            val parsed = M3u.parseFile(temp)
            if (parsed.isNotEmpty()) {
                // Clear the old rows first, so they can never be shown in place of the new file.
                db.delete(url)
                db.await()
                if (file.exists()) file.delete()
                temp.renameTo(file)
                db.save(url, parsed)
                prefs.edit().putLong(key, System.currentTimeMillis()).apply()
            } else {
                temp.delete()
            }
            parsed
        } catch (e: Exception) {
            if (file.exists()) savedChannels(db, url, file) else throw e
        }
    }
