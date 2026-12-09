package com.ry4nyeo.dockby

import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

data class DockItem(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val priority: Boolean,
    val kind: Int,
    val contentIntent: PendingIntent?,
    val clearable: Boolean
) {
    companion object {
        const val KIND_CHAT = 0
        const val KIND_MAIL = 1
        const val KIND_OTHER = 2
    }
}

/** Shared in-process state between the notification listener and the charging screen. */
object DockState {
    @Volatile var items: List<DockItem> = emptyList()
    @Volatile var listenerConnected = false
    @Volatile var charging = false

    /** One of the OrientationClassifier values. */
    @Volatile var orientation = OrientationClassifier.NONE

    /** The user left the charging screen (back, home, opened a notification). */
    @Volatile var dismissed = false

    /** The user turned the screen off while the charging screen was showing. */
    @Volatile var suppressed = false

    @Volatile var standbyAlive = false
    @Volatile var standbyVisible = false

    /**
     * Uptime at which the charging screen left the display because the phone's screen
     * went off, or 0 if it left for any other reason.
     */
    @Volatile var standbyStoppedAt = 0L

    /**
     * True while the charging screen is on the display, or was until the phone's screen
     * went off a moment ago. Used to tell "the user switched Dockby off with the power
     * button" from an ordinary lock.
     */
    fun showingNow(): Boolean =
        standbyVisible ||
            (standbyStoppedAt != 0L && android.os.SystemClock.uptimeMillis() - standbyStoppedAt < 3000)

    /** Set by the listener service; asks it to rebuild the list (for example after options change). */
    @Volatile var requestRefresh: Runnable? = null

    /** Set by the listener service; clears a notification from the phone by its key. */
    @Volatile var cancelNotification: ((String) -> Unit)? = null

    /** The phone was picked up during a session that is running on battery. */
    @Volatile var pickedUp = false

    /** Uptime of the last pomodoro session change, so the screen can pulse. */
    @Volatile var pomodoroPulseAt = 0L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Runnable>()

    fun addListener(r: Runnable) {
        listeners.add(r)
    }

    fun removeListener(r: Runnable) {
        listeners.remove(r)
    }

    fun notifyChanged() {
        main.post { for (l in listeners) l.run() }
    }

    /** True when the phone is resting in a way Dockby should show for. */
    fun standing(c: Context): Boolean = when (orientation) {
        OrientationClassifier.LANDSCAPE -> true
        OrientationClassifier.UPRIGHT -> Prefs.openUpright(c)
        // Without a charger this also needs the open-without-a-charger option (see mayShow).
        OrientationClassifier.FLAT -> Prefs.openFlat(c)
        else -> false
    }

    /** True when the charging screen may be showing by itself right now. */
    fun mayShow(c: Context): Boolean = (charging || Prefs.openOnBattery(c)) && standing(c)
}

/** One place for diagnostic log lines, so a test run can show why the screen did or did not open. */
object DockLog {
    @Volatile private var last = ""

    fun say(message: String) {
        android.util.Log.i("Dockby", message)
    }

    /** Logs only when the message differs from the previous one, for checks that repeat every second. */
    fun sayOnce(message: String) {
        if (message == last) return
        last = message
        android.util.Log.i("Dockby", message)
    }
}

object Prefs {
    private const val FILE = "dockby"
    const val CLOCK_DIGITAL = "digital"
    const val CLOCK_ANALOG = "analog"

    fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun bool(c: Context, key: String, def: Boolean) = sp(c).getBoolean(key, def)
    private fun setBool(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean(key, v).apply()
    private fun int(c: Context, key: String, def: Int) = sp(c).getInt(key, def)
    private fun setInt(c: Context, key: String, v: Int) = sp(c).edit().putInt(key, v).apply()

    fun showPreviews(c: Context) = bool(c, "show_previews", true)
    fun setShowPreviews(c: Context, v: Boolean) = setBool(c, "show_previews", v)

    fun autoLaunch(c: Context) = bool(c, "auto_launch", true)
    fun setAutoLaunch(c: Context, v: Boolean) = setBool(c, "auto_launch", v)

    fun openUpright(c: Context) = bool(c, "open_upright", true)
    fun setOpenUpright(c: Context, v: Boolean) = setBool(c, "open_upright", v)

    fun openFlat(c: Context) = bool(c, "open_flat", false)
    fun setOpenFlat(c: Context, v: Boolean) = setBool(c, "open_flat", v)

    fun openOnBattery(c: Context) = bool(c, "open_on_battery", false)
    fun setOpenOnBattery(c: Context, v: Boolean) = setBool(c, "open_on_battery", v)

    /** How long the screen stays open when it is not charging. */
    fun batteryMinutes(c: Context) = int(c, "battery_minutes", 30)
    fun setBatteryMinutes(c: Context, v: Int) = setInt(c, "battery_minutes", v)

    fun analogClock(c: Context) = sp(c).getString("clock_style", CLOCK_DIGITAL) == CLOCK_ANALOG
    fun setAnalogClock(c: Context, v: Boolean) =
        sp(c).edit().putString("clock_style", if (v) CLOCK_ANALOG else CLOCK_DIGITAL).apply()

    /** Time zone id of the second clock, or null when it is off. */
    fun secondZone(c: Context): String? = sp(c).getString("second_zone", null)?.takeIf { it.isNotEmpty() }
    fun setSecondZone(c: Context, v: String?) = sp(c).edit().putString("second_zone", v ?: "").apply()

    fun pomodoroShown(c: Context) = bool(c, "pomo_shown", false)
    fun setPomodoroShown(c: Context, v: Boolean) = setBool(c, "pomo_shown", v)

    fun focusMin(c: Context) = int(c, "pomo_focus", 25)
    fun setFocusMin(c: Context, v: Int) = setInt(c, "pomo_focus", v)
    fun shortMin(c: Context) = int(c, "pomo_short", 5)
    fun setShortMin(c: Context, v: Int) = setInt(c, "pomo_short", v)
    fun longMin(c: Context) = int(c, "pomo_long", 15)
    fun setLongMin(c: Context, v: Int) = setInt(c, "pomo_long", v)
    fun rounds(c: Context) = int(c, "pomo_rounds", 4)
    fun setRounds(c: Context, v: Int) = setInt(c, "pomo_rounds", v)

    fun pomodoroAutoStart(c: Context) = bool(c, "pomo_auto", true)
    fun setPomodoroAutoStart(c: Context, v: Boolean) = setBool(c, "pomo_auto", v)
    fun pomodoroChime(c: Context) = bool(c, "pomo_chime", true)
    fun setPomodoroChime(c: Context, v: Boolean) = setBool(c, "pomo_chime", v)
    fun pomodoroVibrate(c: Context) = bool(c, "pomo_vibrate", true)
    fun setPomodoroVibrate(c: Context, v: Boolean) = setBool(c, "pomo_vibrate", v)

    fun autoLock(c: Context) = bool(c, "auto_lock", false)
    fun setAutoLock(c: Context, v: Boolean) = setBool(c, "auto_lock", v)

    fun attentionApps(c: Context): Set<String> =
        HashSet(sp(c).getStringSet("attention_apps", emptySet()) ?: emptySet())

    fun setAttentionApps(c: Context, v: Set<String>) =
        sp(c).edit().putStringSet("attention_apps", HashSet(v)).apply()
}
