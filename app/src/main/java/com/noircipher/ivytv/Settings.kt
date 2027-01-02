package com.noircipher.ivytv

import android.content.SharedPreferences

/** Every stored setting's name, and typed access to the ones read in several places. */
object Keys {
    const val FILE = "iptv"
    const val ACTIVE_PLAYLIST = "active"
    const val PLAYLISTS = "playlists"
    const val LEGACY_URL = "url"
    const val FAVOURITES = "favs"
    const val RECENT = "recent"
    const val RECENT_SEARCHES = "recent_searches"
    const val LAUNCHER_MODE = "ivytv_plus"
    const val HOME_OVERRIDE_USED = "home_override_used"
    const val START_ON_BOOT = "start_on_boot"
    const val STAY_LIVE = "stay_live"
    const val APPS_HIDDEN = "apps_hidden"
    const val APPS_DISABLED = "apps_disabled"
    const val APPS_ORDER = "apps_order"
    const val RESUME_APP = "resume_app"
    const val MEMORY_BY_LINK = "memory_by_link"
    const val HASHED_IDS = "hashed_ids"
    const val EQ_GAINS = "eq_gains2"
    const val LIMITER_GAIN = "lim_gain"

    fun lastUrl(playlist: String) = "lasturl_$playlist"
    fun context(playlist: String) = "ctx_$playlist"
    fun fetched(link: String) = "fetched_$link"
    fun pinned(key: Any) = "pinned_$key"
    fun hidden(key: Any) = "hidden_$key"
}

var SharedPreferences.launcherMode: Boolean
    get() = getBoolean(Keys.LAUNCHER_MODE, false)
    set(value) = edit().putBoolean(Keys.LAUNCHER_MODE, value).apply()

var SharedPreferences.homeOverrideUsed: Boolean
    get() = getBoolean(Keys.HOME_OVERRIDE_USED, false)
    set(value) = edit().putBoolean(Keys.HOME_OVERRIDE_USED, value).apply()

var SharedPreferences.startOnBoot: Boolean
    get() = getBoolean(Keys.START_ON_BOOT, false)
    set(value) = edit().putBoolean(Keys.START_ON_BOOT, value).apply()

var SharedPreferences.stayLive: Boolean
    get() = getBoolean(Keys.STAY_LIVE, true)
    set(value) = edit().putBoolean(Keys.STAY_LIVE, value).apply()

/** A list kept as one line per entry. */
fun SharedPreferences.lines(key: String): List<String> =
    getString(key, "").orEmpty().split("\n").filter { it.isNotBlank() }

fun SharedPreferences.putLines(key: String, values: List<String>) =
    edit().putString(key, values.joinToString("\n")).apply()

/** The other app that was on screen last, to come back to after power off; null when it was Ivy TV or Home. */
var SharedPreferences.resumeApp: String?
    get() = getString(Keys.RESUME_APP, null)
    set(value) = edit().putString(Keys.RESUME_APP, value).apply()
