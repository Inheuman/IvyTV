package com.example.tviptv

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
import androidx.tvprovider.media.tv.WatchNextProgram

/** Publishes rows ("Favorites", "Recently watched") and "Play next" cards on the Android TV home screen. */
object HomeChannels {
    fun sync(ctx: Context, key: String, title: String, list: List<Channel>) {
        if (Build.VERSION.SDK_INT < 26) return
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        try {
            var id = prefs.getLong("home_$key", -1L)
            if (id == -1L) {
                if (list.isEmpty()) return
                val ch = PreviewChannel.Builder().setDisplayName(title).setDescription(title)
                    .setAppLinkIntentUri(Uri.parse("tviptv://open")).setLogo(logo()).build()
                val uri = ctx.contentResolver.insert(TvContractCompat.Channels.CONTENT_URI, ch.toContentValues()) ?: return
                id = ContentUris.parseId(uri)
                prefs.edit().putLong("home_$key", id).apply()
                TvContractCompat.requestChannelBrowsable(ctx, id)
            }
            ctx.contentResolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(id), null, null)
            list.take(20).forEach { c ->
                val b = PreviewProgram.Builder().setChannelId(id)
                    .setType(TvContractCompat.PreviewPrograms.TYPE_CLIP)
                    .setTitle(c.name).setDescription(c.group)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                    .setIntentUri(Uri.parse("tviptv://play?u=" + Uri.encode(c.url)))
                c.logo?.let { b.setPosterArtUri(Uri.parse(it)) }
                ctx.contentResolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, b.build().toContentValues())
            }
        } catch (e: Exception) {
            prefs.edit().remove("home_$key").apply() // channel was removed by user; recreate next time
        }
    }

    /** "Play next" / "Continue watching" cards, like YouTube and other apps: your most recently watched channels. */
    fun syncWatchNext(ctx: Context, list: List<Channel>) {
        if (Build.VERSION.SDK_INT < 26) return
        try {
            val cr = ctx.contentResolver
            cr.delete(TvContractCompat.WatchNextPrograms.CONTENT_URI, null, null)
            val now = System.currentTimeMillis()
            list.take(10).forEachIndexed { i, c ->
                val b = WatchNextProgram.Builder()
                    .setType(TvContractCompat.WatchNextPrograms.TYPE_CLIP)
                    .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                    .setLastEngagementTimeUtcMillis(now - i * 1000L)
                    .setTitle(c.name).setDescription(c.group)
                    .setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_1_1)
                    .setIntentUri(Uri.parse("tviptv://play?u=" + Uri.encode(c.url)))
                c.logo?.let { b.setPosterArtUri(Uri.parse(it)) }
                cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues())
            }
        } catch (e: Exception) { }
    }

    private fun logo(): Bitmap {
        val b = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        Canvas(b).drawCircle(40f, 40f, 40f, Paint().apply { color = 0xFF333333.toInt(); isAntiAlias = true })
        return b
    }
}
