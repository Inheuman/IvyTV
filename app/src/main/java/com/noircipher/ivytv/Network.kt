package com.noircipher.ivytv

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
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

    /** The body of a small text response, such as the update manifest. Throws IOException on HTTP errors. */
    fun downloadText(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "IvyTV").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty response body")
            return body.string()
        }
    }
}

/**
 * One refresh at a time per playlist. Several parts of the app can ask for the same playlist
 * together (the screen that opened it, the five-minute refresh, Settings), and they all write
 * the same file; without this they could interleave and leave a half-written copy behind.
 */
private val playlistLocks = ConcurrentHashMap<String, Mutex>()

private fun lockFor(url: String): Mutex = playlistLocks.getOrPut(url) { Mutex() }

/**
 * Uses the saved copy while it is under 6 hours old; otherwise downloads again
 * (falls back to the saved copy offline).
 *
 * The playlist is never loaded into a String — the download and the parse both stream, and the result is a
 * table in native memory, so playlists with tens of thousands of channels take little room on the Java heap.
 */
suspend fun loadChannels(ctx: Context, prefs: SharedPreferences, url: String, force: Boolean): ChannelTable =
    withContext(Dispatchers.IO) {
        val file = File(ctx.filesDir, "pl_${url.hashCode()}.m3u")
        val key = "fetched_${url.hashCode()}"
        val askedAt = System.currentTimeMillis()

        ctx.deleteDatabase("playlists.db") // left behind by an earlier version

        lockFor(url).withLock {
            val fetchedAt = prefs.getLong(key, 0L)
            // A refresh that finished while this call was waiting for the lock is as good as its own.
            val refreshedSince = fetchedAt >= askedAt && file.exists()
            val fresh = fetchedAt != 0L && System.currentTimeMillis() - fetchedAt < SIX_HOURS && file.exists()
            if (refreshedSince || (!force && fresh)) return@withLock ChannelTable.parse(file)

            try {
                // Download to a private temporary file first, so a failed download
                // never overwrites a good cached copy.
                val temp = File.createTempFile("pl_", ".tmp", ctx.filesDir)
                try {
                    Net.downloadTo(url, temp)
                    if (temp.length() == 0L) throw IOException("Empty playlist")

                    val table = ChannelTable.parse(temp)
                    if (table.size > 0 && temp.renameTo(file)) {
                        prefs.edit().putLong(key, System.currentTimeMillis()).apply()
                    }
                    table
                } finally {
                    temp.delete()
                }
            } catch (e: Exception) {
                if (file.exists()) ChannelTable.parse(file) else throw e
            }
        }
    }
