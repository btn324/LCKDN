package com.lckdn.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Fired by an alarm the VPN service sets for itself when it is destroyed or
 * revoked while locked in (e.g. its cache was cleared from the recents menu).
 * Brings the filter straight back instead of waiting for the next watchdog
 * tick or app open. A no-op when legitimately unlocked.
 */
class VpnRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DeviceOwner.syncAppsControl(context)
        Protection.ensureRunning(context)
    }
}
