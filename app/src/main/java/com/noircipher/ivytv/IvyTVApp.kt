package com.noircipher.ivytv

import android.app.Application
import android.util.Log

/**
 * Application class.
 *
 * Keeps onCreate minimal so the first frame reaches the screen fast:
 *  - CrashLogger installs first.
 *  - AppImageLoader installs the shared Coil loader.
 */
class IvyTVApp : Application() {

    override fun onCreate() {
        super.onCreate()

        applyHomeAlias(this, getSharedPreferences("iptv", MODE_PRIVATE).getBoolean("ivytv_plus", false))

        try {
            CrashLogger.install(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to install crash logger", t)
        }

        try {
            AppImageLoader.init(this)
        } catch (t: Throwable) {
            Log.e("IvyTVApp", "Failed to init image loader", t)
        }
    }
}
