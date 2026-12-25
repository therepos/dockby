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
import android.media.AudioManager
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
    private val windowEndRunnable = Runnable { updateSensor() }
    private val stateListener = Runnable { updateSensor() }
    private var receiverRegistered = false
    private var sensorRegistered = false
    private var candidate = OrientationClassifier.NONE
    private var candidateSince = 0L

    // Used when the phone is not charging: it must stand still before the screen opens,
    // and the screen closes again when the phone is picked up.
    private val still = StillnessTracker()
    private var stillMs = 0L
    private var windowUntil = 0L
    private var lastSensorEvaluate = 0L
    private var lastLaunchAt = 0L
    private var lastSampleAt = 0L

    /** Attempts to open the screen since the last lock, plug-in or change of position. */
    private var launchTries = 0

    /** Until when the phone is being kept awake to watch for the right moment to open. */
    private var awakeUntil = 0L
    private var screenWatch = ScreenOffWatch(false)

    /** When the charger was last disconnected, or 0 if it has not been since this started. */
    private var unpluggedAt = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private var proximityNear = false
    private val last = FloatArray(3)
    private var sessionRef: FloatArray? = null
    private var movedSince = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            DockLog.say("event: ${intent.action?.substringAfterLast('.')}")
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    DockState.charging = true
                    // Plugging in starts afresh. A charger that drops out and resumes within
                    // moments, as wireless pads do, is not the user plugging in again: a screen
                    // switched off with the power button stays off.
                    val gap = SystemClock.elapsedRealtime() - unpluggedAt
                    if (unpluggedAt != 0L && gap < DROP_OUT_MS) {
                        DockLog.say("event: charging resumed after a short drop-out")
                    } else {
                        DockState.dismissed = false
                        DockState.suppressed = false
                    }
                    sessionRef = null
                    launchTries = 0
                    holdAwake(CHARGE_WINDOW_MS)
                    updateSensor()
                    scheduleEvaluate(1500)
                    DockState.notifyChanged()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    DockState.charging = false
                    unpluggedAt = SystemClock.elapsedRealtime()
                    handler.removeCallbacks(evaluateRunnable)
                    if (Prefs.openOnBattery(this@DockListenerService) && DockState.standbyVisible) {
                        // The screen stays open on battery; watch for the phone being picked up.
                        sessionRef = last.clone()
                        movedSince = 0L
                    } else {
                        DockState.orientation = OrientationClassifier.NONE
                        candidate = OrientationClassifier.NONE
                        releaseAwake()
                    }
                    updateSensor()
                    DockState.notifyChanged()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenWatch.onNotice(true)
                    launchTries = 0
                    val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
                    // Locking the phone starts afresh: "closed by the user" only lasts until the
                    // next lock. (A charging screen switched off with the power button stays off
                    // through "suppressed", which a lock does not clear.) Not for a notice that
                    // arrives after the screen is back on.
                    if (!screenOn) DockState.dismissed = false
                    if (screenOn && DockState.standbyVisible) {
                        // The notice is from before the charging screen opened and woke the phone:
                        // there is nothing to watch for.
                        DockLog.say("event: that notice is from before the charging screen opened")
                    } else if (DockState.charging) {
                        // Keep the tilt sensor running for a while so the phone can be locked
                        // first and stood on its charger afterwards.
                        holdAwake(CHARGE_WINDOW_MS)
                        scheduleEvaluate(1500)
                    } else if (Prefs.openOnBattery(this@DockListenerService)) {
                        openWindow()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenWatch.onNotice(false)
                    val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
                    // Not while the charging screen is opening: it is what woke the phone.
                    val opening = lastLaunchAt != 0L &&
                        SystemClock.elapsedRealtime() - lastLaunchAt < OpenRules.LAUNCH_GAP_MS
                    if (!opening) launchTries = 0
                    if (locked && !DockState.standbyVisible && !opening) {
                        if (DockState.charging) {
                            holdAwake(CHARGE_WINDOW_MS)
                            scheduleEvaluate(1500)
                        } else if (Prefs.openOnBattery(this@DockListenerService)) {
                            openWindow()
                        }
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
        screenWatch = ScreenOffWatch(getSystemService(PowerManager::class.java)?.isInteractive != true)
        registerReceivers()
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        DockState.charging = plugged != 0
        DockState.addListener(stateListener)
        updateSensor()
        if (DockState.charging) {
            // Started (again) while already on the charger: no plug-in or lock event will follow,
            // so look once now.
            holdAwake(START_WINDOW_MS)
            scheduleEvaluate(1500)
        }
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
        handler.removeCallbacks(windowEndRunnable)
        DockState.removeListener(stateListener)
        releaseAwake()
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
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    /**
     * Off the charger there is no event when the phone is put on a stand, so the tilt sensor
     * is watched for a short while after the screen goes off or wakes on the lock screen.
     */
    private fun openWindow() {
        if (!Prefs.autoLaunch(this)) return
        windowUntil = SystemClock.elapsedRealtime() + WINDOW_MS
        holdAwake(WINDOW_MS)
        still.reset()
        stillMs = 0L
        lastSampleAt = 0L
        DockState.orientation = OrientationClassifier.NONE
        candidate = OrientationClassifier.NONE
        updateSensor()
        handler.removeCallbacks(windowEndRunnable)
        handler.postDelayed(windowEndRunnable, WINDOW_MS + 500)
    }

    /** Runs the tilt sensor only while it is needed. */
    private fun updateSensor() {
        val onBattery = Prefs.openOnBattery(this) &&
            (SystemClock.elapsedRealtime() < windowUntil || DockState.standbyVisible)
        if (DockState.charging || onBattery) {
            startSensor()
        } else {
            stopSensor()
            sessionRef = null
            if (DockState.orientation != OrientationClassifier.NONE) {
                DockState.orientation = OrientationClassifier.NONE
                candidate = OrientationClassifier.NONE
            }
        }
    }

    private fun startSensor() {
        if (sensorRegistered) return
        val sm = getSystemService(SensorManager::class.java) ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
        lastSampleAt = 0L
        proximityNear = false
        sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        sensorRegistered = true
    }

    private fun stopSensor() {
        if (!sensorRegistered) return
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
        sensorRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_PROXIMITY) {
            // Covered, as in a pocket or a bag.
            proximityNear = event.values[0] < event.sensor.maximumRange
            return
        }
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        last[0] = x
        last[1] = y
        last[2] = z
        val now = SystemClock.elapsedRealtime()
        stillMs = still.update(x, y, z, now)
        lastSampleAt = now

        val current = DockState.orientation
        val raw = OrientationClassifier.classify(current, x, y, z)
        if (raw != candidate) {
            candidate = raw
            candidateSince = now
        }
        // Wait longer before deciding the phone is no longer resting, so turning it
        // between sideways and upright does not close the screen on the way.
        val needed = if (candidate == OrientationClassifier.NONE) 2500L else 800L
        if (candidate != current && now - candidateSince >= needed) {
            DockState.orientation = candidate
            launchTries = 0
            if (DockState.mayShow(this)) {
                scheduleEvaluate(700)
            } else {
                DockState.dismissed = false
                DockState.suppressed = false
                handler.removeCallbacks(evaluateRunnable)
            }
            DockState.notifyChanged()
        }

        // Open as soon as everything lines up: resting the right way, still, and locked.
        // Off the charger this is only checked for a short while after the screen goes off.
        val watching = DockState.charging || now < windowUntil
        val needStill = if (DockState.charging) OpenRules.STILL_CHARGING_MS else OpenRules.STILL_MS
        if (watching && !DockState.standbyVisible && stillMs >= needStill &&
            now - lastSensorEvaluate > 1000 && DockState.mayShow(this)
        ) {
            lastSensorEvaluate = now
            evaluate()
        }

        if (DockState.charging) return

        // Not charging and showing: close when the phone is picked up.
        val ref = sessionRef
        if (DockState.standbyVisible && ref != null) {
            if (StillnessTracker.distance(x, y, z, ref[0], ref[1], ref[2]) > PICKED_UP_DISTANCE) {
                if (movedSince == 0L) {
                    movedSince = now
                } else if (now - movedSince > 400) {
                    movedSince = 0L
                    sessionRef = null
                    DockState.dismissed = true
                    DockState.pickedUp = true
                    DockState.notifyChanged()
                }
            } else {
                movedSince = 0L
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    }

    /** How long the phone has been still, counting the time since the last tilt reading. */
    private fun stillNow(now: Long): Long = if (lastSampleAt == 0L) 0L else stillMs + (now - lastSampleAt)

    private fun holdAwake(ms: Long) {
        if (!Prefs.autoLaunch(this)) return
        awakeUntil = SystemClock.elapsedRealtime() + ms
        try {
            var lock = wakeLock
            if (lock == null) {
                val pm = getSystemService(PowerManager::class.java) ?: return
                lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dockby:watch")
                lock.setReferenceCounted(false)
                wakeLock = lock
            }
            lock?.acquire(ms)
        } catch (_: Exception) {
        }
    }

    private fun releaseAwake() {
        awakeUntil = 0L
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
    }

    private fun scheduleEvaluate(delayMs: Long) {
        handler.removeCallbacks(evaluateRunnable)
        handler.postDelayed(evaluateRunnable, delayMs)
    }

    /** A call is ringing or in progress, on the phone or in an app such as a messenger. */
    private fun callActive(): Boolean = try {
        when (getSystemService(AudioManager::class.java)?.mode) {
            AudioManager.MODE_RINGTONE,
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_CALL_SCREENING -> true
            else -> false
        }
    } catch (_: Exception) {
        false
    }

    private fun batteryPercent(): Int {
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (level >= 0 && scale > 0) level * 100 / scale else -1
    }

    private fun evaluate() {
        val km = getSystemService(KeyguardManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        val locked = km?.isKeyguardLocked == true
        val screenOn = pm?.isInteractive == true
        val now = SystemClock.elapsedRealtime()

        // Seen unlocked and in use: a screen switched off earlier with the power button may open
        // again at the next lock. (The unlock broadcast normally does this; this is a safety net.)
        if (screenOn && !locked && DockState.suppressed) DockState.suppressed = false
        // On the display with the screen lit. A screen that opened but left the phone dark does
        // not count: it is tried again, which wakes the phone.
        val showing = DockState.standbyVisible && screenOn
        if (showing) launchTries = 0

        val charging = DockState.charging
        val blocked = OpenRules.blocked(
            OpenInputs(
                autoLaunch = Prefs.autoLaunch(this),
                showing = showing,
                dismissed = DockState.dismissed,
                suppressed = DockState.suppressed,
                sinceLaunchMs = if (lastLaunchAt == 0L) Long.MAX_VALUE else now - lastLaunchAt,
                failedLaunches = launchTries,
                mayShow = DockState.mayShow(this),
                charging = charging,
                stillMs = stillNow(now),
                covered = proximityNear,
                inCall = callActive(),
                batteryPercent = if (charging) 100 else batteryPercent(),
                screenOn = screenOn,
                locked = locked,
                secure = km?.isDeviceSecure == true,
                switchingOff = screenWatch.switchingOff(screenOn, now),
                overlayAllowed = Settings.canDrawOverlays(this)
            )
        )
        if (blocked != null) {
            val detail = if (blocked.reason.startsWith("not resting")) {
                " (charging=$charging, orientation=${DockState.orientation})"
            } else {
                ""
            }
            DockLog.sayOnce("open: not now, ${blocked.reason}$detail")
            // Reasons that pass by themselves are looked at again, for as long as the phone is
            // being kept awake for this; the tilt sensor alone may not report in time.
            if (blocked.retryMs > 0 && now < awakeUntil) scheduleEvaluate(blocked.retryMs)
            return
        }
        if (screenWatch.gaveUp) DockLog.say("open: no screen-off notice came, going ahead")
        try {
            val onBattery = !charging
            DockState.pickedUp = false
            lastLaunchAt = now
            launchTries++
            if (onBattery) {
                sessionRef = last.clone()
                movedSince = 0L
                // Keep the tilt sensor running until the screen is up, even if the watch ends first.
                if (windowUntil < now + LAUNCH_HOLD_MS) {
                    windowUntil = now + LAUNCH_HOLD_MS
                    handler.removeCallbacks(windowEndRunnable)
                    handler.postDelayed(windowEndRunnable, LAUNCH_HOLD_MS + 500)
                }
            }
            val again = if (launchTries > 1) ", try $launchTries" else ""
            DockLog.say("open: launching (charging=$charging, orientation=${DockState.orientation})$again")
            startActivity(
                Intent(this, StandbyActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_NO_USER_ACTION
                    )
                    .putExtra(StandbyActivity.EXTRA_AUTO, true)
            )
        } catch (e: Exception) {
            DockLog.say("open: launch failed, $e")
        }
        // Stay awake long enough to see that the screen came up, and try again if it did not.
        holdAwake(LAUNCH_HOLD_MS)
        scheduleEvaluate(OpenRules.LAUNCH_GAP_MS + 200)
    }

    companion object {
        /** How long the tilt sensor keeps running after the screen goes off while charging. */
        private const val CHARGE_WINDOW_MS = 10 * 60_000L

        /** How long the tilt sensor is watched after the screen goes off, on battery. */
        private const val WINDOW_MS = 20_000L

        /** How long to look when the listener starts while the phone is already on a charger. */
        private const val START_WINDOW_MS = 30_000L

        /** How long the phone is kept awake after an attempt, to see that the screen came up. */
        private const val LAUNCH_HOLD_MS = 6000L

        /** A charger back within this time of dropping out does not count as plugging in again. */
        private const val DROP_OUT_MS = 10_000L

        /** Change in the tilt reading that counts as the phone being picked up. */
        private const val PICKED_UP_DISTANCE = 3.5f

        const val MIN_BATTERY_PERCENT = OpenRules.MIN_BATTERY_PERCENT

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
