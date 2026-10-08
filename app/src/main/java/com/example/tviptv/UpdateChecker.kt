package com.example.tviptv

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Data about the latest GitHub release, if a newer version exists. */
data class UpdateInfo(
    val version: String,          // e.g. "1.2.0" (without the "v" prefix)
    val tagName: String,          // e.g. "v1.2.0"
    val changelog: String,        // release body, may be empty
    val downloadUrl: String,      // direct URL to the APK asset
)

/**
 * Checks the GitHub releases API for a newer version of the app.
 *
 * Comparison is done on versionCode, not versionName:
 *  - The installed app's versionCode is read from PackageManager.
 *  - The release tag (e.g. "v1.2.0") is converted to a monotonic code
 *    (major*1_000_000 + minor*1_000 + patch).
 * This makes the check immune to versionName drift in version.properties.
 *
 * Returns null if there's no update, no network, or the check fails for any reason.
 * Never throws — callers can rely on null meaning "nothing to show".
 */
object UpdateChecker {

    private const val REPO = "MrhackerSP/IvyTV"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val APK_ASSET_NAME = "app-release.apk"

    /** Reads the installed versionCode straight from PackageManager. */
    fun installedVersionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode
        else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Exception) {
        0L
    }

    /** Reads the installed versionName (for display only). */
    fun installedVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    suspend fun check(ctx: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val currentCode = installedVersionCode(ctx)

            val request = Request.Builder()
                .url(API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "IvyTV")
                .build()

            Net.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSONObject(body)

                val tagName = json.optString("tag_name").trim()
                if (tagName.isEmpty()) return@withContext null

                // GitHub release tag is the source of truth: "v1.2.0" -> 1002000
                val latestVersion = tagName.removePrefix("v")
                val latestCode = versionCodeFromName(latestVersion)

                // Only report an update if the release's code is strictly greater
                // than what's installed. Survives version.properties drift.
                if (latestCode <= currentCode) return@withContext null

                val changelog = json.optString("body", "").trim()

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
     * Turns "1.2.3" into a monotonic integer: major*1_000_000 + minor*1_000 + patch.
     * Non-numeric suffixes ("-rc1", "+build") are ignored. Missing components are 0.
     * Ordering stays correct: v1.2.0 -> 1002000, v1.10.0 -> 1010000.
     */
    fun versionCodeFromName(name: String): Long {
        val parts = name.removePrefix("v")
            .substringBefore("-")
            .substringBefore("+")
            .split(".")
        val major = parts.getOrNull(0)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        val minor = parts.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        return major.toLong() * 1_000_000L + minor * 1_000L + patch
    }
}
