package com.noircipher.ivytv

import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CancellationException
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
    /**
     * Downloads a playlist. It gives up after [PLAYLIST_TIMEOUT_MINUTES] in all or beyond [MAX_PLAYLIST_BYTES],
     * and cancelling the coroutine stops the request at once.
     */
    suspend fun downloadTo(url: String, target: File): Unit = coroutineScope {
        val request = Request.Builder().url(url).header("User-Agent", "IvyTV").build()
        val call = playlistClient.newCall(request)
        val watcher = launch(Dispatchers.IO) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body
                if (body.contentLength() > MAX_PLAYLIST_BYTES) throw IOException("The playlist is too large")
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MAX_PLAYLIST_BYTES) throw IOException("The playlist is too large")
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
        } catch (e: IOException) {
            ensureActive() // a cancelled call is a cancellation, not a network error
            throw e
        } finally {
            watcher.cancel()
        }
    }

    private const val PLAYLIST_TIMEOUT_MINUTES = 5L
    private const val MAX_PLAYLIST_BYTES = 200L * 1024 * 1024

    private val playlistClient: OkHttpClient by lazy {
        client.newBuilder().callTimeout(PLAYLIST_TIMEOUT_MINUTES, TimeUnit.MINUTES).build()
    }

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
 * The locks are striped over sixteen mutexes instead of one per link: the guarantee is the same
 * (a playlist never refreshes against itself), and links that are gone leave nothing behind.
 */
private val playlistLocks = Array(16) { Mutex() }

private fun lockFor(url: String): Mutex = playlistLocks[url.hashCode() and 15]

/**
 * A playlist that could not be loaded, as the viewer needs it: a sentence to act on, and the technical reason
 * beside it for anyone who wants it. A certificate problem has its own explanation.
 */
internal fun playlistError(ctx: Context, e: Throwable): Pair<String, String?> {
    certificateMessage(e)?.let { return it to null }
    val detail = e.message?.takeIf { it.isNotBlank() }
    return when {
        e is java.net.UnknownHostException -> ctx.getString(R.string.error_no_network) to detail
        e is java.net.SocketTimeoutException -> ctx.getString(R.string.error_timeout) to detail
        e is IllegalArgumentException -> ctx.getString(R.string.error_bad_link) to detail
        e is IOException && detail?.startsWith("HTTP 404") == true -> ctx.getString(R.string.error_not_found, "404") to null
        e is IOException && detail?.startsWith("HTTP 4") == true ->
            ctx.getString(R.string.error_not_found, detail.removePrefix("HTTP ")) to null
        e is IOException && detail?.startsWith("HTTP 5") == true ->
            ctx.getString(R.string.error_server, detail.removePrefix("HTTP ")) to null
        e is IOException -> ctx.getString(R.string.error_unreachable) to detail
        else -> ctx.getString(R.string.error_generic) to detail
    }
}

/** The playlists.db that an earlier version left behind has been cleaned up once. */
private val legacyDbRemoved = AtomicBoolean(false)

/**
 * Uses the saved copy while it is under 6 hours old; otherwise downloads again
 * (falls back to the saved copy offline).
 *
 * The playlist is never loaded into a String — the download and the parse both stream, and the result is a
 * table in native memory, so playlists with tens of thousands of channels take little room on the Java heap.
 */
suspend fun loadChannels(ctx: Context, prefs: SharedPreferences, url: String, force: Boolean): ChannelTable =
    withContext(Dispatchers.IO) {
        val file = playlistCache(ctx.filesDir, url)
        val key = Keys.fetched(playlistId(url))
        val askedAt = System.currentTimeMillis()

        // deleteDatabase hits the disk, so this cleanup runs once per process, not on every refresh.
        if (legacyDbRemoved.compareAndSet(false, true)) ctx.deleteDatabase("playlists.db")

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
                    // No channels means a web page or an error, such as an expired account: keep the saved copy.
                    if (table.size == 0 && file.exists()) {
                        table.close()
                        throw IOException("The link returned no channels")
                    }
                    if (table.size > 0 && temp.renameTo(file)) {
                        prefs.edit().putLong(key, System.currentTimeMillis()).apply()
                    }
                    table
                } finally {
                    temp.delete()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The download failed; fall back to the saved copy. A copy that can no longer be
                // read is not a fallback but a second failure: drop it and report the download
                // problem, which is the one the user can act on.
                if (file.exists()) {
                    try {
                        return@withLock ChannelTable.parse(file)
                    } catch (unreadable: Exception) {
                        file.delete()
                        throw e
                    }
                } else throw e
            }
        }
    }
