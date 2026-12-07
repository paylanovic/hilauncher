package com.hilauncher.tv.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.LruCache

data class AppItem(
    val packageName: String,
    val label: String,
    val isTvApp: Boolean
)

class AppRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager

    // Small bounded caches to prevent repeated PackageManager disk reads while capping RAM
    private val iconCache = LruCache<String, Drawable>(48)
    private val bannerCache = LruCache<String, Drawable>(24)
    private val missingBanners = HashSet<String>()

    fun loadAllLaunchableApps(): List<AppItem> {
        val selfPkg = context.packageName
        val map = LinkedHashMap<String, AppItem>()

        // 1. Leanback TV apps first
        val tvIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        }
        pm.queryIntentActivities(tvIntent, 0).forEach { info ->
            val pkg = info.activityInfo.packageName
            if (pkg != selfPkg && !map.containsKey(pkg)) {
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                map[pkg] = AppItem(pkg, label, isTvApp = true)
            }
        }

        // 2. Standard launcher apps (sideloaded apps)
        val stdIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        pm.queryIntentActivities(stdIntent, 0).forEach { info ->
            val pkg = info.activityInfo.packageName
            if (pkg != selfPkg && !map.containsKey(pkg)) {
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                map[pkg] = AppItem(pkg, label, isTvApp = false)
            }
        }

        return map.values.sortedBy { it.label.lowercase() }
    }

    fun getLaunchIntent(packageName: String): Intent? {
        return pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
    }

    fun getBanner(packageName: String): Drawable? {
        if (missingBanners.contains(packageName)) return null
        bannerCache.get(packageName)?.let { return it }

        val banner = runCatching {
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationBanner(appInfo)
        }.getOrNull() ?: runCatching {
            val launch = pm.getLeanbackLaunchIntentForPackage(packageName)
            launch?.component?.let { pm.getActivityBanner(it) }
        }.getOrNull()

        if (banner != null) {
            bannerCache.put(packageName, banner)
        } else {
            missingBanners.add(packageName)
        }
        return banner
    }

    fun getIcon(packageName: String): Drawable? {
        iconCache.get(packageName)?.let { return it }
        val icon = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
        if (icon != null) {
            iconCache.put(packageName, icon)
        }
        return icon
    }

    fun getAppLabel(packageName: String): String {
        return runCatching {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(packageName)
    }

    fun clearCaches() {
        iconCache.evictAll()
        bannerCache.evictAll()
        missingBanners.clear()
    }
}
