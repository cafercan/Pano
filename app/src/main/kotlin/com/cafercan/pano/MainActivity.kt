package com.cafercan.pano

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.abs
import java.time.Instant

class MainActivity : Activity(), SensorEventListener {
    private lateinit var view: PanoView
    private lateinit var repo: Repo
    private lateinit var details: DetailView
    private lateinit var weatherView: WeatherView
    private lateinit var gestures: GestureDetector
    private val backHome = Runnable { setPage(0) }
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("pano", Context.MODE_PRIVATE) }

    private val detector = QuakeDetector()
    private var sensors: SensorManager? = null
    private var lastSensorMs = 0L
    private var lastLog = 0L

    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var savedAlarmVolume = -1

    private val minuteTick = object : Runnable {
        override fun run() {
            repo.tick { s ->
                view.state = s; details.state = s; weatherView.state = s
                pages.forEach { it.invalidate() }
            }
            applyBrightness()
            pages.forEach { it.invalidate() }
            // Next run just after the next minute starts, so the clock flips on time.
            val now = System.currentTimeMillis()
            handler.postDelayed(this, MINUTE - now % MINUTE + 300)
        }
    }

    private val stopAlarm = Runnable { silence() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        repo = Repo(this)
        view = PanoView(this)
        view.quakeEnabled = prefs.getBoolean(KEY_QUAKE, true)
        view.soundOn = prefs.getBoolean(KEY_SOUND, true)
        details = DetailView(this).apply { visibility = View.GONE }
        weatherView = WeatherView(this).apply { visibility = View.GONE }
        setContentView(FrameLayout(this).apply {
            addView(view, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            addView(details, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            addView(weatherView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        })
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dy = e2.y - (e1?.y ?: e2.y)
                val dx = e2.x - (e1?.x ?: e2.x)
                if (abs(dy) < abs(dx) || abs(dy) < view.height * 0.15f) return false
                if (view.alarm == null) setPage(if (dy < 0) page + 1 else page - 1)
                return true
            }
        })
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        handler.removeCallbacks(minuteTick)
        handler.post(minuteTick)
        if (view.quakeEnabled) startSensor()
        // Sticky broadcast: delivers the current level at once, then every change.
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(minuteTick)
        handler.removeCallbacks(backHome)
        stopSensor()
        unregisterReceiver(batteryReceiver)
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val pct = if (level < 0 || scale <= 0) -1 else level * 100 / scale
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (pct != view.battery || plugged != view.charging) {
                view.battery = pct; view.charging = plugged
                view.invalidate()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** As the home app, Back has nowhere to go. */
    @Deprecated("Activity API")
    override fun onBackPressed() {}

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            detector.touched(lastSensorMs)
            if (view.alarm != null) {
                silence(); return true
            }
            if (page == 0 && view.gearRect.contains(ev.x, ev.y)) {
                showSettings(); return true
            }
            if (page > 0) {
                handler.removeCallbacks(backHome)
                handler.postDelayed(backHome, DETAILS_MS)
            }
        }
        gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    // --- Pages: dashboard, traffic details, hourly weather (swipe up / down; home after a minute) ---

    private val pages: List<View> by lazy { listOf(view, details, weatherView) }
    private var page = 0

    private fun setPage(target: Int, animate: Boolean = true) {
        val to = target.coerceIn(0, pages.size - 1)
        handler.removeCallbacks(backHome)
        if (to > 0) handler.postDelayed(backHome, DETAILS_MS)
        if (to == page) return
        val height = view.height.toFloat()
        if (to > page) {
            for (k in page + 1..to) pages[k].run {
                animate().cancel()
                visibility = View.VISIBLE
                if (animate && k == to) { translationY = height; animate().translationY(0f).setDuration(250).start() }
                else translationY = 0f
            }
        } else {
            for (k in to + 1..page) pages[k].run {
                animate().cancel()
                if (animate && k == page) animate().translationY(height).setDuration(250)
                    .withEndAction { visibility = View.GONE }.start()
                else visibility = View.GONE
            }
        }
        page = to
    }

    // --- Shaking detector ---

    private fun startSensor() {
        val s = sensors ?: return
        val acc = s.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        s.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopSensor() {
        sensors?.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val t = e.timestamp / 1_000_000
        lastSensorMs = t
        val before = detector.state
        val event = detector.add(t, e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
        if (t - lastLog > 10_000) {
            lastLog = t
            Log.i(Repo.TAG, "quake ${detector.state} sta=${"%.3f".format(detector.sta)}")
        }
        if (event != null) {
            val wall = System.currentTimeMillis()
            raise(QuakeEvent(wall, event.peakGal))
        } else if (detector.state != before) {
            view.quakeState = detector.state
            view.invalidate()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun raise(e: QuakeEvent) {
        Log.w(Repo.TAG, "shaking detected at ${Instant.ofEpochMilli(e.at)}, peak ${e.peakGal} gal")
        setPage(0, animate = false)
        view.alarm = e
        view.quakeState = QuakeState.ALARM
        view.invalidate()
        repo.recordQuake(e) { s -> view.state = s }
        // Full brightness so it is seen at night too.
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        if (view.soundOn) startSound()
        handler.postDelayed(stopAlarm, ALARM_MS)
    }

    private fun silence() {
        handler.removeCallbacks(stopAlarm)
        stopSound()
        view.alarm = null
        detector.alarmOver(lastSensorMs)
        view.quakeState = detector.state
        applyBrightness()
        view.invalidate()
    }

    private fun startSound() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        try {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@MainActivity, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (ex: Exception) {
            Log.w(Repo.TAG, "alarm sound failed, using a tone: $ex")
            player = null
            tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).apply {
                startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, ALARM_MS.toInt())
            }
        }
    }

    private fun stopSound() {
        player?.run { try { stop() } catch (_: Exception) {}; release() }
        player = null
        tone?.run { stopTone(); release() }
        tone = null
        if (savedAlarmVolume >= 0) {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0)
            savedAlarmVolume = -1
        }
    }

    // --- Settings ---

    private fun showSettings() {
        val labels = arrayOf("Sarsıntı algılama", "Alarm sesi")
        val checked = booleanArrayOf(view.quakeEnabled, view.soundOn)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Ayarlar")
            .setMultiChoiceItems(labels, checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("Tamam") { _, _ ->
                view.quakeEnabled = checked[0]
                view.soundOn = checked[1]
                prefs.edit().putBoolean(KEY_QUAKE, checked[0]).putBoolean(KEY_SOUND, checked[1]).apply()
                stopSensor()
                if (checked[0]) startSensor()
                view.invalidate()
            }
            .setNegativeButton("Vazgeç", null)
            .setOnDismissListener { hideSystemBars() }
            .show()
    }

    // --- Screen ---

    /** 10–40 % by the sun's position (east-facing room), see brightnessAt. */
    private fun applyBrightness() {
        if (view.alarm != null) return
        val now = System.currentTimeMillis()
        val sun = sunTimes(Instant.ofEpochMilli(now).atZone(IST).toLocalDate())
        window.attributes = window.attributes.apply {
            screenBrightness = sun?.let { brightnessAt(now, it) } ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    companion object {
        const val KEY_QUAKE = "quake"
        const val KEY_SOUND = "sound"
        const val ALARM_MS = 60_000L
        const val DETAILS_MS = 60_000L
    }
}
