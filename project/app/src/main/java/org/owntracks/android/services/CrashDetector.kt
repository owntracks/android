package org.owntracks.android.services

enum class ImpactKind(val sosReason: SosReason) {
  CRASH(SosReason.CRASH),
  FALL(SosReason.FALL),
}

/**
 * Crash and fall detection from the accelerometer magnitude, GPS speed and the step detector. Pure
 * logic; all times are elapsedRealtime millis, as sensor events and fixes both carry.
 *
 * An impact (a peak over the threshold for the current activity) starts a candidate. After a short
 * settle period the phone must then lie still for [STILL_MS]: no steps, no fix at moving speed, and
 * a small acceleration variance. Anything else (a dropped phone picked up again, a pothole, the car
 * driving on) cancels it. A detected event is reported once, then nothing for [REARM_MS].
 *
 * A fall also needs the phone to end up turned (by [FALL_MIN_TURN_DEG]) from how it was carried
 * just before the impact: a runner who stamps to a stop and stands still keeps the phone upright in
 * the pocket, someone lying on the ground doesn't. Crashes skip this (a phone in a car mount stays put).
 */
class CrashDetector {
  private var lastFastFixAt: Long? = null
  private var impactAt: Long? = null
  private var impactKind: ImpactKind? = null
  private var cooldownUntil = Long.MIN_VALUE

  // Welford's running variance over the still window
  private var stillSamples = 0
  private var stillMean = 0.0
  private var stillM2 = 0.0

  // Orientation: gravity direction low-passed before the impact, and summed over the still window
  private val carried = FloatArray(3)
  private val beforeImpact = FloatArray(3)
  private val stillSum = FloatArray(3)

  /** Falls need the phone to turn over; off in the crash test, where it's held flat and lands flat */
  @Volatile var requireTurnForFalls = true

  /**
   * Falls at home: also arm for walking, standing and sitting. A phone tossed onto a sofa or dropped
   * falls freely (about 0 g) just before it lands; a person falling with the phone on them doesn't,
   * so an impact right after free fall is ignored here.
   */
  @Volatile var homeFalls = false

  // Free fall: the latest stretch of near-0 g readings
  private var freeFallStart: Long? = null
  private var lastFreeFallMs = 0L
  private var lastFreeFallEnd = Long.MIN_VALUE

  /** Explains each decision (crash test in debug builds) */
  @Volatile var explain: ((String) -> Unit)? = null

  /** An impact is being evaluated; keep the sensor registered until this is false */
  val pending: Boolean
    @Synchronized get() = impactAt != null

  @Synchronized
  fun onSpeed(t: Long, kmh: Float) {
    if (kmh >= CRASH_MIN_SPEED_KMH) lastFastFixAt = t
    val at = impactAt ?: return
    // A fix taken around the impact still reports the speed before it
    if (t > at + SETTLE_MS && kmh > STOPPED_MAX_KMH) {
      explain?.invoke("Cancelled: moving at ${kmh.toInt()} km/h after the impact")
      cancel()
    }
  }

  @Synchronized
  fun onStep(t: Long) {
    val at = impactAt ?: return
    if (t > at + SETTLE_MS) {
      explain?.invoke("Cancelled: steps after the impact")
      cancel()
    }
  }

  /**
   * @param x acceleration along the phone's axes, in g
   * @return the detected event, once, when the still window after an impact completes
   */
  @Synchronized
  fun onAccel(t: Long, x: Float, y: Float, z: Float, activity: MotionActivity): ImpactKind? {
    val g = kotlin.math.sqrt(x * x + y * y + z * z)
    if (g < FREE_FALL_MAX_G) {
      if (freeFallStart == null) freeFallStart = t
    } else freeFallStart?.let {
      lastFreeFallMs = t - it
      lastFreeFallEnd = t
      freeFallStart = null
    }
    val at = impactAt
    if (at == null) {
      if (t >= cooldownUntil) {
        impactKindFor(t, g, activity)?.let {
          explain?.invoke("Impact of %.1f g. Now leave the phone still for 12 seconds.".format(g))
          carried.copyInto(beforeImpact) // before this sample: the peak itself points anywhere
          startImpact(t, it)
          return null
        }
      }
      carried[0] += (x - carried[0]) * CARRIED_ALPHA
      carried[1] += (y - carried[1]) * CARRIED_ALPHA
      carried[2] += (z - carried[2]) * CARRIED_ALPHA
      return null
    }
    val kind = impactKind!!
    // A tumble, a car rolling, a second hit: the impact goes on and the still window restarts
    if (g >= kind.peakG) {
      startImpact(t, kind)
      return null
    }
    if (t <= at + SETTLE_MS) return null
    stillSamples++
    val delta = g - stillMean
    stillMean += delta / stillSamples
    stillM2 += delta * (g - stillMean)
    stillSum[0] += x
    stillSum[1] += y
    stillSum[2] += z
    if (t < at + SETTLE_MS + STILL_MS) return null
    val variance = stillM2 / stillSamples
    cancel()
    if (stillSamples < MIN_STILL_SAMPLES) {
      explain?.invoke("Not detected: too few sensor readings to judge stillness")
      return null
    }
    if (variance > STILL_MAX_VARIANCE_G2) {
      explain?.invoke("Not detected: the phone wasn't still after the impact")
      return null
    }
    if (kind == ImpactKind.FALL && requireTurnForFalls && !turned(beforeImpact, stillSum)) {
      explain?.invoke("Not detected: the phone didn't turn over")
      return null
    }
    cooldownUntil = t + REARM_MS
    return kind
  }

