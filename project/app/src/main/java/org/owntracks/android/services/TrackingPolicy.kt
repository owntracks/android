package org.owntracks.android.services

import org.owntracks.android.location.LocatorPriority
import org.owntracks.android.preferences.types.MonitoringMode

/** The user's locator preferences, used as-is by Manual and Battery saver / Significant changes. */
data class LocatorKnobs(
    val intervalSeconds: Int = 60,
    val displacementMeters: Int = 500,
    val priority: LocatorPriority? = null,
    val moveModeIntervalSeconds: Int = 10,
    val significantUsesGnss: Boolean = false,
)

data class TrackingInputs(
    val mode: MonitoringMode,
    val activity: MotionActivity,
    /** null when unknown; treated as plenty */
    val batteryPercent: Int?,
    val charging: Boolean,
    /** Seconds since the last step burst, wake event or fix at walking pace */
    val secondsStill: Long,
    val secondsSinceHeartbeat: Long,
    val knobs: LocatorKnobs = LocatorKnobs(),
    /** An SOS is active: overrides every mode, Paused included */
    val sos: Boolean = false,
)

sealed interface TrackingDecision {
  /** Value for the `m` field, always one stock OwnTracks clients understand */
  val reportedMode: MonitoringMode

  /** No location requests at all */
  data class Sleep(override val reportedMode: MonitoringMode) : TrackingDecision

  /** Asleep, but take one precise fix now and publish it */
  data object Heartbeat : TrackingDecision {
    override val reportedMode = MonitoringMode.SignificantChanges
  }

  data class Track(
      val priority: LocatorPriority,
      val intervalSeconds: Long,
      /** null lets the provider use its default */
      val displacementMeters: Float?,
      override val reportedMode: MonitoringMode,
  ) : TrackingDecision
}

/**
 * Pure mapping from the device's situation to what location requests to make. Every tunable number
 * is a named constant below.
 */
object TrackingPolicy {
  const val FULL_RATE_ABOVE_PERCENT = 50
  const val LOW_BELOW_PERCENT = 20

  const val SLEEP_AFTER_STILL_SECONDS = 5 * 60L
  const val HEARTBEAT_INTERVAL_SECONDS = 60 * 60L

  // Auto intervals at full rate; the reduced band multiplies them, the low band has its own.
  const val VEHICLE_INTERVAL_SECONDS = 10L
  const val VEHICLE_CHARGING_INTERVAL_SECONDS = 5L
  const val FAST_INTERVAL_SECONDS = 15L // cycling, running
  const val WALKING_INTERVAL_SECONDS = 30L
  const val MEASURING_INTERVAL_SECONDS = 15L // just woken, activity not known yet
  const val REDUCED_BAND_MULTIPLIER = 2L
  const val LOW_VEHICLE_INTERVAL_SECONDS = 60L
  const val LOW_FAST_INTERVAL_SECONDS = 90L
  const val LOW_WALKING_INTERVAL_SECONDS = 120L
  const val LOW_MEASURING_INTERVAL_SECONDS = 60L

  const val HIGH_ACCURACY_DISPLACEMENT_METERS = 10f
  const val WALKING_DISPLACEMENT_METERS = 25f

  const val EVERY_15_MINUTES_INTERVAL_SECONDS = 15 * 60L

  const val SOS_INTERVAL_SECONDS = 10L

  enum class BatteryBand {
    FULL,
    REDUCED,
    LOW,
  }

  // shortcut: no hysteresis between bands; level only falls while unplugged so it can't flap,
  // add a margin if plug/unplug near a threshold proves noisy.
  fun batteryBand(percent: Int?, charging: Boolean): BatteryBand =
      when {
        charging || percent == null || percent > FULL_RATE_ABOVE_PERCENT -> BatteryBand.FULL
        percent >= LOW_BELOW_PERCENT -> BatteryBand.REDUCED
        else -> BatteryBand.LOW
      }

  fun decide(inputs: TrackingInputs): TrackingDecision =
      if (inputs.sos) {
        // No displacement filter: someone lying still still needs to be seen every 10 s
        TrackingDecision.Track(
            LocatorPriority.HighAccuracy,
            SOS_INTERVAL_SECONDS,
            0f,
            MonitoringMode.Auto,
        )
      } else {
        decideForMode(inputs)
      }

