package com.hilauncher.tv.system

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

sealed class PowerResult {
    data object Slept : PowerResult()
    data object NeedsPermission : PowerResult()
}

class PowerController(
    private val context: Context,
    private val localAdb: LocalAdbClient
) {

    private val dpm: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val adminComponent = ComponentName(context, HiDeviceAdminReceiver::class.java)

    fun isReady(): Boolean {
        return HiAccessibilityService.isRunning || dpm.isAdminActive(adminComponent)
    }

    suspend fun sleepTv(): PowerResult {
        // 1. Prefer Local ADB KEYCODE_SLEEP (true TV standby + HDMI-CEC)
        if (localAdb.runShell("input keyevent 223", timeoutMs = 2500) != null) {
            return PowerResult.Slept
        }

        // 2. AccessibilityService GLOBAL_ACTION_LOCK_SCREEN
        HiAccessibilityService.instance?.let { service ->
            if (service.lockOrSleep()) {
                return PowerResult.Slept
            }
        }

        // 3. DevicePolicyManager.lockNow()
        if (dpm.isAdminActive(adminComponent)) {
            val ok = runCatching {
                dpm.lockNow()
                true
            }.getOrDefault(false)
            if (ok) return PowerResult.Slept
        }

        return PowerResult.NeedsPermission
    }

    suspend fun openPowerDialogOrSleep(): PowerResult {
        if (localAdb.runShell("input keyevent 26", timeoutMs = 2500) != null) {
            return PowerResult.Slept
        }
        HiAccessibilityService.instance?.let { service ->
            if (service.showPowerDialog()) return PowerResult.Slept
        }
        return sleepTv()
    }

    fun requestDeviceAdminActivation(): Boolean {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "HiLauncher tek tuşla TV'yi uyutmak için bu izni kullanır."
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings() {
        if (requestDeviceAdminActivation()) return

        val primary = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            context.startActivity(primary)
            true
        }.getOrDefault(false)

        if (!opened) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
}
