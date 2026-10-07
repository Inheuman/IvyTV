package com.example.tviptv

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports and restores the user's settings.
 *
 * Backups are written to the app's external files directory under Download/ so any file manager
 * on the device can reach them without requiring storage permissions. A backup can also be
 * imported from an arbitrary file chosen through the system file picker.
 */
object BackupRestore {

    private const val PREFS_NAME = "iptv"
    private const val FILE_PREFIX = "IvyTV_backup_"
    private const val FILE_SUFFIX = ".ivbr"
    private const val FORMAT_VERSION = 1

    /** Direct keys we round-trip as-is. */
    private val SIMPLE_KEYS = listOf(
        "playlists", "favs", "recent",
        "adv_features", "eq_on", "eq_gains2",
        "decoder_mode", "audio_delay_ms",
        "start_on_boot",
    )

    // ---- public API ----

    /** Writes a new backup file. Returns the file on success, null on failure. */
    fun export(ctx: Context): File? {
        return try {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val json = serialize(prefs)
            val encoded = BackupCodec.encode(json)

            val dir = backupDir(ctx).also { it.mkdirs() }
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            val file = File(dir, "$FILE_PREFIX$timestamp$FILE_SUFFIX")
            file.writeText(encoded)
            file
        } catch (_: Exception) {
            null
        }
    }

    /** Reads [file] and replaces the current settings with its contents. */
    fun import(ctx: Context, file: File): Boolean {
        return try {
            val decoded = BackupCodec.decode(file.readText()) ?: return false
            deserialize(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), JSONObject(decoded))
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Lists backups in the app's Download folder, newest first. */
    fun listBackups(ctx: Context): List<File> {
        val dir = backupDir(ctx)
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(FILE_PREFIX) && it.name.endsWith(FILE_SUFFIX) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    /** Where backups live. Shown to the user so they can find the files. */
    fun backupDir(ctx: Context): File =
        ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(ctx.filesDir, "Download")

    /** Human-readable path for the UI. */
    fun backupDirLabel(ctx: Context): String = backupDir(ctx).absolutePath

    // ---- serialization ----

    private fun serialize(prefs: SharedPreferences): String {
        val root = JSONObject()
        root.put("format_version", FORMAT_VERSION)
        root.put("app_version", BuildConfig.VERSION_NAME)
        root.put("exported_at", System.currentTimeMillis())
        root.put("device", "${Build.MANUFACTURER} ${Build.MODEL}")

        // Simple key/value pairs
        val settings = JSONObject()
        for (key in SIMPLE_KEYS) {
            when (val v = prefs.all[key]) {
                null -> { /* skip */ }
                is String -> settings.put(key, v)
                is Int -> settings.put(key, v)
                is Long -> settings.put(key, v)
                is Boolean -> settings.put(key, v)
                is Float -> settings.put(key, v.toDouble())
                is Set<*> -> {
                    val arr = JSONArray()
                    v.forEach { arr.put(it) }
                    settings.put(key, arr)
                }
            }
        }
        root.put("settings", settings)

        // Which playlist is active, stored by URL so index shifts don't break the restore.
        val playlistsRaw = prefs.getString("playlists", "") ?: ""
        val playlistPairs = playlistsRaw.lines().filter { it.contains("\t") }
            .map { it.substringBefore("\t") to it.substringAfter("\t") }
        val activeIndex = prefs.getInt("active", 0).coerceIn(0, maxOf(0, playlistPairs.lastIndex))
        val activeUrl = playlistPairs.getOrNull(activeIndex)?.second
        if (activeUrl != null) root.put("active_playlist_url", activeUrl)

        // Per-playlist state: last watched URL, last browsed category, last channel index.
        // Stored keyed by playlist URL, not by hashCode, so edits to the URL survive a restore.
        val playlistState = JSONObject()
        for ((_, url) in playlistPairs) {
            val h = url.hashCode()
            val entry = JSONObject()
            prefs.getString("lasturl_$h", null)?.let { entry.put("last_url", it) }
            prefs.getString("ctx_$h", null)?.let { entry.put("last_context", it) }
            if (prefs.contains("last_$h")) entry.put("last_index", prefs.getInt("last_$h", 0))
            if (entry.length() > 0) playlistState.put(url, entry)
        }
        root.put("playlist_state", playlistState)

        return root.toString()
    }

    private fun deserialize(prefs: SharedPreferences, root: JSONObject) {
        val edit = prefs.edit()

        // Replace all simple keys
        val settings = root.optJSONObject("settings") ?: JSONObject()
        for (key in SIMPLE_KEYS) {
            if (!settings.has(key)) {
                edit.remove(key)
                continue
            }
            when (val v = settings.get(key)) {
                is String -> edit.putString(key, v)
                is Int -> edit.putInt(key, v)
                is Long -> edit.putLong(key, v)
                is Boolean -> edit.putBoolean(key, v)
                is Double -> edit.putFloat(key, v.toFloat())
                is JSONArray -> {
                    val set = mutableSetOf<String>()
                    for (i in 0 until v.length()) set.add(v.getString(i))
                    edit.putStringSet(key, set)
                }
            }
        }

        // Wipe all per-playlist state, then re-add what the backup carries.
        // This avoids orphaned keys from playlists the user has since removed.
        prefs.all.keys
            .filter { it.startsWith("lasturl_") || it.startsWith("ctx_") || it.startsWith("last_") }
            .forEach { edit.remove(it) }

        val playlistState = root.optJSONObject("playlist_state")
        if (playlistState != null) {
            val urls = playlistState.keys()
            while (urls.hasNext()) {
                val url = urls.next()
                val h = url.hashCode()
                val entry = playlistState.optJSONObject(url) ?: continue
                entry.optString("last_url").takeIf { it.isNotEmpty() }?.let { edit.putString("lasturl_$h", it) }
                entry.optString("last_context").takeIf { it.isNotEmpty() }?.let { edit.putString("ctx_$h", it) }
                if (entry.has("last_index")) edit.putInt("last_$h", entry.optInt("last_index"))
            }
        }

        // Restore the active playlist by URL, falling back to 0 if the URL is gone.
        val activeUrl = root.optString("active_playlist_url").takeIf { it.isNotEmpty() }
        val playlistsRaw = settings.optString("playlists", "")
        val urls = playlistsRaw.lines().filter { it.contains("\t") }.map { it.substringAfter("\t") }
        val newActive = activeUrl?.let { urls.indexOf(it) }?.takeIf { it >= 0 } ?: 0
        edit.putInt("active", newActive)

        edit.apply()
    }
}
