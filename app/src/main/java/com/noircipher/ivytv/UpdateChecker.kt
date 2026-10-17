package com.noircipher.ivytv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.security.MessageDigest

/**
 * Describes a downloaded APK that differs from the installed one.
 * The [version] / [tagName] / [changelog] fields exist for compatibility with
 * the notification UI. The [downloadedApk] file is what gets installed.
 */
data class UpdateInfo(
    val version: String,
    val tagName: String,
    val changelog: String,
    val downloadUrl: String,
    val downloadedApk: File,
    val apkHash: String,
)

object UpdateChecker {

    // 👇 Point this at your one-line manifest on GitHub raw.
    private const val MANIFEST_URL =
        "https://raw.githubusercontent.com/MrHackerSP/IvyTV/main/latest.txt"

    suspend fun check(ctx: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val apkUrl = URL(MANIFEST_URL)
                .openStream()
                .bufferedReader()
                .use { it.readText() }
                .trim()
                .lines()
                .firstOrNull { it.isNotBlank() }
                ?: return@withContext null

            val apkFile = File(ctx.cacheDir, "update.apk")
            URL(apkUrl).openStream().use { input ->
                apkFile.outputStream().use { output -> input.copyTo(output) }
            }

            val installedApk = File(ctx.packageCodePath)
            val remoteHash = apkFile.sha256()
            val installedHash = installedApk.sha256()

            if (remoteHash == installedHash) {
                apkFile.delete()
                return@withContext null
            }

            UpdateInfo(
                version = "latest",
                tagName = "latest",
                changelog = "",
                downloadUrl = apkUrl,
                downloadedApk = apkFile,
                apkHash = remoteHash,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun installApk(ctx: Context, apkFile: File) {
        val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(
                ctx,
                "${ctx.packageName}.fileprovider",
                apkFile
            )
        } else {
            Uri.fromFile(apkFile)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    /** Returns the cached update APK if a previous check downloaded one. */
    fun cachedUpdate(ctx: Context): File? {
        val f = File(ctx.cacheDir, "update.apk")
        return f.takeIf { it.exists() && it.length() > 0 }
    }

    /** Reads the installed versionName (for display in Settings → About). */
    fun installedVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    /** Reads the installed versionCode (kept for callers that still need it). */
    fun installedVersionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode
        else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Exception) {
        0L
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
