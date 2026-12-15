package com.lckdn.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.lckdn.app.DeviceOwner
import com.lckdn.app.Notifications
import com.lckdn.app.Prefs
import com.lckdn.app.Protection
import com.lckdn.app.QuoteReceiver
import com.lckdn.app.R

class SetupActivity : AppCompatActivity() {

    private lateinit var steps: LinearLayout
    private lateinit var toggles: LinearLayout
    private lateinit var continueButton: MaterialButton

    private val refreshOnResult =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        steps = findViewById(R.id.steps)
        toggles = findViewById(R.id.toggles)
        continueButton = findViewById(R.id.continueButton)
        findViewById<android.view.View>(R.id.back).setOnClickListener { finish() }
        continueButton.setOnClickListener {
            setResult(RESULT_OK)
            finish()
        }
        buildToggles()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        steps.removeAllViews()

        addStep(
            "Content filter",
            "Blocks adult sites, ads and pop-ups in every app and browser with a private on-device DNS filter.",
            required = true,
            done = Protection.isVpnPrepared(this)
        ) {
            val intent = try {
                VpnService.prepare(this)
            } catch (e: Exception) {
                null
            }
            if (intent != null) refreshOnResult.launch(intent) else refresh()
        }

        addStep(
            "Screen guard",
            "Blocks Shorts and Reels, stops explicit searches, and protects LCKDN while you're locked in. " +
                "Open Installed apps → LCKDN → turn it on. If the switch is greyed out: Settings → Apps → LCKDN → ⋮ → Allow restricted settings.",
            required = true,
            done = Protection.isAccessibilityEnabled(this)
        ) { Protection.openAccessibilitySettings(this) }

        addStep(
            "Uninstall protection",
            "Prevents LCKDN from being removed while you're locked in.",
            required = false,
            done = Protection.isAdminActive(this)
        ) { refreshOnResult.launch(Protection.adminIntent(this)) }

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            addStep(
                "Notifications",
                "Alerts you if protection is ever interrupted.",
                required = false,
                done = granted
            ) { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }

        val pm = getSystemService(PowerManager::class.java)
        addStep(
            "Run in background",
            "Stops your phone from putting the filter to sleep.",
            required = false,
            done = pm?.isIgnoringBatteryOptimizations(packageName) == true
        ) {
            Prefs.grantSettings(this)
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        addStep(
            "Always-on VPN",
            "Strongest setting. Tap ⚙ next to LCKDN → turn on Always-on VPN and Block connections without VPN.",
            required = false,
            done = null,
            actionLabel = "Open"
        ) { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }

        addStep(
            "Device Owner (blocks safe mode)",
            "Strongest mode. Safe mode disables LCKDN, so as Device Owner LCKDN makes Android refuse to boot into it, and also blocks factory reset from Settings, extra users and uninstalling. Set up once from a computer; removing it means wiping the phone.",
            required = false,
            done = DeviceOwner.isDeviceOwner(this),
            actionLabel = "How"
        ) { showDeviceOwnerHelp() }

        val locked = Prefs.isLocked(this)
        val ready = Protection.isReady(this)
        continueButton.isEnabled = locked || ready
        continueButton.text = when {
            locked -> "Done"
            ready -> "Continue"
            else -> "Complete the required steps"
        }
    }

