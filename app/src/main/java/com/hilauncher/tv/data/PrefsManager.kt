package com.hilauncher.tv.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasInitializedFavorites(): Boolean = prefs.getBoolean(KEY_FAVS_INIT, false)

    fun getFavorites(): List<String> {
        val raw = prefs.getString(KEY_FAVORITES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("|").filter { it.isNotBlank() }
    }

    fun saveFavorites(packages: List<String>) {
        prefs.edit()
            .putBoolean(KEY_FAVS_INIT, true)
            .putString(KEY_FAVORITES, packages.distinct().joinToString("|"))
            .apply()
    }

    fun toggleFavorite(packageName: String): Boolean {
        val current = getFavorites().toMutableList()
        val added = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            true
        }
        saveFavorites(current)
        return added
    }

    fun moveFavorite(packageName: String, delta: Int): Boolean {
        val current = getFavorites().toMutableList()
        val index = current.indexOf(packageName)
        if (index < 0) return false
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return false
        current.removeAt(index)
        current.add(target, packageName)
        saveFavorites(current)
        return true
    }

    fun getDisabledWatchNextPackages(): Set<String> {
        return prefs.getStringSet(KEY_DISABLED_WATCH_NEXT, emptySet())?.toSet() ?: emptySet()
    }

    fun isWatchNextSourceEnabled(packageName: String): Boolean {
        return !getDisabledWatchNextPackages().contains(packageName)
    }

    fun setWatchNextSourceEnabled(packageName: String, enabled: Boolean) {
        val updated = getDisabledWatchNextPackages().toMutableSet()
        if (enabled) {
            updated.remove(packageName)
        } else {
            updated.add(packageName)
        }
        prefs.edit().putStringSet(KEY_DISABLED_WATCH_NEXT, updated).apply()
    }

    companion object {
        private const val PREFS_NAME = "hilauncher_prefs"
        private const val KEY_FAVS_INIT = "favs_initialized"
        private const val KEY_FAVORITES = "favorite_packages"
        private const val KEY_DISABLED_WATCH_NEXT = "disabled_watch_next_pkgs"

        val DEFAULT_POPULAR_PACKAGES = listOf(
            "com.google.android.youtube.tv",
            "com.liskovsoft.smarttubetv.beta",
            "com.teamsmart.videomanager.tv",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "com.disney.disneyplus",
            "com.stremio.one",
            "org.jellyfin.androidtv",
            "com.plexapp.android",
            "com.spotify.tv.android",
            "org.xbmc.kodi",
            "com.exxen.android.tv",
            "com.blutv.androidtv",
            "com.digiturk.tod.tv",
            "com.apple.atve.androidtv.appletv",
            "com.max.androidtv",
            "com.wbd.stream"
        )
    }
}
