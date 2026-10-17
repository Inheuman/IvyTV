package com.noircipher.ivytv

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable

/**
 * Minimal record of the last playing channel, persisted so a cold start can
 * begin streaming immediately without waiting for the playlist to load.
 */
@Immutable
data class LastChannel(
    val name: String,
    val url: String,
    val group: String,
    val logo: String?,
)

object LastChannelStore {
    private const val KEY = "last_channel_record"
    private const val SEP = "\u0001"  // unlikely to appear in channel fields

    fun save(prefs: SharedPreferences, ch: Channel) {
        val encoded = listOf(ch.name, ch.url, ch.group, ch.logo ?: "").joinToString(SEP)
        prefs.edit().putString(KEY, encoded).apply()
    }

    fun load(prefs: SharedPreferences): LastChannel? {
        val raw = prefs.getString(KEY, null) ?: return null
        val parts = raw.split(SEP)
        if (parts.size != 4) return null
        return LastChannel(
            name = parts[0],
            url = parts[1],
            group = parts[2],
            logo = parts[3].ifBlank { null },
        )
    }

    /** Converts a persisted LastChannel back into a Channel for PlayerScreen. */
    fun asChannel(lc: LastChannel) = Channel(
        name = lc.name,
        url = lc.url,
        group = lc.group,
        logo = lc.logo,
    )
}
