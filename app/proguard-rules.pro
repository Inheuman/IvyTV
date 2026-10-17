# =====================================================================================
# Ivy TV - R8 / ProGuard rules   (app package: com.noircipher.ivytv)
#
# Classes named in AndroidManifest.xml (IvyTVApp, MainActivity, BootReceiver) are kept
# automatically by the Android build, and Media3, WorkManager and OkHttp ship their own
# rules, so very little is needed here. Keeping the libraries out of R8's reach would only
# make the APK bigger and slower to start.
# =====================================================================================

# ---- Readable crash logs ------------------------------------------------------------
# CrashLogger saves stack traces to files. With renamed classes they read "a.b.c", which
# is useless. Renaming adds little for an app whose source is public, and shrinking and
# optimizing stay fully on.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# ---- Optional TLS providers that OkHttp uses if they happen to be present -------------
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- Silence warnings (only warnings; this does not stop shrinking) -------------------
-dontwarn coil3.**
-dontwarn androidx.media3.**

# ---- WorkManager creates the update worker from its saved class name -------------------
# WorkManager's own rules already cover this; this line keeps the app's worker explicitly.
-keep class com.noircipher.ivytv.UpdateWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ---- Coil 3 finds its network fetcher and decoders through ServiceLoader ---------------
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }

# =====================================================================================
# FALLBACK - only if the RELEASE app crashes at start-up (or when playing, or when the
# daily update check runs) while the debug build works: remove the "#" in front of the
# three lines below, build again, and send me the crash file. They stop R8 from shrinking
# those libraries, so the APK gets bigger.
# =====================================================================================
# -keep class androidx.media3.** { *; }
# -keep class coil3.** { *; }
# -keep class androidx.work.** { *; }
