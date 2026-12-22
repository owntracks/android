package org.owntracks.android.services

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/** Feeds [CrashDetector] from the accelerometer, which is only registered while armed. */
@Singleton
class CrashMonitor
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val crashAlert: CrashAlert,
) : SensorEventListener {
  private val detector = CrashDetector()
  private val sensorManager by lazy { context.getSystemService(SensorManager::class.java) }
  @Volatile private var activity = MotionActivity.UNKNOWN
  private var armed = false
  private var registered = false
  private var lastArmedFor: MotionActivity? = null
  @Volatile private var testUntil = 0L
  private var tiltRegistered = false
  private var wakeLock: android.os.PowerManager.WakeLock? = null

  /**
   * Phones without a wake-up accelerometer (Pixel 7 Pro) don't deliver readings while asleep; the
   * sensor chip keeps the last minute or so. A wake-up tilt detector (fires when the phone turns
   * ~35°, as a fall does) wakes us: then fetch the buffered readings and stay awake long enough to
   * see whether the phone lies still afterwards.
   */
  private val tiltListener =
      object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
          val lock =
              wakeLock
                  ?: context
                      .getSystemService(android.os.PowerManager::class.java)
                      .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "trailkeep:fallcheck")
                      .also { wakeLock = it }
          lock.acquire(TILT_AWAKE_MS) // re-acquiring extends it
          sensorManager?.flush(this@CrashMonitor)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
      }
  private val prefs by lazy { context.getSharedPreferences("crash_detection", Context.MODE_PRIVATE) }

  /** Fall detection everywhere, not only while running, cycling or driving (default on) */
  var everywhere: Boolean
    get() = prefs.getBoolean(KEY_EVERYWHERE, true)
    set(value) {
      prefs.edit().putBoolean(KEY_EVERYWHERE, value).apply()
    }
  private val handler = Handler(Looper.getMainLooper())

  private val testing
    get() = SystemClock.elapsedRealtime() < testUntil

  /**
   * Debug builds: arm as if running for [TEST_MS], whatever the real activity, so a phone thrown onto
   * a bed goes through the real detection. The alert it raises never sends an SOS.
   */
  fun startTest() {
    handler.removeCallbacks(endTest)
    setRegistered(false) // re-registered below without batching, so messages come at once
    testUntil = SystemClock.elapsedRealtime() + TEST_MS
    strongest = 0f
    detector.rearmNow()
    detector.requireTurnForFalls = false
    detector.explain = { say(it) }
    update(lastArmedFor)
    say("Crash test on for 2 minutes. Drop the phone onto a bed or sofa from about 1 metre and leave it.")
    handler.postDelayed(endTest, TEST_MS + 100)
  }

  @Volatile private var strongest = 0f

  private val endTest = Runnable {
    detector.requireTurnForFalls = true
    detector.explain = null
    setRegistered(false)
    update(lastArmedFor)
    say("Crash test over. Strongest jolt: %.1f g (a fall needs %.0f g).".format(strongest, CrashDetector.FALL_PEAK_G))
  }

  private fun say(text: String) =
      handler.post { android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show() }

  /** @param armedFor the current activity while detection should run, null to disarm */
  @Synchronized
  fun update(armedFor: MotionActivity?) {
    lastArmedFor = armedFor
    val effective = if (testing) MotionActivity.RUNNING else armedFor
    armed = effective != null
    if (effective != null) activity = effective
    detector.homeFalls = everywhere && !testing
    // An impact being evaluated finishes even if the activity changed meanwhile
    setRegistered(armed || detector.pending)
  }

  fun onFix(location: Location) {
    if (location.hasSpeed()) {
      detector.onSpeed(location.elapsedRealtimeNanos / 1_000_000, location.speed * 3.6f)
    }
  }

  fun onStep(elapsedMs: Long) = detector.onStep(elapsedMs)

  @Synchronized
  private fun setRegistered(want: Boolean) {
    if (want == registered) return
    val sensorManager = sensorManager ?: return
    if (want) {
      // Wake-up sensor with batching: the sensor chip collects readings while the phone sleeps and
      // wakes it every BATCH_US, instead of 50 times a second. A plain sensor would lose readings
      // whenever the phone sleeps with the screen off, which is exactly when a fall happens.
      val sensor =
          sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
              ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
              ?: return
      val latency = if (testing) 0 else BATCH_US
      registered = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, latency)
      if (!sensor.isWakeUpSensor) {
        val tilt = sensorManager.getSensorList(Sensor.TYPE_ALL).firstOrNull { it.type == TYPE_TILT_DETECTOR && it.isWakeUpSensor }
        tiltRegistered = tilt != null && sensorManager.registerListener(tiltListener, tilt, SensorManager.SENSOR_DELAY_NORMAL)
        if (!tiltRegistered) Timber.w("No wake-up accelerometer or tilt sensor: falls with the screen off may be missed")
      }
      Timber.i(
          "Crash detection armed for $activity (home falls ${detector.homeFalls}), wake-up ${sensor.isWakeUpSensor}, " +
              "batch ${latency / 1000} ms, fifo ${sensor.fifoMaxEventCount}, tilt wake-up $tiltRegistered, range ${sensor.maximumRange} m/s²",
      )
    } else {
      sensorManager.unregisterListener(this)
      if (tiltRegistered) sensorManager.unregisterListener(tiltListener)
      tiltRegistered = false
      wakeLock?.takeIf { it.isHeld }?.release()
      registered = false
      detector.reset()
      Timber.i("Crash detection disarmed")
    }
  }

  // Sensor timestamps share the elapsedRealtimeNanos clock with Location
  override fun onSensorChanged(event: SensorEvent) {
    val (x, y, z) = event.values
    val k = 1 / SensorManager.STANDARD_GRAVITY
    if (testing) strongest = maxOf(strongest, kotlin.math.sqrt(x * x + y * y + z * z) * k)
    detector.onAccel(event.timestamp / 1_000_000, x * k, y * k, z * k, activity)?.let {
      crashAlert.show(it, test = testing)
      if (testing) say("Detected. The alert should be on screen now.")
    }
    if (!armed && !detector.pending) setRegistered(false)
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

  companion object {
    const val TEST_MS = 2 * 60_000L
    /** Readings are delivered in batches up to this late (µs): the alert can come up to 10 s after a fall */
    const val BATCH_US = 10_000_000
    private const val KEY_EVERYWHERE = "everywhere"
    /** android.sensor.tilt_detector: in AOSP but not in the public SDK constants */
    private const val TYPE_TILT_DETECTOR = 22
    /** Awake after a tilt: settle (2 s) + still window (10 s) + one batch (10 s) + margin */
    private const val TILT_AWAKE_MS = 25_000L
  }
}
