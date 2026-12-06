package com.ry4nyeo.dockby

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Setup and options. */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.notif_button).setOnClickListener {
            open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.overlay_button).setOnClickListener {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.cal_button).setOnClickListener {
            if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Calendar is already allowed", Toast.LENGTH_SHORT).show()
            } else {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1)
            }
        }
        findViewById<Button>(R.id.batt_button).setOnClickListener {
            open(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        }

        val auto = findViewById<Switch>(R.id.switch_auto)
        auto.isChecked = Prefs.autoLaunch(this)
        auto.setOnCheckedChangeListener { _, checked -> Prefs.setAutoLaunch(this, checked) }

        val previews = findViewById<Switch>(R.id.switch_previews)
        previews.isChecked = Prefs.showPreviews(this)
        previews.setOnCheckedChangeListener { _, checked -> Prefs.setShowPreviews(this, checked) }

        findViewById<Button>(R.id.button_apps).setOnClickListener {
            startActivity(Intent(this, AppPickerActivity::class.java))
        }
        findViewById<Button>(R.id.button_preview).setOnClickListener {
            startActivity(
                Intent(this, StandbyActivity::class.java).putExtra(StandbyActivity.EXTRA_AUTO, false)
            )
        }

        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        findViewById<TextView>(R.id.version).text = "Dockby ${versionName ?: ""}"
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshStatus() {
        val nm = getSystemService(NotificationManager::class.java)
        val listener = ComponentName(this, DockListenerService::class.java)
        val notifOn = nm?.isNotificationListenerAccessGranted(listener) == true
        setStatus(R.id.notif_status, notifOn)

        setStatus(R.id.overlay_status, Settings.canDrawOverlays(this))

        val calOn = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        setStatus(R.id.cal_status, calOn)

        val pm = getSystemService(PowerManager::class.java)
        setStatus(R.id.batt_status, pm?.isIgnoringBatteryOptimizations(packageName) == true)

        val chosen = Prefs.attentionApps(this).size
        findViewById<TextView>(R.id.apps_summary).text = if (chosen == 0) {
            "Automatic: messages, email and missed calls"
        } else {
            "$chosen app${if (chosen == 1) "" else "s"} chosen"
        }
    }

    private fun setStatus(id: Int, on: Boolean) {
        val view = findViewById<TextView>(id)
        view.text = if (on) "Done" else "Not done yet"
        view.setTextColor(getColor(if (on) R.color.text_3 else R.color.accent))
    }
}
