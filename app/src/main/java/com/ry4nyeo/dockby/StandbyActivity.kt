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
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.CalendarContract
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The charging screen: time (digital or analog, with an optional pomodoro) and the
 * notifications that need attention. Lays out side by side in landscape and stacked in portrait.
 */
class StandbyActivity : Activity() {

    private class Event(val begin: Long, val title: String)

    private lateinit var content: View
    private lateinit var dateRow: View
    private lateinit var dateView: TextView
    private lateinit var secondCityView: TextView
    private lateinit var clockView: TextView
    private lateinit var dialRow: LinearLayout
    private lateinit var analogClock: AnalogClockView
    private lateinit var pomoRing: PomodoroRingView
    private lateinit var dialCaptionRow: View
    private lateinit var localCity: TextView
    private lateinit var pillsRing: LinearLayout
    private lateinit var pomoCard: View
    private lateinit var pomoReadout: TextView
    private lateinit var pillsCard: LinearLayout
    private lateinit var pomoProgress: ProgressBar
    private lateinit var pomoDots: LinearLayout
    private lateinit var timeSpacer: View
    private lateinit var agenda: View
    private lateinit var eventsBox: LinearLayout
    private lateinit var batteryView: TextView
    private lateinit var countView: TextView
    private lateinit var emptyView: TextView
    private lateinit var cards: LinearLayout
    private lateinit var moreRow: View
    private lateinit var moreText: TextView
    private lateinit var moreChevron: ImageView
    private lateinit var scroll: ScrollView
    private lateinit var touchShield: View
    private lateinit var lockHint: TextView
    private lateinit var lockButton: ImageView
    private lateinit var rotateButton: ImageView

    private val handler = Handler(Looper.getMainLooper())
    private var io: ExecutorService = Executors.newSingleThreadExecutor()
    private val stateListener = Runnable { onStateChanged() }
    private val tick = object : Runnable {
        override fun run() {
            renderPomodoro()
            handler.postDelayed(this, 1000L - (System.currentTimeMillis() % 1000L) + 20L)
        }
    }
    private val autoLockRunnable = Runnable { if (Prefs.autoLock(this) && !locked) setLocked(true) }
    private val hideHint = Runnable { lockHint.visibility = View.GONE }
    private val batteryTimeout = Runnable {
        // Off the charger the screen only stays open for the time chosen in the options.
        DockLog.say("screen: battery time limit reached, closing")
        DockState.suppressed = true
        finish()
    }

    /**
     * A screen that left the display within moments of opening is kept, as the system often hides
     * and shows it again while waking the phone. If it has not come back by now, close it so it
     * does not linger behind the lock screen.
     */
    private val lingerCheck = Runnable {
        if (!started && !isFinishing && !isDestroyed && !waitingForUnlock) {
            DockLog.say("screen: did not come back after opening, closing")
            finish()
        }
    }

    /** Opening wakes the phone. If the phone is still dark a while later, close and start over. */
    private val darkCheck = Runnable {
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        if (started && !screenOn && !isFinishing && !isDestroyed) {
            DockLog.say("screen: the phone stayed dark after opening, closing")
            finish()
        }
    }