    private fun showDeviceOwnerHelp() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Device Owner (blocks safe mode)")
            .setMessage(
                "Do this while LCKDN is unlocked, with a computer and USB cable:\n\n" +
                    "1. Remove every account from the phone (Google, Xiaomi/Mi, others) and any extra users / Second space. Android only accepts a Device Owner on a phone with no accounts. You can sign back in afterwards.\n" +
                    "2. Turn off LCKDN's uninstall protection (device admin) for now.\n" +
                    "3. Enable Developer options → USB debugging, connect the phone, and run on the computer:\n\n" +
                    "adb shell dpm set-device-owner com.lckdn.app/.AdminReceiver\n\n" +
                    "4. Open LCKDN: this step should say Done. Then sign back into your accounts and lock in.\n\n" +
                    "If the command refuses because accounts remain, the fallback is a factory reset, skipping every sign-in during setup, then steps 3–4.\n\n" +
                    "Warning: once set, safe mode, factory reset from Settings and uninstalling are blocked by Android itself. The only way back is wiping the phone from recovery mode."
            )
            .setPositiveButton("Got it", null)
            .show()
    }

    private fun addStep(
        title: String,
        desc: String,
        required: Boolean,
        done: Boolean?,
        actionLabel: String = "Allow",
        onAction: () -> Unit
    ) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_step, steps, false)
        row.findViewById<TextView>(R.id.title).text = title
        row.findViewById<TextView>(R.id.badge).text = if (required) "REQUIRED" else "RECOMMENDED"
        row.findViewById<TextView>(R.id.desc).text = desc
        val action = row.findViewById<MaterialButton>(R.id.action)
        if (done == true) {
            action.text = "Done"
            action.isEnabled = false
        } else {
            action.text = actionLabel
            action.setOnClickListener {
                try {
                    onAction()
                } catch (e: Exception) {
                    Toast.makeText(this, "Couldn't open that screen on this phone.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        steps.addView(row)
    }

    private fun buildToggles() {
        addToggle(
            "Adult content",
            "Always on. Blocks porn and explicit sites and adult ad networks, forces SafeSearch and YouTube Restricted Mode, and closes any YouTube video with an explicit title.",
            key = null
        )
        addToggle("Ads & pop-ups", "Blocks ad, pop-up and redirect networks across apps and browsers.", Prefs.BLOCK_ADS)
        addToggle("YouTube Shorts", "Hides the Shorts tab and backs out of any Short. The rest of YouTube keeps working.", Prefs.BLOCK_SHORTS)
        addToggle("Reels (Instagram + Facebook)", "Hides the Reels tab and backs out of any Reel in Instagram and Facebook. Feeds, Stories and DMs keep working.", Prefs.BLOCK_REELS)
        addToggle("Allow Shorts & Reels during school hours", "Lets Shorts and Reels through on real school days (Mon–Fri, 07:00–14:10). On weekends, public holidays and school breaks (autumn, winter, spring, summer) they stay blocked. Everything else, including adult content, stays blocked at all times.", Prefs.ALLOW_SHORTS_SCHOOL)
        addToggle("TikTok", "Closes TikTok while you're locked in.", Prefs.BLOCK_TIKTOK)
        addToggle(
            "Block Reddit, X & Telegram",
            "Closes these apps and their websites completely. They are full of image NSFW the on-screen filter can't read, so this blocks them outright.",
            Prefs.BLOCK_SOCIAL
        )
        addToggle(
            "Strict browser filter",
            "Always on. Blocks explicit words in addresses and searches, reads every page in every browser and in-app browser (including Reddit NSFW posts, image results and 18+ gates).",
            key = null
        )
        addToggle(
            "Daily motivation",
            "A powerful quote at 8:00, 13:00 and 20:00, plus a fresh one in the Locked in notification every 30 minutes.",
            Prefs.QUOTES
        )
    }

    private fun addToggle(title: String, desc: String, key: String?) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_toggle, toggles, false)
        row.findViewById<TextView>(R.id.title).text = title
        row.findViewById<TextView>(R.id.desc).text = desc
        val toggle = row.findViewById<MaterialSwitch>(R.id.toggle)
        if (key == null) {
            toggle.isChecked = true
            toggle.isEnabled = false
        } else {
            toggle.isChecked = Prefs.flag(this, key)
            toggle.setOnCheckedChangeListener { button, checked ->
                // Quotes aren't protection; the school-hours exception only ever tightens when
                // turned off — so both can always be switched, even while locked.
                if (!checked && Prefs.isLocked(this) && key != Prefs.QUOTES && key != Prefs.ALLOW_SHORTS_SCHOOL) {
                    button.isChecked = true
                    Toast.makeText(this, R.string.loosen_blocked, Toast.LENGTH_SHORT).show()
                    return@setOnCheckedChangeListener
                }
                Prefs.setFlag(this, key, checked)
                if (key == Prefs.QUOTES) {
                    QuoteReceiver.schedule(this)
                    Notifications.refreshStatusIfDue(this, force = true)
                }
            }
        }
        toggles.addView(row)
    }
}
