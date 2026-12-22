package com.noircipher.ivytv

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Installs an uncaught exception handler that writes the crash to a file before the process dies.
 *
 * The file lands in the app's external files directory, next to the backups:
 *   Android/data/com.noircipher.ivytv/files/Download/ivytv_crash_<timestamp>.txt
 *
 * Only the most recent N crash files are kept, so the folder doesn't fill up.
 */
object CrashLogger {

    private const val TAG = "CrashLogger"
    private const val MAX_FILES = 10
    private const val FILE_PREFIX = "ivytv_crash_"
    private const val FILE_SUFFIX = ".txt"

    /** Call this once, from Application.onCreate, before anything else. */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrash(app, thread, throwable)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to write crash log", t)
            }
            // Hand off to the previous handler so the system still shows its "app stopped" dialog
            // and reports the crash to logcat.
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Where crash files are written. Shown to the user in Settings. */
    fun crashDir(ctx: Context): File =
        ctx.getExternalFilesDir(null) ?: File(ctx.filesDir, "crashes")

    /** Lists crash files, newest first. */
    fun listCrashes(ctx: Context): List<File> {
        val dir = crashDir(ctx)
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.filter { it.name.startsWith(FILE_PREFIX) && it.name.endsWith(FILE_SUFFIX) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    /** Writes an arbitrary message to the crash folder. Used for non-fatal error reporting too. */
    fun report(ctx: Context, label: String, throwable: Throwable? = null) {
        try {
            writeCrash(ctx.applicationContext, Thread.currentThread(), throwable, label)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to write report", t)
        }
    }

    private fun writeCrash(
        ctx: Context,
        thread: Thread,
        throwable: Throwable?,
        label: String = "crash"
    ) {
        val dir = crashDir(ctx).also { it.mkdirs() }
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val file = File(dir, "$FILE_PREFIX${timestamp}_$label$FILE_SUFFIX")

        file.bufferedWriter().use { w ->
            w.write("Ivy TV ${label}\n")
            w.write("Time: ${Date()}\n")
            w.write("Thread: ${thread.name}\n")
            w.write("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n")
            w.write("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            w.write("App version: ${appVersion(ctx)}\n")
            w.write("\n--- Stack trace ---\n")
            if (throwable != null) {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                w.write(sw.toString())
            } else {
                w.write("(no exception attached)\n")
            }
        }

        // Trim old files
        listCrashes(ctx).drop(MAX_FILES).forEach { it.delete() }
    }

    private fun appVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }
}
