package com.ry4nyeo.dockby

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** The landscape charging screen: clock on the left, notifications that need attention on the right. */
class StandbyActivity : Activity() {

    private lateinit var content: View
    private lateinit var dateView: TextView
    private lateinit var clockView: TextView
    private lateinit var eventBlock: View
    private lateinit var eventText: TextView
    private lateinit var batteryView: TextView
    private lateinit var countView: TextView
    private lateinit var emptyView: TextView
    private lateinit var cards: LinearLayout
    private lateinit var moreRow: View
    private lateinit var moreText: TextView
    private lateinit var moreChevron: ImageView
    private lateinit var scroll: ScrollView

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val stateListener = Runnable { onStateChanged() }
    private var auto = false
    private var expanded = false
    private var shiftIndex = 0
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    updateClock()
                    loadNextEvent()
                    shiftPixels()
                    render()
                }
                Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
                Intent.ACTION_SCREEN_OFF -> {
                    // The user switched the screen off: stay off until they unlock, replug or rotate.
                    if (auto) DockState.suppressed = true
                    DockState.standbyAlive = false
                    finish()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        auto = intent.getBooleanExtra(EXTRA_AUTO, false)
        DockState.standbyAlive = true

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_standby)
        hideSystemBars()

        content = findViewById(R.id.content)
        dateView = findViewById(R.id.date)
        clockView = findViewById(R.id.clock)
        eventBlock = findViewById(R.id.event_block)
        eventText = findViewById(R.id.event_text)
        batteryView = findViewById(R.id.battery)
        countView = findViewById(R.id.count)
        emptyView = findViewById(R.id.empty)
        cards = findViewById(R.id.cards)
        moreRow = findViewById(R.id.more_row)
        moreText = findViewById(R.id.more_text)
        moreChevron = findViewById(R.id.more_chevron)
        scroll = findViewById(R.id.scroll)

        moreRow.setOnClickListener {
            expanded = !expanded
            render()
            if (!expanded) scroll.scrollTo(0, 0)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
        DockState.addListener(stateListener)

        updateClock()
        loadNextEvent()
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        auto = intent.getBooleanExtra(EXTRA_AUTO, false)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        updateClock()
        render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        DockState.dismissed = true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        DockState.dismissed = true
        finish()
    }

    override fun onDestroy() {
        DockState.standbyAlive = false
        DockState.removeListener(stateListener)
        if (receiverRegistered) {
            try {
                unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        io.shutdown()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun onStateChanged() {
        if (isFinishing || isDestroyed) return
        if (auto && (!DockState.charging || !DockState.landscape)) {
            finish()
            return
        }
        render()
    }

    // ---- Left column ----

    private fun updateClock() {
        val now = Date()
        val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm"
        clockView.text = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
        dateView.text = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now)
    }

    private fun timeOf(millis: Long): String {
        val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val text = when {
            pct < 0 -> ""
            !plugged -> "On battery $pct%"
            status == BatteryManager.BATTERY_STATUS_FULL || pct >= 100 -> "Fully charged"
            else -> {
                val remaining = try {
                    getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1L
                } catch (_: Exception) {
                    -1L
                }
                if (remaining > 0) {
                    "Charging $pct%, full by ${timeOf(System.currentTimeMillis() + remaining)}"
                } else {
                    "Charging $pct%"
                }
            }
        }
        batteryView.text = text
    }

    private fun loadNextEvent() {
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            eventBlock.visibility = View.GONE
            return
        }
        if (io.isShutdown) return
        io.execute {
            var label: String? = null
            try {
                val now = System.currentTimeMillis()
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(builder, now)
                ContentUris.appendId(builder, now + 24L * 60 * 60 * 1000)
                contentResolver.query(
                    builder.build(),
                    arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
                    "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.BEGIN} >= ?",
                    arrayOf(now.toString()),
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val title = c.getString(0)?.trim().orEmpty().ifEmpty { "Untitled event" }
                        label = "${timeOf(c.getLong(1))} $title"
                    }
                }
            } catch (_: Exception) {
            }
            val result = label
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (result == null) {
                    eventBlock.visibility = View.GONE
                } else {
                    eventText.text = result
                    eventBlock.visibility = View.VISIBLE
                }
            }
        }
    }

    /** Nudges the layout a few pixels each minute so a static image does not rest on the same OLED pixels. */
    private fun shiftPixels() {
        val d = resources.displayMetrics.density
        shiftIndex = (shiftIndex + 1) % SHIFTS.size
        content.translationX = SHIFTS[shiftIndex][0] * d
        content.translationY = SHIFTS[shiftIndex][1] * d
    }

    // ---- Right column ----

    private fun render() {
        val all = DockState.items
        val priority = all.filter { it.priority }
        val rest = all.filter { !it.priority }
        val showPreviews = Prefs.showPreviews(this)

        if (priority.isEmpty()) {
            countView.visibility = View.GONE
        } else {
            countView.text = priority.size.toString()
            countView.visibility = View.VISIBLE
        }

        val shown = if (expanded) priority + rest else priority.take(MAX_CARDS)
        cards.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val gap = (8 * resources.displayMetrics.density).toInt()
        for ((index, item) in shown.withIndex()) {
            val card = inflater.inflate(R.layout.item_card, cards, false)
            card.findViewById<ImageView>(R.id.icon).setImageResource(
                when (item.kind) {
                    DockItem.KIND_MAIL -> R.drawable.ic_mail
                    DockItem.KIND_CHAT -> R.drawable.ic_chat
                    else -> R.drawable.ic_bell
                }
            )
            card.findViewById<View>(R.id.dot).visibility = if (item.priority) View.VISIBLE else View.GONE
            card.findViewById<TextView>(R.id.sender).text = item.title
            card.findViewById<TextView>(R.id.app).text = item.appLabel
            card.findViewById<TextView>(R.id.time).text = ago(item.postTime)
            val preview = card.findViewById<TextView>(R.id.preview)
            if (showPreviews && item.text.isNotEmpty()) {
                preview.text = item.text
                preview.visibility = View.VISIBLE
            } else {
                preview.visibility = View.GONE
            }
            card.contentDescription = "${item.title}, ${item.appLabel}"
            card.setOnClickListener { open(item) }
            if (index > 0) {
                (card.layoutParams as LinearLayout.LayoutParams).topMargin = gap
            }
            cards.addView(card)
        }

        val hidden = all.size - shown.size
        when {
            expanded -> {
                moreText.text = "Show less"
                moreChevron.rotation = 180f
                moreRow.visibility = View.VISIBLE
            }
            hidden > 0 -> {
                moreText.text = if (priority.size > MAX_CARDS) "$hidden more" else "$hidden more from other apps"
                moreChevron.rotation = 0f
                moreRow.visibility = View.VISIBLE
            }
            else -> moreRow.visibility = View.GONE
        }

        if (shown.isEmpty()) {
            emptyView.text = if (DockState.listenerConnected) {
                "Nothing needs your attention"
            } else {
                "Notification access is off. Open Dockby to turn it on."
            }
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
        }
    }

    private fun ago(postTime: Long): String {
        val minutes = (System.currentTimeMillis() - postTime) / 60000
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "$minutes min"
            minutes < 1440 -> "${minutes / 60} h"
            else -> "${minutes / 1440} d"
        }
    }

    private fun open(item: DockItem) {
        val pending = item.contentIntent ?: return
        DockState.dismissed = true
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    send(pending)
                }
            })
        } else {
            send(pending)
        }
    }

    private fun send(pending: PendingIntent) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val options = ActivityOptions.makeBasic()
                options.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                pending.send(this, 0, null, null, null, null, options.toBundle())
            } else {
                pending.send()
            }
        } catch (_: Exception) {
        }
        finish()
    }

    companion object {
        const val EXTRA_AUTO = "auto"
        private const val MAX_CARDS = 3
        private val SHIFTS = arrayOf(
            floatArrayOf(0f, 0f),
            floatArrayOf(3f, 2f),
            floatArrayOf(-2f, 3f),
            floatArrayOf(-3f, -2f),
            floatArrayOf(2f, -3f)
        )
    }
}
