package com.ry4nyeo.dockby

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification

/**
 * Reads active notifications and decides when the charging screen should open:
 * the phone is on power, held sideways, and locked or with its screen off.
 */
class DockListenerService : NotificationListenerService(), SensorEventListener {

    private val handler = Handler(Looper.getMainLooper())
    private val evaluateRunnable = Runnable { evaluate() }
    private val refreshRunnable = Runnable { refresh() }
    private var receiverRegistered = false
    private var sensorRegistered = false
    private var candidate = OrientationClassifier.NONE
    private var candidateSince = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    DockState.charging = true
                    DockState.dismissed = false
                    DockState.suppressed = false
                    holdAwake()
                    startSensor()
                    scheduleEvaluate(1500)
                    DockState.notifyChanged()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    DockState.charging = false
                    DockState.orientation = OrientationClassifier.NONE
                    candidate = OrientationClassifier.NONE
                    stopSensor()
                    handler.removeCallbacks(evaluateRunnable)
                    DockState.notifyChanged()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    if (!DockState.standbyAlive) DockState.dismissed = false
                    if (DockState.charging) {
                        holdAwake()
                        scheduleEvaluate(1500)
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    DockState.suppressed = false
                }
            }
        }
    }

    override fun onListenerConnected() {
        DockState.listenerConnected = true
        DockState.requestRefresh = Runnable { scheduleRefresh() }
        DockState.cancelNotification = { key ->
            try {
                cancelNotification(key)
            } catch (_: Exception) {
            }
        }
        registerReceivers()
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        DockState.charging = plugged != 0
        if (DockState.charging) startSensor()
        refresh()
    }

    override fun onListenerDisconnected() {
        shutdown()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        DockState.listenerConnected = false
        DockState.requestRefresh = null
        DockState.cancelNotification = null
        DockState.orientation = OrientationClassifier.NONE
        candidate = OrientationClassifier.NONE
        DockState.items = emptyList()
        handler.removeCallbacks(evaluateRunnable)
        handler.removeCallbacks(refreshRunnable)
        stopSensor()
        if (receiverRegistered) {
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        DockState.notifyChanged()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        scheduleRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        scheduleRefresh()
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
        scheduleRefresh()
    }

    private fun scheduleRefresh() {
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, 200)
    }

    private fun refresh() {
        DockState.items = buildItems()
        DockState.notifyChanged()
    }

    private fun buildItems(): List<DockItem> {
        val active: Array<StatusBarNotification>? = try {
            activeNotifications
        } catch (_: Exception) {
            null
        }
        val sbns = active ?: return emptyList()
        val rankingMap = try {
            currentRanking
        } catch (_: Exception) {
            null
        }
        val chosen = Prefs.attentionApps(this)
        val ranking = Ranking()
        val out = ArrayList<DockItem>()
        for (sbn in sbns) {
            val pkg = sbn.packageName ?: continue
            if (pkg == packageName) continue
            val n = sbn.notification ?: continue
            if (sbn.isOngoing) continue
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (rankingMap != null && rankingMap.getRanking(sbn.key, ranking)) {
                if (ranking.importance < NotificationManager.IMPORTANCE_LOW) continue
            }
            val extras = n.extras ?: continue
            val title = (extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
                ?.toString()?.trim().orEmpty()
            val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
                ?.toString()?.replace('\n', ' ')?.trim().orEmpty()
            if (title.isEmpty() && text.isEmpty()) continue

            val category = n.category
            val isMail = category == Notification.CATEGORY_EMAIL || pkg in MAIL_PACKAGES
            val isChat = category == Notification.CATEGORY_MESSAGE ||
                category == Notification.CATEGORY_CALL ||
                category == Notification.CATEGORY_MISSED_CALL ||
                pkg in CHAT_PACKAGES
            val priority = if (chosen.isEmpty()) isMail || isChat else pkg in chosen
            val kind = when {
                isMail -> DockItem.KIND_MAIL
                isChat -> DockItem.KIND_CHAT
                else -> DockItem.KIND_OTHER
            }
            out.add(
                DockItem(
                    key = sbn.key,
                    pkg = pkg,
                    appLabel = labelFor(pkg),
                    title = title.ifEmpty { labelFor(pkg) },
                    text = text,
                    postTime = sbn.postTime,
                    priority = priority,
                    kind = kind,
                    contentIntent = n.contentIntent,
                    clearable = sbn.isClearable
                )
            )
        }
        out.sortWith(compareByDescending<DockItem> { it.priority }.thenByDescending { it.postTime })
        return out
    }

    private val labelCache = HashMap<String, String>()

    private fun labelFor(pkg: String): String {
        labelCache[pkg]?.let { return it }
        val label = try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
        labelCache[pkg] = label
        return label
    }

    // ---- Power and orientation ----

    private fun registerReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    private fun startSensor() {
        if (sensorRegistered) return
        val sm = getSystemService(SensorManager::class.java) ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
        sensorRegistered = true
    }

    private fun stopSensor() {
        if (!sensorRegistered) return
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
        sensorRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val current = DockState.orientation
        val raw = OrientationClassifier.classify(current, event.values[0], event.values[1])
        val now = SystemClock.elapsedRealtime()
        if (raw != candidate) {
            candidate = raw
            candidateSince = now
        }
        // Wait longer before deciding the phone is no longer standing, so turning it
        // between sideways and upright does not close the screen on the way.
        val needed = if (candidate == OrientationClassifier.NONE) 2500L else 800L
        if (candidate != current && now - candidateSince >= needed) {
            DockState.orientation = candidate
            if (candidate == OrientationClassifier.NONE) {
                DockState.dismissed = false
                DockState.suppressed = false
                handler.removeCallbacks(evaluateRunnable)
            } else {
                scheduleEvaluate(700)
            }
            DockState.notifyChanged()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    }

    private fun holdAwake() {
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dockby:evaluate").acquire(5000)
        } catch (_: Exception) {
        }
    }

    private fun scheduleEvaluate(delayMs: Long) {
        handler.removeCallbacks(evaluateRunnable)
        handler.postDelayed(evaluateRunnable, delayMs)
    }

    private fun evaluate() {
        if (!Prefs.autoLaunch(this)) return
        if (!DockState.charging || !DockState.standing(this)) return
        if (DockState.dismissed || DockState.suppressed || DockState.standbyAlive) return
        val km = getSystemService(KeyguardManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        val idle = (km?.isKeyguardLocked == true) || (pm?.isInteractive == false)
        if (!idle) return
        if (!Settings.canDrawOverlays(this)) return
        try {
            startActivity(
                Intent(this, StandbyActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(StandbyActivity.EXTRA_AUTO, true)
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        private val CHAT_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.facebook.orca",
            "com.microsoft.teams",
            "com.Slack",
            "com.tencent.mm",
            "jp.naver.line.android"
        )
        private val MAIL_PACKAGES = setOf(
            "com.google.android.gm",
            "com.microsoft.office.outlook",
            "com.samsung.android.email.provider",
            "com.zoho.mail",
            "com.yahoo.mobile.client.android.mail",
            "ch.protonmail.android"
        )
    }
}
