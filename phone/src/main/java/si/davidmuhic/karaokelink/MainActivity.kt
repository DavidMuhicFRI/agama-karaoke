package si.davidmuhic.karaokelink

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** One screen: grant permissions, switch the link on or off, see what it's doing. */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusText: TextView
    private lateinit var toggleButton: Button
    private lateinit var permissionButton: Button
    private lateinit var batteryButton: Button
    private lateinit var updater: Updater
    private lateinit var updateStatus: TextView
    private lateinit var updateButton: Button
    private var updating = false

    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updater = Updater(this, "karaoke-link.apk", Net::getText, Net::getBytes)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(18, 18, 20))
            addView(column)
        })

        column.addView(label("Karaoke Link", 26f, bold = true))
        column.addView(
            label(
                "Lets the Karaoke app in your car fetch lyrics through this phone's mobile data, " +
                    "over the Bluetooth connection you already use. No hotspot needed.",
                15f,
                dim = true,
            ),
        )
        statusText = label("", 17f).apply { setPadding(0, dp(24), 0, dp(24)) }
        column.addView(statusText)

        permissionButton = button("Allow Bluetooth access") {
            if (Build.VERSION.SDK_INT >= 31) {
                val wanted = mutableListOf(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
                requestPermissions(wanted.toTypedArray(), 1)
            }
        }
        column.addView(permissionButton)

        batteryButton = button("Don't let Android stop it (battery)") {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                )
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        column.addView(batteryButton)

        toggleButton = button("") {
            if (LinkService.running) {
                setEnabled(this, false)
                LinkService.stop(this)
            } else {
                setEnabled(this, true)
                LinkService.start(this)
            }
            handler.postDelayed({ refresh() }, 300)
        }
        column.addView(toggleButton)

        column.addView(
            label(
                "Then, on the head unit: Karaoke Setup → Phone link → choose this phone. " +
                    "The car uses the link automatically whenever it has no internet of its own.",
                14f,
                dim = true,
            ).apply { setPadding(0, dp(24), 0, 0) },
        )

        updateStatus = label("Installed: build ${updater.installedBuild}", 15f).apply { setPadding(0, dp(24), 0, 0) }
        column.addView(updateStatus)
        updateButton = button("Check for updates") { runUpdate() }
        column.addView(updateButton)

        if (intent?.getBooleanExtra(Updater.EXTRA_INSTALL_UPDATE, false) == true) runUpdate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(Updater.EXTRA_INSTALL_UPDATE, false)) runUpdate()
    }

    /** Check → download → hand to the system installer. */
    private fun runUpdate() {
        if (updating) return
        if (!updater.canInstall()) {
            Toast.makeText(this, "Allow Karaoke Link to install updates, then tap again", Toast.LENGTH_LONG).show()
            updater.openInstallPermissionSettings()
            return
        }
        updating = true
        updateButton.isEnabled = false
        updateStatus.text = "Checking for updates…"
        Thread {
            val message = try {
                val release = updater.checkForUpdate()
                if (release == null) {
                    "Up to date (build ${updater.installedBuild})"
                } else {
                    runOnUiThread { updateStatus.text = "Downloading build ${release.build}…" }
                    val apk = updater.download(release)
                    runOnUiThread { updater.install(apk) }
                    "Build ${release.build} downloaded — confirm the install"
                }
            } catch (e: Exception) {
                "Update failed: ${e.message}"
            }
            runOnUiThread {
                updateStatus.text = message
                updateButton.isEnabled = true
                updating = false
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        if (enabled(this) && hasBluetoothPermission() && !LinkService.running) LinkService.start(this)
        handler.post(refresher)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (hasBluetoothPermission() && enabled(this)) LinkService.start(this)
        refresh()
    }

    private fun refresh() {
        val permitted = hasBluetoothPermission()
        permissionButton.visibility = if (permitted) android.view.View.GONE else android.view.View.VISIBLE
        val battery = (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
        batteryButton.visibility = if (battery) android.view.View.GONE else android.view.View.VISIBLE
        toggleButton.isEnabled = permitted
        toggleButton.text = if (LinkService.running) "Turn link off" else "Turn link on"

        statusText.text = buildString {
            append(if (LinkService.running) "● " else "○ ")
            append(if (permitted) LinkService.status else "Needs Bluetooth access")
            append("\nRequests answered: ${LinkService.requestsServed}")
            if (LinkService.lastRequest.isNotEmpty()) append("\nLast: ${LinkService.lastRequest}")
        }
        statusText.setTextColor(if (LinkService.running) Color.rgb(90, 210, 120) else Color.rgb(200, 200, 205))
    }

    private fun hasBluetoothPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun button(title: String, onClick: () -> Unit) = Button(this).apply {
        text = title
        setOnClickListener { onClick() }
    }

    private fun label(value: String, sizeSp: Float, bold: Boolean = false, dim: Boolean = false) = TextView(this).apply {
        text = value
        textSize = sizeSp
        setTextColor(if (dim) Color.rgb(160, 160, 165) else Color.WHITE)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** Whether the user wants the link on; it then restarts with the app and after reboots. */
        fun enabled(context: Context): Boolean =
            context.getSharedPreferences("link", Context.MODE_PRIVATE).getBoolean("enabled", true)

        private fun setEnabled(context: Context, value: Boolean) =
            context.getSharedPreferences("link", Context.MODE_PRIVATE).edit().putBoolean("enabled", value).apply()
    }
}
