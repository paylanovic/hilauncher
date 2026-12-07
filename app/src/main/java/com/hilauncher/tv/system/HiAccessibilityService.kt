package com.hilauncher.tv.system

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * Zero-overhead AccessibilityService: listens to NO events.
 * Used exclusively to trigger system sleep / power actions on button press.
 */
class HiAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty — zero background CPU usage
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun lockOrSleep(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) {
                return true
            }
        }
        return performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    }

    fun showPowerDialog(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
    }

    companion object {
        @Volatile
        var instance: HiAccessibilityService? = null
            private set

        val isRunning: Boolean
            get() = instance != null
    }
}
