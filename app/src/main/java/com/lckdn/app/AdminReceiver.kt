package com.lckdn.app

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Device admin: normally its only job is to make uninstalling a two-step
 * process. When LCKDN is provisioned as Device Owner (optional, over ADB),
 * this same receiver is the policy controller that closes safe mode.
 */
class AdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        // Fires when device-owner provisioning activates this admin too.
        DeviceOwner.applyRestrictions(context)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        if (Prefs.isLocked(context)) {
            context.getString(R.string.admin_disable_locked)
        } else {
            context.getString(R.string.admin_disable_unlocked)
        }
}
