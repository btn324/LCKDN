package com.lckdn.app

import android.app.admin.DevicePolicyManager
import android.content.Context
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

        try {
            // Android's managed-device notice cannot be hidden, but the
            // owner name in it can be blank-looking: zero-width spaces
            // instead of a generic "your organization". (A truly empty name
            // clears the setting and Android falls back to the generic text.)
            dpm.setOrganizationName(admin, "\u200B\u200B")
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

    private fun restrict(dpm: DevicePolicyManager, c: Context, restriction: String) {
        try {
            dpm.addUserRestriction(Protection.adminComponent(c), restriction)
        } catch (e: Exception) {
            Log.w(TAG, "addUserRestriction $restriction failed", e)
        }
    }
}
