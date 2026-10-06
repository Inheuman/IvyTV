package com.example.tviptv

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

    /** Same connection pool, short timeouts: a dead stream fails fast so the retry can start. */
    val streamClient: OkHttpClient = client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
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

    fun fetchText(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "IvyTV").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return response.body?.string() ?: ""
        }
    }
}

/** Uses the saved copy while it is under 6 hours old; otherwise downloads again (falls back to the saved copy offline). */
suspend fun loadChannels(ctx: Context, prefs: SharedPreferences, url: String, force: Boolean): List<Channel> =
    withContext(Dispatchers.IO) {
        val file = File(ctx.filesDir, "pl_${url.hashCode()}.m3u")
        val key = "fetched_${url.hashCode()}"
        val fresh = file.exists() && System.currentTimeMillis() - prefs.getLong(key, 0L) < SIX_HOURS
        if (!force && fresh) {
            M3u.parse(file.readText())
        } else try {
            val text = Net.fetchText(url)
            val list = M3u.parse(text)
            if (list.isNotEmpty()) {
                file.writeText(text)
                prefs.edit().putLong(key, System.currentTimeMillis()).apply()
            }
            list
        } catch (e: Exception) {
            if (file.exists()) M3u.parse(file.readText()) else throw e
        }
    }
