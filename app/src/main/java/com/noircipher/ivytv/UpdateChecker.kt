package com.noircipher.ivytv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A downloaded APK that differs from the installed one and is ready to install. */
data class UpdateInfo(
    val downloadedApk: File,
    val apkHash: String,
)

object UpdateChecker {

    // The repository's one-line manifest: the address of the newest release APK.
    private const val MANIFEST_URL =
        "https://raw.githubusercontent.com/Inheuman/IvyTV/main/latest.txt"

    private const val APK_NAME = "update.apk"
    private const val PARTIAL_NAME = "update.apk.part"

    /** Every download ends up in the same file, so only one check runs at a time. */
    private val download = Mutex()

    /**
     * Downloads the newest APK if it differs from the installed one. Runs only when the user asks.
     *
     * The APK is fetched into a private partial file and moved into place only once it parses as a
     * complete package, so an interrupted download is never offered for installation.
     *
     * @throws IOException if the manifest or the APK could not be fetched, or the download is not an APK.
     */
    suspend fun check(ctx: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        download.withLock {
            val apkUrl = Net.downloadText(MANIFEST_URL).lines().firstOrNull { it.isNotBlank() }
                ?: throw IOException("The update manifest is empty")
            val installed = File(ctx.packageCodePath)
            val target = File(ctx.cacheDir, APK_NAME)
            val partial = File(ctx.cacheDir, PARTIAL_NAME)

            try {
                Net.downloadTo(apkUrl, partial)

                val remoteHash = partial.sha256()
                if (remoteHash == installed.sha256()) {
                    // Nothing new. A download from an earlier check is the installed version by now, so drop it.
                    partial.delete()
                    target.delete()
                    return@withLock null
                }

                if (!isCompleteApk(ctx, partial)) throw IOException("The download is not a complete APK")
                target.delete()
                if (!partial.renameTo(target)) throw IOException("Could not keep the download")
                UpdateInfo(downloadedApk = target, apkHash = remoteHash)
            } finally {
                // A failed download leaves nothing behind for a later check to pick up.
                partial.delete()
            }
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

    /** The APK that an earlier check downloaded, if there is one that is a complete package. */
    fun cachedUpdate(ctx: Context): File? {
        val apk = File(ctx.cacheDir, APK_NAME)
        if (!apk.exists() || apk.length() == 0L) return null
        // Earlier versions could leave an interrupted download here.
        if (!isCompleteApk(ctx, apk)) {
            apk.delete()
            return null
        }
        return apk
    }

    /**
     * Deletes [apk] if it is the version that is installed by now. The app restarts right after an
     * install, so the download is still in the cache. Reads both APKs: call it off the main thread.
     */
    fun dropIfInstalled(ctx: Context, apk: File): Boolean {
        if (apk.sha256() != File(ctx.packageCodePath).sha256()) return false
        apk.delete()
        return true
    }

    /** Reads the installed versionName (for display in Settings → About). */
    fun installedVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    /** A truncated download does not parse as a package. */
    private fun isCompleteApk(ctx: Context, apk: File): Boolean =
        ctx.packageManager.getPackageArchiveInfo(apk.path, 0) != null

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
