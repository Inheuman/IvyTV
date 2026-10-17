package com.noircipher.ivytv

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat

/**
 * Publishes rows (here: "Recently Watched") on the Android TV home screen.
 *
 * This is an `object`, not a composable. It is called from [HomeRowsEffect] on a
 * background dispatcher. The composable that once lived in this file has been
 * removed — the new UI ([TvNavigationUi]) reads its rows directly from the app's
 * own channel list, not from this publisher.
 */
object HomeChannels {

    /**
     * Creates or updates the "Recently Watched" channel on the TV home screen.
     * Safe to call repeatedly; existing programs on the channel are replaced.
     */
    fun sync(ctx: Context, key: String, title: String, list: List<Channel>) {
        if (Build.VERSION.SDK_INT < 26) return
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        try {
            var id = prefs.getLong("home_$key", -1L)

            // First time: create the row.
            if (id == -1L) {
                if (list.isEmpty()) return
                val ch = PreviewChannel.Builder()
                    .setDisplayName(title)
                    .setDescription(title)
                    .setAppLinkIntentUri(Uri.parse("tviptv://open"))
                    .setLogo(logo())
                    .build()
                val uri = ctx.contentResolver.insert(
                    TvContractCompat.Channels.CONTENT_URI,
                    ch.toContentValues()
                ) ?: return
                id = ContentUris.parseId(uri)
                prefs.edit().putLong("home_$key", id).apply()
                TvContractCompat.requestChannelBrowsable(ctx, id)
            }

            // Replace all programs.
            ctx.contentResolver.delete(
                TvContractCompat.buildPreviewProgramsUriForChannel(id),
                null, null
            )
            list.take(20).forEach { c ->
                val b = PreviewProgram.Builder()
                    .setChannelId(id)
                    .setType(TvContractCompat.PreviewPrograms.TYPE_CLIP)
                    .setTitle(c.name)
                    .setDescription(c.group)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                    .setIntentUri(Uri.parse("tviptv://play?u=" + Uri.encode(c.url)))
                c.logo?.let { b.setPosterArtUri(Uri.parse(it)) }
                ctx.contentResolver.insert(
                    TvContractCompat.PreviewPrograms.CONTENT_URI,
                    b.build().toContentValues()
                )
            }
        } catch (e: Exception) {
            // The user likely removed our row from the home screen. Forget the ID
            // so the next sync recreates it cleanly.
            prefs.edit().remove("home_$key").apply()
        }
    }

    /**
     * Deletes one of our rows from the TV home screen. Used to clean up the
     * old "Favorites" row from earlier versions.
     */
    fun remove(ctx: Context, key: String) {
        if (Build.VERSION.SDK_INT < 26) return
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val id = prefs.getLong("home_$key", -1L)
        if (id == -1L) return
        try {
            ctx.contentResolver.delete(TvContractCompat.buildChannelUri(id), null, null)
        } catch (_: Exception) {
            // Row already gone; nothing to do.
        }
        prefs.edit().remove("home_$key").apply()
    }

    /** Small placeholder logo for the row itself. */
    private fun logo(): Bitmap {
        val b = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        Canvas(b).drawCircle(
            40f, 40f, 40f,
            Paint().apply { color = 0xFF333333.toInt(); isAntiAlias = true }
        )
        return b
    }
}
