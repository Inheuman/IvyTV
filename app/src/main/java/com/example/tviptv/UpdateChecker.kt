package com.example.tviptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Data about the latest GitHub release, if a newer version exists. */
data class UpdateInfo(
    val version: String,          // e.g. "1.3.0" (without the "v" prefix)
    val tagName: String,          // e.g. "v1.3.0"
    val changelog: String,        // release body, may be empty
    val downloadUrl: String,      // direct URL to the APK asset
)

/**
 * Checks the GitHub releases API for a newer version of the app.
 * Returns null if there's no update, no network, or the check fails for any reason.
 * Never throws — callers can rely on null meaning "nothing to show".
 */
object UpdateChecker {

    private const val REPO = "MrhackerSP/IvyTV"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val APK_ASSET_NAME = "app-release.apk"

    suspend fun check(currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "IvyTV")
                .build()

            val response = Net.client.newCall(request).execute()
            response.use {
                if (!it.isSuccessful) return@withContext null
                val body = it.body?.string() ?: return@withContext null
                val json = JSONObject(body)

                val tagName = json.optString("tag_name").trim()
                if (tagName.isEmpty()) return@withContext null

                val latestVersion = tagName.removePrefix("v")
                if (!isNewer(latestVersion, currentVersion)) return@withContext null

                val changelog = json.optString("body", "").trim()

                // Find the APK asset by name
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        if (asset.optString("name") == APK_ASSET_NAME) {
                            apkUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (apkUrl.isNullOrEmpty()) return@withContext null

                UpdateInfo(
                    version = latestVersion,
                    tagName = tagName,
                    changelog = changelog,
                    downloadUrl = apkUrl,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Simple semver-style comparison for vX.Y.Z tags. Missing components default to 0,
     * so "1.2" == "1.2.0" and "1.2.1" > "1.2". Pre-release suffixes are ignored — this
     * app ships stable releases only.
     */
    fun isNewer(latest: String, current: String): Boolean {
        val l = latest.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val c = current.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0..maxOf(l.lastIndex, c.lastIndex)) {
            val lv = l.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (lv != cv) return lv > cv
        }
        return false
    }
}
