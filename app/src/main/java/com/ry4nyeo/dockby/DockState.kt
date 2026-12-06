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
    val contentIntent: PendingIntent?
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
    @Volatile var landscape = false

    /** The user left the charging screen (back, home, opened a notification). */
    @Volatile var dismissed = false

    /** The user turned the screen off while the charging screen was showing. */
    @Volatile var suppressed = false

    @Volatile var standbyAlive = false

    /** Set by the listener service; asks it to rebuild the list (for example after options change). */
    @Volatile var requestRefresh: Runnable? = null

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
}

object Prefs {
    private const val FILE = "dockby"
    private const val KEY_PREVIEWS = "show_previews"
    private const val KEY_AUTO = "auto_launch"
    private const val KEY_APPS = "attention_apps"

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun showPreviews(c: Context) = sp(c).getBoolean(KEY_PREVIEWS, true)
    fun setShowPreviews(c: Context, v: Boolean) = sp(c).edit().putBoolean(KEY_PREVIEWS, v).apply()

    fun autoLaunch(c: Context) = sp(c).getBoolean(KEY_AUTO, true)
    fun setAutoLaunch(c: Context, v: Boolean) = sp(c).edit().putBoolean(KEY_AUTO, v).apply()

    fun attentionApps(c: Context): Set<String> =
        HashSet(sp(c).getStringSet(KEY_APPS, emptySet()) ?: emptySet())

    fun setAttentionApps(c: Context, v: Set<String>) =
        sp(c).edit().putStringSet(KEY_APPS, HashSet(v)).apply()
}
