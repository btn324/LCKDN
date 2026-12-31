package com.lckdn.app

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Log

/**
 * Optional Device Owner mode: the one Android tier that can close the
 * safe-mode escape hatch. Provisioned once over ADB on a phone with no
 * accounts (see README); a normal install never becomes device owner by
 * itself, and every call here is a no-op until then.
 */
object DeviceOwner {

    private const val TAG = "LCKDN"

    fun isDeviceOwner(c: Context): Boolean {
        val dpm = c.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.isDeviceOwnerApp(c.packageName)
    }

    /**
     * Re-assert every restriction. Idempotent and safe to call on each boot /
     * app start, so a restriction can never silently lapse. Each policy is
     * applied independently: one failing (e.g. an OEM quirk) must not skip
     * the rest, above all safe boot.
     */
    fun applyRestrictions(c: Context) {
        val dpm = c.getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isDeviceOwnerApp(c.packageName)) return
        val admin = Protection.adminComponent(c)

        // The point of the mode: safe mode disables every third-party app,
        // LCKDN included, so the OS itself must refuse to boot into it.
        restrict(dpm, c, UserManager.DISALLOW_SAFE_BOOT)
        // No factory reset from Settings, and no extra users / second space
        // running outside the filter. (Recovery-mode wipe stays possible:
        // that is the last-resort recovery path, and no app can remove it.)
        restrict(dpm, c, UserManager.DISALLOW_FACTORY_RESET)
        restrict(dpm, c, UserManager.DISALLOW_ADD_USER)
        // VPN settings are LCKDN's to control, not a bypass route.
        restrict(dpm, c, UserManager.DISALLOW_CONFIG_VPN)
        syncAppsControl(c)

        try {
            // Android's managed-device notice cannot be hidden, but it can
            // name the owner instead of a generic "your organization".
            dpm.setOrganizationName(admin, "Botond")
        } catch (e: Exception) {
            Log.w(TAG, "setOrganizationName failed", e)
        }
        try {
            dpm.setUninstallBlocked(admin, c.packageName, true)
        } catch (e: Exception) {
            Log.w(TAG, "setUninstallBlocked failed", e)
        }
        try {
            // Always-on without lockdown: Android restarts the filter and the
            // user cannot switch it off, but apps the tunnel deliberately
            // excludes (streaming) keep their connection. The manual
            // "Block connections without VPN" switch remains available.
            dpm.setAlwaysOnVpnPackage(admin, c.packageName, false)
        } catch (e: Exception) {
            Log.w(TAG, "setAlwaysOnVpnPackage failed", e)
        }
    }

    /**
     * While locked in, Android itself refuses app-info modifications (clear
     * cache/data, force stop) in Settings and in the launcher/recents menu.
     * Clearing LCKDN's cache from the recents menu killed the VPN service and
     * left traffic unfiltered until the watchdog restarted it. The restriction
     * is lifted again on a legitimate unlock so other apps stay manageable.
     */
    fun syncAppsControl(c: Context) {
        val dpm = c.getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isDeviceOwnerApp(c.packageName)) return
        val admin = Protection.adminComponent(c)
        val locked = Prefs.isLocked(c)
        try {
            if (locked) {
                dpm.addUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            } else {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_APPS_CONTROL)
            }
        } catch (e: Exception) {
            Log.w(TAG, "syncAppsControl failed", e)
        }
        // The per-package kill switch, stronger than the user restriction
        // (which HyperOS's recents clear-cache ignored): while locked, Android
        // itself disables force-stop / clear data / clear cache / disable for
        // LCKDN in Settings and app-info. If the service can never be stopped
        // that way, the VPN never disconnects and Android's "Disconnected
        // from always-on VPN" notification never appears. Lifted on unlock.
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                dpm.setUserControlDisabledPackages(
                    admin, if (locked) listOf(c.packageName) else emptyList()
                )
            } catch (e: Exception) {
                Log.w(TAG, "setUserControlDisabledPackages failed", e)
            }
        }
    }

    private fun restrict(dpm: DevicePolicyManager, c: Context, restriction: String) {
        try {
            dpm.addUserRestriction(Protection.adminComponent(c), restriction)
        } catch (e: Exception) {
            Log.w(TAG, "addUserRestriction $restriction failed", e)
        }
    }
}
