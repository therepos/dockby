package com.ry4nyeo.dockby

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

/** Keeps the pomodoro state on disk, schedules the end-of-session alarm and raises the alert. */
object Pomodoro {
    private const val CHANNEL = "pomodoro"
    private const val NOTIFICATION_ID = 41

    // A second, in-app timer for the end of the session. The system alarm is only exact when
    // the user has switched on "Alarms & reminders" for Dockby; without it the alarm can come
    // late. While the app is alive and the phone is awake (as it is on a charger) this timer
    // rings on time, and the alarm stays as the fallback for a sleeping phone.
    private val handler = Handler(Looper.getMainLooper())
    private var backup: Runnable? = null

    fun config(c: Context) = PomodoroConfig(
        focusMin = Prefs.focusMin(c),
        shortMin = Prefs.shortMin(c),
        longMin = Prefs.longMin(c),
        rounds = Prefs.rounds(c),
        autoStart = Prefs.pomodoroAutoStart(c)
    )

    private fun load(c: Context): PomodoroState {
        val sp = Prefs.sp(c)
        if (!sp.contains("ps_mode")) return PomodoroEngine.initial(config(c))
        return PomodoroState(
            mode = sp.getInt("ps_mode", PomodoroEngine.FOCUS),
            running = sp.getBoolean("ps_running", false),
            remainingMs = sp.getLong("ps_remaining", 0L),
            endAt = sp.getLong("ps_end", 0L),
            completed = sp.getInt("ps_completed", 0)
        )
    }

    private fun save(c: Context, s: PomodoroState) {
        Prefs.sp(c).edit()
            .putInt("ps_mode", s.mode)
            .putBoolean("ps_running", s.running)
            .putLong("ps_remaining", s.remainingMs)
            .putLong("ps_end", s.endAt)
            .putInt("ps_completed", s.completed)
            .apply()
    }

    /** Brings the saved state up to date and returns it. Alerts once if a session ended. */
    @Synchronized
    fun sync(c: Context): PomodoroState {
        val app = c.applicationContext
        val cfg = config(app)
        val (state, ended) = PomodoroEngine.advance(load(app), cfg, System.currentTimeMillis())
        if (ended > 0) {
            save(app, state)
            schedule(app, state)
            alert(app, state)
        }
        return state
    }

    @Synchronized
    fun toggle(c: Context) = change(c) { s, cfg -> PomodoroEngine.toggle(s, cfg, System.currentTimeMillis()) }

    @Synchronized
    fun reset(c: Context) = change(c) { s, cfg -> PomodoroEngine.reset(s, cfg) }

    @Synchronized
    fun select(c: Context, mode: Int) = change(c) { s, cfg -> PomodoroEngine.select(s, cfg, mode) }

    @Synchronized
    fun skip(c: Context) = change(c) { s, cfg -> PomodoroEngine.finish(s, cfg, System.currentTimeMillis()) }

    /** Back to a fresh, paused focus session, for example after the lengths change. */
    @Synchronized
    fun resetAll(c: Context) = change(c) { _, cfg -> PomodoroEngine.initial(cfg) }

    private fun change(c: Context, f: (PomodoroState, PomodoroConfig) -> PomodoroState): PomodoroState {
        val app = c.applicationContext
        val cfg = config(app)
        val current = PomodoroEngine.advance(load(app), cfg, System.currentTimeMillis()).first
        val next = f(current, cfg)
        save(app, next)
        schedule(app, next)
        DockState.notifyChanged()
        return next
    }

    private fun alarmIntent(c: Context): PendingIntent =
        PendingIntent.getBroadcast(
            c, 1, Intent(c, PomodoroAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Sets the end-of-session alarm again, for example after the exact-alarm setting changes. */
    @Synchronized
    fun reschedule(c: Context) {
        val app = c.applicationContext
        schedule(app, sync(app))
    }

    fun exactAlarmsAllowed(c: Context): Boolean = try {
        c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    } catch (_: Exception) {
        false
    }

    private fun schedule(c: Context, s: PomodoroState) {
        backup?.let { handler.removeCallbacks(it) }
        backup = null
        if (s.running) {
            val r = Runnable { sync(c) }
            backup = r
            handler.postDelayed(r, (s.endAt - System.currentTimeMillis()).coerceAtLeast(0L) + 250L)
        }
        try {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = alarmIntent(c)
            if (!s.running) {
                am.cancel(pi)
            } else if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.endAt, pi)
            }
        } catch (_: Exception) {
        }
    }

    fun modeMessage(mode: Int): String = when (mode) {
        PomodoroEngine.SHORT -> "Focus done. Time for a short break."
        PomodoroEngine.LONG -> "Focus done. Time for a long break."
        else -> "Break over. Back to focus."
    }

    private fun alert(c: Context, s: PomodoroState) {
        DockState.pomodoroPulseAt = SystemClock.uptimeMillis()
        if (Prefs.pomodoroChime(c)) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                RingtoneManager.getRingtone(c, uri)?.play()
            } catch (_: Exception) {
            }
        }
        if (Prefs.pomodoroVibrate(c)) {
            try {
                val vibrator = c.getSystemService(VibratorManager::class.java)?.defaultVibrator
                val effect = VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1)
                if (Build.VERSION.SDK_INT >= 33) {
                    vibrator?.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
                } else {
                    vibrator?.vibrate(effect)
                }
            } catch (_: Exception) {
            }
        }
        if (!DockState.standbyVisible) notify(c, s)
        DockState.notifyChanged()
    }

    private fun notify(c: Context, s: PomodoroState) {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(CHANNEL, "Pomodoro timer", NotificationManager.IMPORTANCE_DEFAULT)
            channel.setSound(null, null)
            channel.enableVibration(false)
            nm.createNotificationChannel(channel)
            val open = PendingIntent.getActivity(
                c, 2, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle("Dockby pomodoro")
                .setContentText(modeMessage(s.mode))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIFICATION_ID, n)
        } catch (_: Exception) {
        }
    }
}

/**
 * Fires when a running session reaches its end, even if the charging screen is closed, and when
 * the user switches "Alarms & reminders" on for Dockby, so a running session gets an exact alarm.
 */
class PomodoroAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            Pomodoro.reschedule(context)
        } else {
            Pomodoro.sync(context)
        }
    }
}
