package com.hilauncher.tv.system

import android.content.Context

sealed class ProvisionResult {
    data object AllGranted : ProvisionResult()
    data object NeedsAdbEnabled : ProvisionResult()
}

/**
 * PC-free Self-Provisioning via Local ADB (127.0.0.1:5555).
 * When the user enables Network/USB Debugging on their TV once and taps "Always allow",
 * HiLauncher automatically grants itself READ_TV_LISTINGS, Usage Stats, Device Admin,
 * and sets itself as the default Home launcher — zero PC or cables required.
 */
class SelfProvisioner(
    private val context: Context,
    private val localAdb: LocalAdbClient
) {
    suspend fun autoGrantAllPermissions(): ProvisionResult {
        val pkg = context.packageName
        val cmd = listOf(
            "pm grant $pkg android.permission.READ_TV_LISTINGS",
            "appops set $pkg GET_USAGE_STATS allow",
            "dpm set-active-admin $pkg/.system.HiDeviceAdminReceiver",
            "cmd package set-home-activity $pkg/.MainActivity",
            "echo HI_OK"
        ).joinToString("; ")

        val out = localAdb.runShell(cmd, timeoutMs = 15000)
        return if (out != null && out.contains("HI_OK")) {
            ProvisionResult.AllGranted
        } else {
            ProvisionResult.NeedsAdbEnabled
        }
    }
}