  /** Allows a new detection straight away (crash test in debug builds) */
  @Synchronized
  fun rearmNow() {
    cooldownUntil = Long.MIN_VALUE
  }

  /** Drops a pending impact, e.g. when the sensor is unregistered */
  @Synchronized fun reset() = cancel()

  private fun impactKindFor(t: Long, g: Float, activity: MotionActivity): ImpactKind? =
      when (activity) {
        MotionActivity.VEHICLE ->
            ImpactKind.CRASH.takeIf {
              g >= it.peakG && lastFastFixAt?.let { fast -> t - fast <= PRE_IMPACT_SPEED_MS } == true
            }
        MotionActivity.CYCLING,
        MotionActivity.RUNNING -> ImpactKind.FALL.takeIf { g >= it.peakG }
        else ->
            ImpactKind.FALL.takeIf { homeFalls && g >= it.peakG }
                ?.takeIf {
                  val dropped = lastFreeFallMs >= DROPPED_FREE_FALL_MS && t - lastFreeFallEnd <= DROP_TO_IMPACT_MS
                  if (dropped) explain?.invoke("Ignored: the phone was dropped or thrown (it fell freely first)")
                  !dropped
                }
      }

  private fun startImpact(t: Long, kind: ImpactKind) {
    impactAt = t
    impactKind = kind
    stillSamples = 0
    stillMean = 0.0
    stillM2 = 0.0
    stillSum.fill(0f)
  }

  /** Angle between the two directions is at least [FALL_MIN_TURN_DEG]; unknown before counts as turned */
  private fun turned(a: FloatArray, b: FloatArray): Boolean {
    val la = kotlin.math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
    val lb = kotlin.math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
    if (la < 0.5f || lb == 0f) return true // no history yet (sensor just registered): don't suppress
    val cos = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (la * lb)
    return cos <= kotlin.math.cos(Math.toRadians(FALL_MIN_TURN_DEG)).toFloat()
  }

  private fun cancel() {
    impactAt = null
    impactKind = null
  }

  private val ImpactKind.peakG
    get() =
        when (this) {
          ImpactKind.CRASH -> CRASH_PEAK_G
          ImpactKind.FALL -> FALL_PEAK_G
        }

  companion object {
    const val CRASH_PEAK_G = 4f
    const val FALL_PEAK_G = 3f
    const val CRASH_MIN_SPEED_KMH = 30f

    /** How far back a fix at crash speed may be. Vehicle fixes come every 10 s in Auto. */
    const val PRE_IMPACT_SPEED_MS = 12_000L

    /** Time for the phone to come to rest after the impact; steps and fixes are ignored */
    const val SETTLE_MS = 2_000L
    const val STILL_MS = 10_000L
    const val STOPPED_MAX_KMH = 5f

    /** (0.15 g)²: a phone in the pocket of someone lying still, or in a stopped car */
    const val STILL_MAX_VARIANCE_G2 = 0.0225
    /** Too few samples to judge stillness (sensor batched or paused) means no trigger */
    const val MIN_STILL_SAMPLES = 20
    const val REARM_MS = 2 * 60_000L

    /** Below this the phone is falling freely */
    const val FREE_FALL_MAX_G = 0.35f
    /** A drop from about 20 cm or more; a person falling with the phone never reads ~0 g this long */
    const val DROPPED_FREE_FALL_MS = 180L
    /** The free fall must end right before the impact to count as a drop */
    const val DROP_TO_IMPACT_MS = 300L

    /** Lying down after a fall turns the phone ~90° from how it was carried; standing keeps it */
    const val FALL_MIN_TURN_DEG = 35.0
    /** Low-pass for how the phone is carried: about a second at 50 Hz, smoothing out strides */
    const val CARRIED_ALPHA = 0.04f
  }
}