    /** The clock and the countdown use the phone's own font, like the second clock and the date. */
    private val displayFace: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    private var auto = false
    private var demo = false
    private var expanded = false
    private var locked = false
    private var landscape = true
    private var shiftIndex = 0
    private var receiverRegistered = false
    private var events: List<Event> = emptyList()
    private var lastBattery: Intent? = null
    private var lastPulse = 0L
    private var forcedOrient: String? = null
    private var manualRotation = false
    private var onBatteryTimer = false
    private var shownAt = 0L
    private var started = false
    private var waitingForUnlock = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED -> {
                    updateClock()
                    loadEvents()
                    shiftPixels()
                    renderCards()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    lastBattery = intent
                    updateBattery(intent)
                }
                Intent.ACTION_SCREEN_OFF -> {
                    // This screen wakes the phone as it opens, and the system can deliver the
                    // "screen went off" notice from just before that only afterwards. If the
                    // screen is on right now, the notice is stale: ignore it.
                    val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
                    if (screenOn) {
                        DockLog.say("screen: ignored a late screen-off notice")
                    } else if (!settled()) {
                        // The notice is about the screen going off before this opened, or within
                        // moments of it: not the user switching this screen off. lingerCheck and
                        // darkCheck close a screen that then stays hidden or dark.
                        DockLog.say("screen: ignored a screen-off notice from before this had settled")
                    } else {
                        // The user switched the screen off on purpose while this was showing:
                        // stay off until they unlock, replug or move the phone.
                        if (auto && started) DockState.suppressed = true
                        DockLog.say("screen: phone screen went off, wasShowing=$started, closing")
                        DockState.standbyAlive = false
                        finish()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
        DockState.standbyAlive = true

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bindLayout()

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

        // Android 13 and later deliver the back gesture here; older versions use onBackPressed.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                closeByUser()
            }
        }
    }

    private fun closeByUser() {
        DockState.dismissed = true
        finish()
    }

    private fun readIntent(intent: Intent) {
        auto = intent.getBooleanExtra(EXTRA_AUTO, false)
        demo = intent.getBooleanExtra(EXTRA_DEMO, false)
        forcedOrient = intent.getStringExtra(EXTRA_ORIENT)
        manualRotation = false
        requestedOrientation = when (forcedOrient) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        shownAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(darkCheck)
        handler.postDelayed(darkCheck, LINGER_MS)
        applyOptions()
        renderAll()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindLayout()
    }

    /** On the display long enough that leaving it is the user's doing, not part of opening. */
    private fun settled(): Boolean = shownAt != 0L && SystemClock.uptimeMillis() - shownAt > SETTLE_MS

    override fun onStart() {
        super.onStart()
        started = true
        DockState.standbyVisible = true
        if (shownAt == 0L) shownAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(lingerCheck)
        handler.removeCallbacks(darkCheck)
        handler.postDelayed(darkCheck, LINGER_MS)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        applyOptions()
        renderAll()
        armAutoLock()
    }

    override fun onStop() {
        started = false
        DockState.standbyVisible = false
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        val settled = settled()
        // Only a screen that had really been showing counts as "switched off by the user".
        DockState.standbyStoppedAt = if (screenOn || !settled) 0L else SystemClock.uptimeMillis()
        if (!settled && !isFinishing && !isChangingConfigurations) {
            handler.removeCallbacks(lingerCheck)
            handler.postDelayed(lingerCheck, LINGER_MS)
        }
        if (settled && !isFinishing && !isChangingConfigurations) {
            if (!screenOn) {
                // This screen keeps the display on, so the display going off means the user
                // pressed the power button: stay off until they unlock, replug or move the phone.
                // Decided here rather than on the screen-off broadcast, which can arrive late.
                if (auto) DockState.suppressed = true
                DockLog.say("screen: switched off with the power button, closing")
                finish()
            } else if (!waitingForUnlock) {
                // Left for another app or the home screen while the phone is in use: close rather
                // than linger in the background, so the next lock starts cleanly. Not while the
                // unlock prompt for a tapped notification is up.
                DockLog.say("screen: left while the phone is in use, closing")
                DockState.dismissed = true
                finish()
            }
        }
        handler.removeCallbacks(tick)
        handler.removeCallbacks(autoLockRunnable)
        handler.removeCallbacks(darkCheck)
        // The battery time limit only runs while this is on the display.
        handler.removeCallbacks(batteryTimeout)
        onBatteryTimer = false
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeByUser()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) armAutoLock()
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        DockState.standbyAlive = false
        DockState.standbyVisible = false
        DockState.removeListener(stateListener)
        handler.removeCallbacksAndMessages(null)
        // Lets the listener service stop the tilt sensor if it was only running for this screen.
        DockState.notifyChanged()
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

    /**
     * From Android 15 the screen is drawn right across the camera cut-out, where older versions
     * kept the window clear of it. Pads the whole layout by the cut-out so nothing sits under it.
     */
    private fun keepClearOfCameraCutout(root: View) {
        root.setOnApplyWindowInsetsListener { view, insets ->
            val cut = insets.getInsets(WindowInsets.Type.displayCutout())
            view.setPadding(cut.left, cut.top, cut.right, cut.bottom)
            insets
        }
        root.requestApplyInsets()
    }

    /**
     * Width and height of the screen in dp without the navigation bar and the camera cut-out,
     * the same area on every Android version, so the clock and dial keep their size.
     */
    private fun usableSizeDp(): Pair<Float, Float> {
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
        )
        val density = resources.displayMetrics.density
        val width = (metrics.bounds.width() - insets.left - insets.right) / density
        val height = (metrics.bounds.height() - insets.top - insets.bottom) / density
        return width to height
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    // ---- Layout ----

    /** Inflates the layout for the current orientation and reconnects every view. */
    private fun bindLayout() {
        landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        setContentView(R.layout.activity_standby)
        hideSystemBars()
        keepClearOfCameraCutout(findViewById(R.id.root))

        content = findViewById(R.id.content)
        dateRow = findViewById(R.id.date_row)
        dateView = findViewById(R.id.date)
        secondCityView = findViewById(R.id.second_city)
        clockView = findViewById(R.id.clock)
        dialRow = findViewById(R.id.dial_row)
        analogClock = findViewById(R.id.analog_clock)
        pomoRing = findViewById(R.id.pomo_ring)
        dialCaptionRow = findViewById(R.id.dial_caption_row)
        localCity = findViewById(R.id.local_city)
        pillsRing = findViewById(R.id.pills_ring)
        pomoCard = findViewById(R.id.pomo_card)
        pomoReadout = findViewById(R.id.pomo_readout)
        pillsCard = findViewById(R.id.pills_card)
        pomoProgress = findViewById(R.id.pomo_progress)
        pomoDots = findViewById(R.id.pomo_dots)
        timeSpacer = findViewById(R.id.time_spacer)
        agenda = findViewById(R.id.agenda)
        eventsBox = findViewById(R.id.events)
        batteryView = findViewById(R.id.battery)
        countView = findViewById(R.id.count)
        emptyView = findViewById(R.id.empty)
        cards = findViewById(R.id.cards)
        moreRow = findViewById(R.id.more_row)
        moreText = findViewById(R.id.more_text)
        moreChevron = findViewById(R.id.more_chevron)
        scroll = findViewById(R.id.scroll)
        touchShield = findViewById(R.id.touch_shield)
        lockHint = findViewById(R.id.lock_hint)
        lockButton = findViewById(R.id.lock_button)
        rotateButton = findViewById(R.id.rotate_button)
        clockView.typeface = displayFace
        pomoReadout.typeface = displayFace
        pomoRing.timeTypeface = displayFace

        rotateButton.setOnClickListener {
            // Lying flat the phone cannot tell which way is up, so the layout is turned by hand.
            manualRotation = true
            requestedOrientation = if (landscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }

        moreRow.setOnClickListener {
            expanded = !expanded
            renderCards()
            if (!expanded) scroll.scrollTo(0, 0)
        }

        attachPomodoroGestures(pomoRing)
        attachPomodoroGestures(pomoReadout)

        lockButton.setOnClickListener {
            if (locked) showLockHint() else setLocked(true)
        }
        lockButton.setOnLongClickListener {
            if (locked) setLocked(false)
            true
        }
        touchShield.setOnClickListener { showLockHint() }
        setLocked(locked)

        shiftIndex = 0
        applyOptions()
        renderAll()
    }

    /** Shows the pieces that match the chosen clock style and pomodoro setting. */
    private fun applyOptions() {
        val analog = Prefs.analogClock(this)
        val pomodoro = Prefs.pomodoroShown(this)
        val zone = Prefs.secondZone(this)
        val (widthDp, heightDp) = usableSizeDp()

        dateRow.visibility = if (analog) View.GONE else View.VISIBLE
        clockView.visibility = if (analog) View.GONE else View.VISIBLE
        dialRow.visibility = if (analog) View.VISIBLE else View.GONE
        pomoRing.visibility = if (analog && pomodoro) View.VISIBLE else View.GONE
        dialCaptionRow.visibility = if (analog && pomodoro) View.VISIBLE else View.GONE
        pomoCard.visibility = if (!analog && pomodoro) View.VISIBLE else View.GONE
        analogClock.secondZoneId = zone

        // Digital clock size follows the screen so it fits small and large displays.
        val clockDp = if (landscape) {
            (heightDp * (if (pomodoro) 0.25f else 0.29f)).coerceIn(64f, 132f)
        } else {
            (widthDp * (if (pomodoro) 0.27f else 0.30f)).coerceIn(64f, 132f)
        }
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clockDp)

        // In landscape the dial takes whatever height is left; in portrait it has a set height.
        val dialParams = dialRow.layoutParams as LinearLayout.LayoutParams
        val spacerParams = timeSpacer.layoutParams as LinearLayout.LayoutParams
        if (landscape) {
            if (analog) {
                dialParams.height = 0
                dialParams.weight = 1f
                spacerParams.height = dp(12f)
                spacerParams.weight = 0f
            } else {
                spacerParams.height = 0
                spacerParams.weight = 1f
            }
        } else {
            val side = if (pomodoro) (widthDp - 56f - 16f) / 2f else (widthDp * 0.62f)
            dialParams.height = dp(side.coerceIn(120f, 300f))
            dialParams.weight = 0f
            spacerParams.height = dp(20f)
            spacerParams.weight = 0f
        }
        dialRow.layoutParams = dialParams
        timeSpacer.layoutParams = spacerParams

        localCity.text = TimeUtil.cityLabel(TimeZone.getDefault().id)
        buildPills(pillsRing, true)
        buildPills(pillsCard, false)
    }

    /** The rotate button only shows when the tilt sensor cannot tell how the phone is turned. */
    private fun updateRotateButton() {
        val o = DockState.orientation
        val known = o == OrientationClassifier.LANDSCAPE || o == OrientationClassifier.UPRIGHT
        if (known && manualRotation && forcedOrient == null) {
            // Standing again: go back to following the phone.
            manualRotation = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        rotateButton.visibility = if (known || forcedOrient != null) View.GONE else View.VISIBLE
    }

    /** Off the charger, an automatic session ends after the time set in the options. */
    private fun updateBatteryTimer() {
        val wanted = started && auto && !DockState.charging
        if (wanted == onBatteryTimer) return
        onBatteryTimer = wanted
        handler.removeCallbacks(batteryTimeout)
        if (wanted) {
            handler.postDelayed(batteryTimeout, Prefs.batteryMinutes(this).coerceIn(1, 600) * 60_000L)
        }
    }

    private fun renderAll() {
        updateRotateButton()
        updateBatteryTimer()
        updateClock()
        lastBattery?.let { updateBattery(it) }
        loadEvents()
        renderCards()
        renderPomodoro()
    }

    private fun onStateChanged() {
        if (isFinishing || isDestroyed) return
        if (auto && DockState.pickedUp) {
            DockState.pickedUp = false
            DockLog.say("screen: phone picked up, closing")
            finish()
            return
        }
        if (auto && !DockState.mayShow(this)) {
            DockLog.say("screen: no longer resting on a charger or stand (charging=${DockState.charging}, orientation=${DockState.orientation}), closing")
            finish()
            return
        }
        updateRotateButton()
        updateBatteryTimer()
        renderCards()
        renderPomodoro()
    }

    // ---- Time, date, second city ----

    private fun timePattern(withMarker: Boolean): String =
        if (DateFormat.is24HourFormat(this)) "HH:mm" else if (withMarker) "h:mm a" else "h:mm"

    private fun timeOf(millis: Long, zone: TimeZone? = null): String {
        val fmt = SimpleDateFormat(timePattern(true), Locale.getDefault())
        if (zone != null) fmt.timeZone = zone
        return fmt.format(Date(millis))
    }

    private fun updateClock() {
        val now = Date()
        clockView.text = SimpleDateFormat(timePattern(false), Locale.getDefault()).format(now)
        dateView.text = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now)
        val zoneId = Prefs.secondZone(this)
        if (zoneId == null) {
            secondCityView.visibility = View.GONE
        } else {
            val label = TimeUtil.cityLabel(zoneId)
            val text = SpannableStringBuilder("$label ${timeOf(now.time, TimeZone.getTimeZone(zoneId))}")
            text.setSpan(
                ForegroundColorSpan(getColor(R.color.text_3)), 0, label.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            secondCityView.text = text
            secondCityView.visibility = View.VISIBLE
        }
        analogClock.invalidate()
    }

    private fun updateBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (auto && !plugged && pct in 0 until DockListenerService.MIN_BATTERY_PERCENT) {
            // Too little battery left to keep the screen on.
            DockLog.say("screen: battery below the limit, closing")
            DockState.suppressed = true
            finish()
            return
        }
        batteryView.text = when {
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
    }

    // ---- Up next ----

    private fun loadEvents() {
        if (demo) {
            val now = System.currentTimeMillis()
            events = listOf(
                Event(now + 94 * 60_000L, "Dinner with family"),
                Event(now + 244 * 60_000L, "Badminton with Marcus"),
                Event(now + 17 * 3_600_000L, "Team stand-up")
            )
            renderEvents()
            return
        }
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            events = emptyList()
            renderEvents()
            return
        }
        if (io.isShutdown) return
        io.execute {
            val found = ArrayList<Event>()
            try {
                val now = System.currentTimeMillis()
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(builder, now)
                ContentUris.appendId(builder, now + 7L * 24 * 60 * 60 * 1000)
                contentResolver.query(
                    builder.build(),
                    arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
                    "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.BEGIN} >= ?",
                    arrayOf(now.toString()),
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { c ->
                    while (c.moveToNext() && found.size < MAX_EVENTS) {
                        val title = c.getString(0)?.trim().orEmpty().ifEmpty { "Untitled event" }
                        found.add(Event(c.getLong(1), title))
                    }
                }
            } catch (_: Exception) {
            }
            handler.post {
                if (isFinishing || isDestroyed) return@post
                events = found
                renderEvents()
            }
        }
    }

    private fun renderEvents() {
        eventsBox.removeAllViews()
        if (events.isEmpty()) {
            agenda.visibility = View.GONE
            return
        }
        agenda.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(this)
        val now = System.currentTimeMillis()
        for ((index, event) in events.take(MAX_EVENTS).withIndex()) {
            val row = inflater.inflate(R.layout.item_event, eventsBox, false)
            val time = row.findViewById<TextView>(R.id.event_time)
            val title = row.findViewById<TextView>(R.id.event_title)
            time.text = timeOf(event.begin)
            val tag = TimeUtil.dayTag(now, event.begin, TimeZone.getDefault(), Locale.getDefault())
            if (tag.isEmpty()) {
                title.text = event.title
            } else {
                val text = SpannableStringBuilder("${event.title}  $tag")
                text.setSpan(
                    ForegroundColorSpan(getColor(R.color.text_3)),
                    event.title.length, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                title.text = text
            }
            if (index == 0) {
                time.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                time.setTextColor(getColor(R.color.accent))
                title.setTextColor(getColor(R.color.text))
            }
            eventsBox.addView(row)
        }
    }

    /** Nudges the layout a few pixels each minute so a static image does not rest on the same OLED pixels. */
    private fun shiftPixels() {
        val d = resources.displayMetrics.density
        shiftIndex = (shiftIndex + 1) % SHIFTS.size
        content.translationX = SHIFTS[shiftIndex][0] * d
        content.translationY = SHIFTS[shiftIndex][1] * d
    }

    // ---- Pomodoro ----

    private fun attachPomodoroGestures(view: View) {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                Pomodoro.toggle(this@StandbyActivity)
                renderPomodoro()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                Pomodoro.skip(this@StandbyActivity)
                renderPomodoro()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                Pomodoro.reset(this@StandbyActivity)
                renderPomodoro()
            }
        })
        view.isClickable = true
        view.setOnTouchListener { v, event ->
            val handled = detector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
            handled
        }
    }

    private fun pillMinutes(mode: Int): Int = when (mode) {
        PomodoroEngine.SHORT -> Prefs.shortMin(this)
        PomodoroEngine.LONG -> Prefs.longMin(this)
        else -> Prefs.focusMin(this)
    }

    private fun buildPills(container: LinearLayout, centered: Boolean) {
        container.removeAllViews()
        container.gravity = if (centered) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        val modes = intArrayOf(PomodoroEngine.FOCUS, PomodoroEngine.SHORT, PomodoroEngine.LONG)
        val names = arrayOf("Focus", "Short break", "Long break")
        for ((index, mode) in modes.withIndex()) {
            val pill = TextView(this)
            pill.text = pillMinutes(mode).toString()
            pill.gravity = Gravity.CENTER
            pill.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            pill.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            pill.tag = mode
            pill.contentDescription = "${names[index]}, ${pillMinutes(mode)} minutes"
            pill.isClickable = true
            pill.setOnClickListener {
                Pomodoro.select(this, mode)
                renderPomodoro()
            }
            val params = LinearLayout.LayoutParams(dp(46f), dp(30f))
            if (index > 0) params.marginStart = dp(8f)
            container.addView(pill, params)
        }
    }

    private fun stylePills(container: LinearLayout, mode: Int) {
        for (i in 0 until container.childCount) {
            val pill = container.getChildAt(i) as? TextView ?: continue
            val on = pill.tag == mode
            pill.setBackgroundResource(if (on) R.drawable.pill_on else R.drawable.pill_off)
            pill.setTextColor(if (on) 0xFF000000.toInt() else getColor(R.color.text_2))
        }
    }

    private fun renderPomodoro() {
        if (!Prefs.pomodoroShown(this)) return
        val cfg = Pomodoro.config(this)
        val state = Pomodoro.sync(this)
        val now = System.currentTimeMillis()
        val timeText = TimeUtil.mmss(PomodoroEngine.remaining(state, now))
        val fraction = PomodoroEngine.fraction(state, cfg, now)
        val label = when (state.mode) {
            PomodoroEngine.SHORT -> "BREAK"
            PomodoroEngine.LONG -> "LONG BREAK"
            else -> "FOCUS"
        }

        pomoRing.set(label, timeText, fraction, state.running, state.completed, cfg.rounds)
        stylePills(pillsRing, state.mode)

        pomoReadout.text = timeText
        pomoReadout.setTextColor(if (state.running) 0xFFFFFFFF.toInt() else getColor(R.color.text_2))
        pomoReadout.contentDescription = "Pomodoro timer, $label, $timeText left"
        pomoProgress.progress = (fraction * 1000).toInt()
        stylePills(pillsCard, state.mode)
        val rounds = cfg.rounds.coerceIn(1, 8)
        if (pomoDots.childCount != rounds) {
            pomoDots.removeAllViews()
            for (i in 0 until rounds) {
                val dot = View(this)
                val params = LinearLayout.LayoutParams(dp(8f), dp(8f))
                if (i > 0) params.marginStart = dp(5f)
                pomoDots.addView(dot, params)
            }
        }
        for (i in 0 until pomoDots.childCount) {
            val dot = pomoDots.getChildAt(i)
            dot.setBackgroundResource(R.drawable.dot)
            dot.alpha = if (i < state.completed) 1f else 0.22f
        }

        // Pulse once when a session has just ended.
        val pulse = DockState.pomodoroPulseAt
        if (pulse != lastPulse && SystemClock.uptimeMillis() - pulse < 5000) {
            lastPulse = pulse
            val target: View = if (Prefs.analogClock(this)) pomoRing else pomoCard
            target.animate().cancel()
            target.alpha = 1f
            target.animate().alpha(0.25f).setDuration(350).withEndAction {
                target.animate().alpha(1f).setDuration(350).withEndAction {
                    target.animate().alpha(0.25f).setDuration(350).withEndAction {
                        target.animate().alpha(1f).setDuration(350).start()
                    }.start()
                }.start()
            }.start()
        }
    }

    // ---- Touch lock ----

    private fun setLocked(value: Boolean) {
        locked = value
        touchShield.visibility = if (value) View.VISIBLE else View.GONE
        lockButton.setImageResource(if (value) R.drawable.ic_lock else R.drawable.ic_lock_open)
        lockButton.contentDescription = if (value) "Touches locked. Hold to unlock" else "Lock touches"
        if (!value) {
            lockHint.visibility = View.GONE
            armAutoLock()
        }
    }

    private fun showLockHint() {
        lockHint.visibility = View.VISIBLE
        handler.removeCallbacks(hideHint)
        handler.postDelayed(hideHint, 2000)
    }

    private fun armAutoLock() {
        handler.removeCallbacks(autoLockRunnable)
        if (Prefs.autoLock(this) && !locked) handler.postDelayed(autoLockRunnable, AUTO_LOCK_MS)
    }

    // ---- Needs attention ----

    private fun currentItems(): List<DockItem> = if (demo) DemoData.items() else DockState.items

    private fun renderCards() {
        val all = currentItems()
        val priority = all.filter { it.priority }
        val rest = all.filter { !it.priority }
        val showPreviews = Prefs.showPreviews(this)
        val now = System.currentTimeMillis()

        if (priority.isEmpty()) {
            countView.visibility = View.GONE
        } else {
            countView.text = priority.size.toString()
            countView.visibility = View.VISIBLE
        }

        // Portrait fits four cards under the plain digital clock; the dial and the timer leave room for three.
        val roomy = !landscape && !Prefs.analogClock(this) && !Prefs.pomodoroShown(this)
        val maxCards = if (roomy) 4 else 3
        val shown = if (expanded) priority + rest else priority.take(maxCards)
        cards.removeAllViews()
        val inflater = LayoutInflater.from(this)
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
            card.findViewById<TextView>(R.id.time).text = TimeUtil.ago(now, item.postTime)
            val preview = card.findViewById<TextView>(R.id.preview)
            if (showPreviews && item.text.isNotEmpty()) {
                preview.text = item.text
                preview.visibility = View.VISIBLE
            } else {
                preview.visibility = View.GONE
            }
            card.contentDescription = "${item.title}, ${item.appLabel}"
            card.setOnTouchListener(
                SwipeDismissTouchListener(
                    card,
                    canDismiss = item.clearable,
                    onClick = { open(item) },
                    onDismiss = { clear(item) }
                )
            )
            if (index > 0) {
                (card.layoutParams as LinearLayout.LayoutParams).topMargin = dp(8f)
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
                moreText.text = if (priority.size > maxCards) "$hidden more" else "$hidden more from other apps"
                moreChevron.rotation = 0f
                moreRow.visibility = View.VISIBLE
            }
            else -> moreRow.visibility = View.GONE
        }

        if (shown.isEmpty()) {
            emptyView.text = if (demo || DockState.listenerConnected) {
                "Nothing needs your attention"
            } else {
                "Notification access is off. Open Dockby to turn it on."
            }
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
        }
    }

    private fun clear(item: DockItem) {
        if (demo) {
            DemoData.remove(item.key)
        } else {
            // Drop it from the list straight away; the listener confirms a moment later.
            DockState.items = DockState.items.filter { it.key != item.key }
            DockState.cancelNotification?.invoke(item.key)
        }
        renderCards()
    }

    private fun open(item: DockItem) {
        val pending = item.contentIntent ?: return
        DockState.dismissed = true
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            waitingForUnlock = true
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    waitingForUnlock = false
                    send(pending)
                }

                override fun onDismissCancelled() {
                    waitingForUnlock = false
                    DockState.dismissed = false
                }

                override fun onDismissError() {
                    waitingForUnlock = false
                    DockState.dismissed = false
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
        const val EXTRA_DEMO = "demo"
        const val EXTRA_ORIENT = "orient"
        private const val MAX_EVENTS = 3
        private const val AUTO_LOCK_MS = 10_000L

        /** Leaving the display sooner than this after opening is part of the phone waking up. */
        private const val SETTLE_MS = 2000L

        /** How long a screen hidden while opening may stay hidden before it is closed. */
        private const val LINGER_MS = 4000L
        private val SHIFTS = arrayOf(
            floatArrayOf(0f, 0f),
            floatArrayOf(3f, 2f),
            floatArrayOf(-2f, 3f),
            floatArrayOf(-3f, -2f),
            floatArrayOf(2f, -3f)
        )
    }
}