  private fun decideForMode(inputs: TrackingInputs): TrackingDecision =
      when (inputs.mode) {
        MonitoringMode.Auto -> auto(inputs)
        MonitoringMode.Paused -> TrackingDecision.Sleep(MonitoringMode.Paused)
        MonitoringMode.SignificantChanges -> significant(inputs.knobs)
        MonitoringMode.Every15Minutes ->
            TrackingDecision.Track(
                LocatorPriority.BalancedPowerAccuracy,
                EVERY_15_MINUTES_INTERVAL_SECONDS,
                0f,
                MonitoringMode.SignificantChanges,
            )
        // The OwnTracks knobs as they always worked: Move rules while moving, Significant otherwise
        MonitoringMode.Manual ->
            if (inputs.activity.isMoving) {
              TrackingDecision.Track(
                  inputs.knobs.priority ?: LocatorPriority.HighAccuracy,
                  inputs.knobs.moveModeIntervalSeconds.toLong(),
                  null,
                  MonitoringMode.Auto,
              )
            } else {
              significant(inputs.knobs)
            }
      }

  private fun significant(knobs: LocatorKnobs) =
      TrackingDecision.Track(
          knobs.priority
              ?: if (knobs.significantUsesGnss) LocatorPriority.HighAccuracy
              else LocatorPriority.BalancedPowerAccuracy,
          knobs.intervalSeconds.toLong(),
          knobs.displacementMeters.toFloat(),
          MonitoringMode.SignificantChanges,
      )

  private fun auto(inputs: TrackingInputs): TrackingDecision {
    if (inputs.secondsStill >= SLEEP_AFTER_STILL_SECONDS) {
      return if (inputs.secondsSinceHeartbeat >= HEARTBEAT_INTERVAL_SECONDS) {
        TrackingDecision.Heartbeat
      } else {
        TrackingDecision.Sleep(MonitoringMode.SignificantChanges)
      }
    }
    val band = batteryBand(inputs.batteryPercent, inputs.charging)
    fun interval(full: Long, low: Long) =
        when (band) {
          BatteryBand.FULL -> full
          BatteryBand.REDUCED -> full * REDUCED_BAND_MULTIPLIER
          BatteryBand.LOW -> low
        }
    val high = LocatorPriority.HighAccuracy
    return when (inputs.activity) {
      MotionActivity.VEHICLE ->
          track(
              high,
              interval(
                  if (inputs.charging) VEHICLE_CHARGING_INTERVAL_SECONDS
                  else VEHICLE_INTERVAL_SECONDS,
                  LOW_VEHICLE_INTERVAL_SECONDS,
              ),
              HIGH_ACCURACY_DISPLACEMENT_METERS,
          )
      MotionActivity.CYCLING,
      MotionActivity.RUNNING ->
          track(
              high,
              interval(FAST_INTERVAL_SECONDS, LOW_FAST_INTERVAL_SECONDS),
              HIGH_ACCURACY_DISPLACEMENT_METERS,
          )
      // Sparse fixes on low battery are still taken with GPS so each one is worth having
      MotionActivity.WALKING ->
          track(
              if (band == BatteryBand.LOW) high else LocatorPriority.BalancedPowerAccuracy,
              interval(WALKING_INTERVAL_SECONDS, LOW_WALKING_INTERVAL_SECONDS),
              WALKING_DISPLACEMENT_METERS,
          )
      // Just woken: GPS speed is what tells a passenger in a car from someone shifting in a chair
      MotionActivity.STILL,
      MotionActivity.UNKNOWN ->
          track(
              high,
              interval(MEASURING_INTERVAL_SECONDS, LOW_MEASURING_INTERVAL_SECONDS),
              HIGH_ACCURACY_DISPLACEMENT_METERS,
          )
    }
  }

  private fun track(priority: LocatorPriority, intervalSeconds: Long, displacement: Float) =
      TrackingDecision.Track(priority, intervalSeconds, displacement, MonitoringMode.Auto)

  private val MotionActivity.isMoving
    get() = this != MotionActivity.STILL && this != MotionActivity.UNKNOWN
}
