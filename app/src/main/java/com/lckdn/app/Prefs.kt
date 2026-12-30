package com.lckdn.app

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.RestrictionsManager
import android.content.SharedPreferences
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/** All persistent state. Writes use commit() so a crash can never lose the lock. */
object Prefs {
    private const val FILE = "lckdn"

    private const val LOCKED = "locked"
    private const val LOCKED_SINCE = "locked_since"
    private const val UNLOCK_START = "unlock_start_elapsed"
    private const val UNLOCK_BOOT = "unlock_boot_count"

    const val BLOCK_ADS = "block_ads"
    const val BLOCK_SHORTS = "block_shorts"
    const val BLOCK_REELS = "block_reels"
    const val BLOCK_TIKTOK = "block_tiktok"
    const val STRICT_BROWSER = "strict_browser"
    const val BLOCK_SOCIAL = "block_social"
    const val ALLOW_SHORTS_SCHOOL = "allow_shorts_school"
    const val QUOTES = "quotes"

    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * The lock state also lives in the Device Owner application restrictions,
     * which Android stores in the system — clearing LCKDN's cache/data from
     * recents wipes SharedPreferences but NOT the restrictions, so a data
     * clear can no longer fake an unlock (which used to stop the VPN from
     * reconnecting and lift the app-control restriction). The system copy
     * wins whenever it exists; the prefs copy is restored from it.
     */
    @Volatile private var lockedCache: Boolean? = null
    @Volatile private var lockedCacheAt = 0L

    private fun restrictionLocked(c: Context): Boolean? = try {
        val rm = c.applicationContext.getSystemService(RestrictionsManager::class.java)
        val b = rm?.applicationRestrictions
        if (b != null && b.containsKey(LOCKED)) b.getBoolean(LOCKED) else null
    } catch (_: Exception) {
        null
    }

    private fun writeRestrictionLocked(c: Context, locked: Boolean) {
        try {
            val dpm = c.applicationContext.getSystemService(DevicePolicyManager::class.java) ?: return
            if (!dpm.isDeviceOwnerApp(c.packageName)) return
            val b = Bundle().apply { putBoolean(LOCKED, locked) }
            dpm.setApplicationRestrictions(
                ComponentName(c.applicationContext, AdminReceiver::class.java), c.packageName, b
            )
        } catch (_: Exception) {
        }
    }

    fun isLocked(c: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        lockedCache?.let { if (now - lockedCacheAt < 2_000) return it }
        val fromSystem = restrictionLocked(c)
        val prefs = sp(c).getBoolean(LOCKED, false)
        val locked = fromSystem ?: prefs
        if (fromSystem != null && fromSystem != prefs) {
            // App data was cleared while locked (or unlocked): restore prefs.
            sp(c).edit().putBoolean(LOCKED, fromSystem).commit()
        } else if (fromSystem == null && prefs) {
            // First run after updating: migrate the existing lock to the system copy.
            writeRestrictionLocked(c, true)
        }
        lockedCache = locked
        lockedCacheAt = now
        return locked
    }

    fun lockedSince(c: Context): Long = sp(c).getLong(LOCKED_SINCE, 0L)

    fun setLocked(c: Context, locked: Boolean) {
        sp(c).edit()
            .putBoolean(LOCKED, locked)
            .putLong(LOCKED_SINCE, if (locked) System.currentTimeMillis() else 0L)
            .commit()
        writeRestrictionLocked(c, locked)
        lockedCache = locked
        lockedCacheAt = SystemClock.elapsedRealtime()
    }

    /** While a battery-saver mode is on and LCKDN is locked in, every optional filter is forced on. */
    private val STRICT_KEYS = setOf(
        BLOCK_ADS, BLOCK_SHORTS, BLOCK_REELS, BLOCK_TIKTOK, STRICT_BROWSER, BLOCK_SOCIAL
    )

    @Volatile private var powerSaveCheckedAt = -10_000L
    @Volatile private var powerSaveCached = false

    /** True while the system is in battery saver / power saving mode. Cached for one second. */
    fun powerSaving(c: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - powerSaveCheckedAt < 1_000) return powerSaveCached
        // Only Ultra battery saver counts: it is the one that can switch the VPN off.
        powerSaveCached = xiaomiUltraOn(c)
        powerSaveCheckedAt = now
        return powerSaveCached
    }

    /** Xiaomi / HyperOS "Ultra battery saver" (SuperPower): its own flag, not Android's standard one. */
    fun xiaomiUltraOn(c: Context): Boolean = try {
        val cr = c.applicationContext.contentResolver
        Settings.System.getInt(cr, "power_supersave_mode_open", 0) == 1 ||
            Settings.System.getInt(cr, "superpower_switching_state", 0) == 1 ||
            Settings.Secure.getInt(cr, "pc_security_center_super_power_mode_enter_local", 0) == 1
    } catch (_: Exception) {
        false
    }

    fun flag(c: Context, key: String): Boolean {
        if (isLocked(c) && powerSaving(c)) {
            if (key in STRICT_KEYS) return true
            if (key == ALLOW_SHORTS_SCHOOL) return false
        }
        return sp(c).getBoolean(key, key != BLOCK_TIKTOK)
    }

    fun setFlag(c: Context, key: String, value: Boolean) {
        sp(c).edit().putBoolean(key, value).commit()
    }

    private const val SETTINGS_GRANT = "settings_grant_until"

    /** LCKDN's setup screen is opening the "run in background" prompt: allow it for 30 s. */
    fun grantSettings(c: Context) {
        sp(c).edit().putLong(SETTINGS_GRANT, android.os.SystemClock.elapsedRealtime() + 30_000).commit()
    }

    fun settingsGrantActive(c: Context): Boolean =
        android.os.SystemClock.elapsedRealtime() < sp(c).getLong(SETTINGS_GRANT, 0L)

    /** Elapsed-realtime timestamp at which the unlock cooldown started, or -1. */
    fun cooldownStart(c: Context): Long = sp(c).getLong(UNLOCK_START, -1L)

    fun cooldownBoot(c: Context): Int = sp(c).getInt(UNLOCK_BOOT, -1)

    fun startCooldown(c: Context, elapsedRealtime: Long, bootCount: Int) {
        sp(c).edit().putLong(UNLOCK_START, elapsedRealtime).putInt(UNLOCK_BOOT, bootCount).commit()
    }

    fun clearUnlock(c: Context) {
        sp(c).edit().remove(UNLOCK_START).remove(UNLOCK_BOOT).commit()
    }
}
