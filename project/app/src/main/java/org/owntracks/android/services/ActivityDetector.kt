package org.owntracks.android.services

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

enum class MotionActivity(val value: String) {
  STILL("still"),
  WALKING("walking"),
  RUNNING("running"),
  CYCLING("cycling"),
  VEHICLE("vehicle"),
  UNKNOWN("unknown"),
}

/**
 * Google-free walking/vehicle classifier: GPS speed plus (optionally) the hardware step detector.
 * Pure logic so it can be unit tested; all times are elapsedRealtime millis.
 */
class ActivityClassifier {
  var current = MotionActivity.UNKNOWN
    private set

  @Volatile var stepSensorActive = false
  private val steps = ArrayDeque<Long>()
  private var fastFixes = 0
  private var slowSince: Long? = null
  private var lastFix = Long.MIN_VALUE

  /** Last evidence of movement: a step burst, a usable fix not classified still, or [markMoving] */
  @Volatile
  var lastMovement = 0L
    private set

  /** @return true when this step starts a burst after a quiet spell, i.e. the user set off */
  @Synchronized
  fun onStep(t: Long): Boolean {
    steps.addLast(t)
    while (steps.first() < t - STEP_WINDOW_MS) steps.removeFirst()
    if (steps.size < MIN_STEPS) return false
    val setOff = t - lastMovement > STEP_WINDOW_MS
    lastMovement = maxOf(lastMovement, t)
    return setOff
  }

  @Synchronized
  fun markMoving(now: Long) {
    lastMovement = maxOf(lastMovement, now)
  }

  @Synchronized
  fun onLocation(speedKmh: Float?, accuracyM: Float, now: Long): MotionActivity {
    val previousFix = lastFix
    return classify(speedKmh, accuracyM, now).also {
      if (lastFix != previousFix && it != MotionActivity.STILL) markMoving(now)
    }
  }

  private fun classify(speedKmh: Float?, accuracyM: Float, now: Long): MotionActivity {
    // Same fix re-published (e.g. manual "report now") must not count twice towards vehicle entry
    if (now <= lastFix || speedKmh == null || accuracyM > MAX_ACCURACY_M) return current
    lastFix = now
    val stepping = stepSensorActive && steps.count { it >= now - STEP_WINDOW_MS } >= MIN_STEPS
    fastFixes = if (speedKmh >= VEHICLE_KMH && !stepping) fastFixes + 1 else 0

    if (current == MotionActivity.VEHICLE) {
      if (speedKmh >= SLOW_KMH) {
        slowSince = null
        return current
      }
      val slowFor = now - (slowSince ?: now.also { slowSince = it })
      // Hysteresis: a red light or traffic jam must not end the drive
      if (!(stepping && slowFor >= EXIT_WITH_STEPS_MS) && slowFor < EXIT_WITHOUT_STEPS_MS) {
        return current
      }
      slowSince = null
    } else if (fastFixes >= VEHICLE_FIXES) {
      current = MotionActivity.VEHICLE
      return current
    }

    current =
        when {
          stepping -> if (speedKmh >= SLOW_KMH) MotionActivity.RUNNING else MotionActivity.WALKING
          speedKmh >= SLOW_KMH -> MotionActivity.CYCLING
          stepSensorActive -> MotionActivity.STILL
          speedKmh >= STILL_KMH -> MotionActivity.WALKING // no step sensor: speed is all we have
          else -> MotionActivity.STILL
        }
    return current
  }

  companion object {
    const val VEHICLE_KMH = 25f // above sustained human speed
    const val VEHICLE_FIXES = 2
    const val SLOW_KMH = 8f
    const val STILL_KMH = 2f
    const val MAX_ACCURACY_M = 50f
    const val STEP_WINDOW_MS = 20_000L
    const val MIN_STEPS = 6
    const val EXIT_WITH_STEPS_MS = 2 * 60_000L
    const val EXIT_WITHOUT_STEPS_MS = 5 * 60_000L
  }
}

@Singleton
class ActivityDetector @Inject constructor(@param:ApplicationContext private val context: Context) :
    SensorEventListener {
  private val classifier = ActivityClassifier()
  private val sensorManager by lazy { context.getSystemService(SensorManager::class.java) }

  /** Called on the sensor thread when steps show the user setting off */
  @Volatile var onSetOff: (() -> Unit)? = null

  /** Every step, elapsedRealtime millis (crash detection: steps mean the person is up) */
  @Volatile var onStep: ((Long) -> Unit)? = null

  val activity: MotionActivity
    get() = classifier.current

  /** Wake events from other sensors (significant motion) count as movement */
  fun markMoving() = classifier.markMoving(SystemClock.elapsedRealtime())

  fun secondsStill(): Long = (SystemClock.elapsedRealtime() - classifier.lastMovement) / 1000

  fun start() {
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) !=
                PackageManager.PERMISSION_GRANTED
    ) {
      Timber.i("No ACTIVITY_RECOGNITION permission, activity detection uses speed only")
      return
    }
    stop() // start() runs on every service (re)setup; never double-register
    // shortcut: non-wake-up step detector, so steps only wake Auto while the CPU is up anyway;
    // significant motion is the real wake-up. Try the wake-up variant if walks start late.
    val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) ?: return
    // Batched delivery lets the CPU sleep; events keep their real timestamps
    classifier.stepSensorActive =
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, 5_000_000)
  }

  fun stop() {
    sensorManager?.unregisterListener(this)
    classifier.stepSensorActive = false
  }

  // Sensor timestamps share the elapsedRealtimeNanos clock with Location
  override fun onSensorChanged(event: SensorEvent) {
    val t = event.timestamp / 1_000_000
    onStep?.invoke(t)
    if (classifier.onStep(t)) onSetOff?.invoke()
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

  fun classify(location: Location): MotionActivity =
      classifier.onLocation(
          if (location.hasSpeed()) location.speed * 3.6f else null,
          if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE,
          location.elapsedRealtimeNanos / 1_000_000,
      )
}
