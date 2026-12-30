package com.noircipher.ivytv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

object UpdateChecker {

    // The repository's one-line manifest: the address of the newest release APK.
    private const val MANIFEST_URL =
        "https://raw.githubusercontent.com/Inheuman/IvyTV/main/latest.txt"

    private const val APK_NAME = "update.apk"
    private const val PARTIAL_NAME = "update.apk.part"

    /** Every download ends up in the same file, so only one runs at a time. */
    private val download = Mutex()

    /**
     * Downloads the newest APK and returns it if its version code is higher than the installed one,
     * or null if the app is up to date. Cancelling the coroutine stops the transfer.
     *
     * @param onProgress 0..1, or -1 if the server does not say how big the file is.
     */
    suspend fun check(ctx: Context, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
        download.withLock {
            val apkUrl = Net.downloadText(MANIFEST_URL).lines().firstOrNull { it.isNotBlank() }?.trim()
                ?: throw IOException("The update manifest is empty")
            val target = File(ctx.cacheDir, APK_NAME)
            val partial = File(ctx.cacheDir, PARTIAL_NAME)
            val call = Net.client.newCall(Request.Builder().url(apkUrl).header("User-Agent", "IvyTV").build())
            // Unblocks a stalled read as soon as the download is cancelled.
            val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }

            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body
                    val total = body.contentLength()
                    var done = 0L
                    var shown = -1
                    body.byteStream().use { input ->
                        partial.outputStream().use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                val percent = if (total > 0) (done * 100 / total).toInt() else -1
                                if (percent != shown) {
                                    shown = percent
                                    onProgress(if (percent < 0) -1f else percent / 100f)
                                }
                            }
                        }
                    }
                }
                val info = packageInfo(ctx, partial) ?: throw IOException("The download is not a complete APK")
                if (!isNewer(ctx, info)) {
                    target.delete()
                    return@withLock null
                }
                target.delete()
                if (!partial.renameTo(target)) throw IOException("Could not keep the download")
                target
            } catch (e: IOException) {
                ensureActive() // a cancelled call is a cancellation, not a network error
                throw e
            } finally {
                watcher.cancel()
                partial.delete()
            }
        }
    }

    /** A downloaded APK that is still newer than the running app. Anything else is deleted. */
    fun cachedUpdate(ctx: Context): File? {
        val apk = File(ctx.cacheDir, APK_NAME)
        if (!apk.exists()) return null
        val info = packageInfo(ctx, apk)
        if (info == null || !isNewer(ctx, info)) {
            apk.delete()
            return null
        }
        return apk
    }

    fun delete(ctx: Context) {
        File(ctx.cacheDir, APK_NAME).delete()
    }

    /**
     * Opens the system installer. If the app is not yet allowed to install APKs, opens that
     * setting instead, keeps the APK aside for [resumeInstall], and returns false.
     */
    fun installApk(ctx: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(settings) }.isSuccess) {
                pendingInstall = apkFile
                return false
            }
            // Some TVs have no such screen: then let the installer deal with it.
        }
        return startInstaller(ctx, apkFile)
    }

    /** The APK waiting in [resumeInstall] while the viewer grants "install unknown apps". */
    private var pendingInstall: File? = null

    /**
     * Called when the app returns to the foreground: if the APK set by [installApk] is waiting for
     * the "install unknown apps" grant and it has just been given, the installer opens right away,
     * so the viewer never has to tap Install a second time. One attempt per grant screen.
     */
    fun resumeInstall(ctx: Context): Boolean {
        val apk = pendingInstall ?: return false
        pendingInstall = null
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) return false
        // onResume has no error UI around it: a failed launch just leaves the button for another tap.
        return runCatching { startInstaller(ctx, apk) }.getOrDefault(false)
    }

    private fun startInstaller(ctx: Context, apkFile: File): Boolean {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }

    /** Reads the installed versionName (for display in Settings → About). */
    fun installedVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    /** A truncated download does not parse as a package. */
    private fun packageInfo(ctx: Context, apk: File): PackageInfo? =
        ctx.packageManager.getPackageArchiveInfo(apk.path, 0)

    @Suppress("DEPRECATION")
    private fun code(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun isNewer(ctx: Context, apk: PackageInfo): Boolean =
        apk.packageName == ctx.packageName &&
            code(apk) > code(ctx.packageManager.getPackageInfo(ctx.packageName, 0))
}
