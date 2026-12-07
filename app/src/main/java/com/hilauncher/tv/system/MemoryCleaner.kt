package com.hilauncher.tv.system

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Debug
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class CleanResult(
    val cleanedCount: Int,
    val freedMb: Int,
    val availableMb: Int,
    val totalMb: Int,
    val usedPercent: Int,
    val deepCleanUsed: Boolean
)

data class MemorySnapshot(
    val appPssMb: Int,
    val systemAvailMb: Int,
    val systemTotalMb: Int,
    val usedPercent: Int
)

/**
 * Two-tier TV RAM cleaner with a strict Vital System Whitelist:
 * 1) Deep mode (Local ADB 127.0.0.1:5555): finds currently running non-vital packages
 *    and runs real `am force-stop` + `am kill-all` for maximum memory reclamation.
 * 2) Standard fallback: calls `ActivityManager.killBackgroundProcesses` on non-vital packages.
 */
class MemoryCleaner(
    private val context: Context,
    private val localAdb: LocalAdbClient
) {

    private val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val pm = context.packageManager

    fun getUsedMemoryPercent(): Int {
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        if (info.totalMem <= 0L) return 0
        val used = (info.totalMem - info.availMem).coerceAtLeast(0L)
        return ((used * 100L) / info.totalMem).toInt().coerceIn(0, 100)
    }

    suspend fun forceStopApp(packageName: String): Boolean {
        val out = localAdb.runShell("am force-stop $packageName")
        if (out != null) return true
        return runCatching {
            am.killBackgroundProcesses(packageName)
            true
        }.getOrDefault(false)
    }

    suspend fun cleanBackgroundApps(): CleanResult = withContext(Dispatchers.IO) {
        val beforeInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(beforeInfo)

        val selfPkg = context.packageName
        var deepCleanUsed = false
        var killedCount = 0

        // Tier 1: Real force-stop via Local ADB on currently running non-vital packages
        val runningRaw = localAdb.runShell("ps -A -o NAME")
        if (runningRaw != null) {
            deepCleanUsed = true
            val runningPkgs = runningRaw.lineSequence()
                .map { it.trim().substringBefore(":") }
                .filter { it.contains(".") && it != selfPkg && !isVitalSystemPackage(it) }
                .toSet()

            if (runningPkgs.isNotEmpty()) {
                val cmd = buildString {
                    for (pkg in runningPkgs) {
                        append("am force-stop ").append(pkg).append("; ")
                    }
                    append("am kill-all")
                }
                localAdb.runShell(cmd, timeoutMs = 8000)
                killedCount = runningPkgs.size
            } else {
                localAdb.runShell("am kill-all", timeoutMs = 4000)
            }
        } else {
            // Tier 2: Standard API fallback
            val targets = LinkedHashSet<String>()
            runCatching {
                val installed = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
                for (app in installed) {
                    val pkg = app.packageName
                    if (pkg != selfPkg && !isVitalSystemPackage(pkg)) {
                        targets.add(pkg)
                    }
                }
            }
            for (pkg in targets) {
                runCatching {
                    am.killBackgroundProcesses(pkg)
                    killedCount++
                }
            }
        }

        delay(350)

        val afterInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(afterInfo)

        val freedBytes = (afterInfo.availMem - beforeInfo.availMem).coerceAtLeast(0L)
        val usedPercent = if (afterInfo.totalMem > 0L) {
            (((afterInfo.totalMem - afterInfo.availMem).coerceAtLeast(0L) * 100L) / afterInfo.totalMem)
                .toInt().coerceIn(0, 100)
        } else 0

        CleanResult(
            cleanedCount = killedCount,
            freedMb = (freedBytes / (1024L * 1024L)).toInt(),
            availableMb = (afterInfo.availMem / (1024L * 1024L)).toInt(),
            totalMb = (afterInfo.totalMem / (1024L * 1024L)).toInt(),
            usedPercent = usedPercent,
            deepCleanUsed = deepCleanUsed
        )
    }

    fun getMemorySnapshot(): MemorySnapshot {
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val debugInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(debugInfo)

        val usedPercent = if (memInfo.totalMem > 0L) {
            (((memInfo.totalMem - memInfo.availMem).coerceAtLeast(0L) * 100L) / memInfo.totalMem)
                .toInt().coerceIn(0, 100)
        } else 0

        return MemorySnapshot(
            appPssMb = debugInfo.totalPss / 1024,
            systemAvailMb = (memInfo.availMem / (1024L * 1024L)).toInt(),
            systemTotalMb = (memInfo.totalMem / (1024L * 1024L)).toInt(),
            usedPercent = usedPercent
        )
    }

    private fun isVitalSystemPackage(pkg: String): Boolean {
        if (VITAL_EXACT_PACKAGES.contains(pkg)) return true
        return VITAL_PREFIXES.any { pkg.startsWith(it) }
    }

    companion object {
        private val VITAL_EXACT_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.bluetooth",
            "com.android.keychain",
            "com.android.se",
            "com.android.providers.tv",
            "com.android.providers.settings",
            "com.google.android.tv.remote.service",
            "com.tcl.tv",
            "com.tcl.tvinput",
            "com.tcl.ttvs",
            "com.tcl.system.server",
            "com.tcl.settings"
        )

        private val VITAL_PREFIXES = listOf(
            "com.android.networkstack",
            "com.android.providers.media",
            "com.android.inputmethod",
            "com.google.android.inputmethod",
            "com.tcl.inputmethod"
        )
    }
}
