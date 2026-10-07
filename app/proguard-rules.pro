# ---- Existing rules ----
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- Manifest-referenced classes ----
# These classes are only referenced by name (string) in AndroidManifest.xml, not by any
# code. Without these rules, R8 removes them and Android falls back to the default
# Application / Receiver implementations.
-keep class com.example.tviptv.IvyTVApp { *; }
-keep class com.example.tviptv.MainActivity { *; }
-keep class com.example.tviptv.BootReceiver { *; }

# ---- WorkManager ----
# WorkManager resolves worker classes reflectively from their class names. R8 can't
# see these references statically, so it strips the classes and their constructors.
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keepclassmembers class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.tviptv.UpdateWorker { *; }

# ---- Coil ----
# Coil has some reflective component registration.
-keep class coil3.** { *; }
-dontwarn coil3.**

# ---- Media3 ----
# Media3 uses reflection for codec discovery and some source factories.
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
