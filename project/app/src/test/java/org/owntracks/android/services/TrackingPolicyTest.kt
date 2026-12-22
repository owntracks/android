package org.owntracks.android.services

import org.junit.Assert.assertEquals
import org.junit.Test
import org.owntracks.android.location.LocatorPriority.BalancedPowerAccuracy
import org.owntracks.android.location.LocatorPriority.HighAccuracy
import org.owntracks.android.location.LocatorPriority.LowPower
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.services.TrackingDecision.Heartbeat
import org.owntracks.android.services.TrackingDecision.Sleep
import org.owntracks.android.services.TrackingDecision.Track
import org.owntracks.android.services.TrackingPolicy.BatteryBand

class TrackingPolicyTest {
  private fun decide(
      mode: MonitoringMode = MonitoringMode.Auto,
      activity: MotionActivity = MotionActivity.WALKING,
      battery: Int? = 80,
      charging: Boolean = false,
      still: Long = 0,
      sinceHeartbeat: Long = 0,
      knobs: LocatorKnobs = LocatorKnobs(),
  ) =
      TrackingPolicy.decide(
          TrackingInputs(mode, activity, battery, charging, still, sinceHeartbeat, knobs),
      )

  private fun interval(activity: MotionActivity, battery: Int, charging: Boolean = false) =
      (decide(activity = activity, battery = battery, charging = charging) as Track).intervalSeconds

  // Auto: full rate

  @Test
  fun `driving on a full battery is high accuracy every 10 s, 5 s when charging`() {
    assertEquals(
        Track(HighAccuracy, 10, 10f, MonitoringMode.Auto),
        decide(activity = MotionActivity.VEHICLE),
    )
    assertEquals(5L, interval(MotionActivity.VEHICLE, 30, charging = true))
  }

  @Test
  fun `cycling and running are high accuracy every 15 s`() {
    listOf(MotionActivity.CYCLING, MotionActivity.RUNNING).forEach {
      assertEquals(Track(HighAccuracy, 15, 10f, MonitoringMode.Auto), decide(activity = it))
    }
  }

  @Test
  fun `walking is balanced every 30 s and 25 m`() {
    assertEquals(Track(BalancedPowerAccuracy, 30, 25f, MonitoringMode.Auto), decide())
  }

  @Test
  fun `just woken with activity unknown measures with GPS`() {
    listOf(MotionActivity.STILL, MotionActivity.UNKNOWN).forEach {
      assertEquals(Track(HighAccuracy, 15, 10f, MonitoringMode.Auto), decide(activity = it))
    }
  }

  // Auto: battery bands

  @Test
  fun `battery band thresholds`() {
    assertEquals(BatteryBand.FULL, TrackingPolicy.batteryBand(51, false))
    assertEquals(BatteryBand.REDUCED, TrackingPolicy.batteryBand(50, false))
    assertEquals(BatteryBand.REDUCED, TrackingPolicy.batteryBand(20, false))
    assertEquals(BatteryBand.LOW, TrackingPolicy.batteryBand(19, false))
    assertEquals(BatteryBand.FULL, TrackingPolicy.batteryBand(null, false))
  }

  @Test
  fun `charging overrides every battery band`() {
    listOf(5, 19, 20, 50).forEach {
      assertEquals(BatteryBand.FULL, TrackingPolicy.batteryBand(it, true))
    }
    assertEquals(
        Track(HighAccuracy, 5, 10f, MonitoringMode.Auto),
        decide(activity = MotionActivity.VEHICLE, battery = 3, charging = true),
    )
  }

  @Test
  fun `20 to 50 percent doubles the intervals`() {
    assertEquals(20L, interval(MotionActivity.VEHICLE, 50))
    assertEquals(30L, interval(MotionActivity.CYCLING, 35))
    assertEquals(60L, interval(MotionActivity.WALKING, 20))
    assertEquals(30L, interval(MotionActivity.STILL, 20))
  }

  @Test
  fun `below 20 percent is sparse but accurate`() {
    assertEquals(60L, interval(MotionActivity.VEHICLE, 19))
    assertEquals(90L, interval(MotionActivity.RUNNING, 10))
    assertEquals(Track(HighAccuracy, 120, 25f, MonitoringMode.Auto), decide(battery = 19))
    assertEquals(60L, interval(MotionActivity.UNKNOWN, 1))
  }

  // Auto: sleep and heartbeat

  @Test
  fun `sleeps only after five full minutes still`() {
    assertEquals(MonitoringMode.Auto, decide(still = 299).reportedMode)
    assertEquals(Sleep(MonitoringMode.SignificantChanges), decide(still = 300))
  }

  @Test
  fun `asleep regardless of activity or battery`() {
    MotionActivity.entries.forEach {
      assertEquals(
          Sleep(MonitoringMode.SignificantChanges),
          decide(activity = it, battery = 100, charging = true, still = 3000),
      )
    }
  }

  @Test
  fun `heartbeat once an hour while asleep`() {
    assertEquals(
        Sleep(MonitoringMode.SignificantChanges),
        decide(still = 4000, sinceHeartbeat = 3599),
    )
    assertEquals(Heartbeat, decide(still = 4000, sinceHeartbeat = 3600))
  }

  @Test
  fun `no heartbeat while awake`() {
    assert(decide(still = 10, sinceHeartbeat = 10_000) is Track)
  }

  @Test
  fun `heartbeat reports significant on the wire`() {
    assertEquals(MonitoringMode.SignificantChanges, Heartbeat.reportedMode)
  }

  // Battery saver

  @Test
  fun `significant changes is the old significant mode`() {
    assertEquals(
        Track(BalancedPowerAccuracy, 60, 500f, MonitoringMode.SignificantChanges),
        decide(mode = MonitoringMode.SignificantChanges, activity = MotionActivity.VEHICLE),
    )
    assertEquals(
        HighAccuracy,
        (decide(
                mode = MonitoringMode.SignificantChanges,
                knobs = LocatorKnobs(significantUsesGnss = true),
            ) as Track)
            .priority,
    )
    assertEquals(
        LowPower,
        (decide(
                mode = MonitoringMode.SignificantChanges,
                knobs = LocatorKnobs(priority = LowPower, significantUsesGnss = true),
            ) as Track)
            .priority,
    )
  }

  @Test
  fun `every 15 minutes is a balanced request reported as significant`() {
    assertEquals(
        Track(BalancedPowerAccuracy, 900, 0f, MonitoringMode.SignificantChanges),
        decide(mode = MonitoringMode.Every15Minutes, still = 100_000),
    )
  }

  @Test
  fun `paused makes no location requests and reports quiet`() {
    assertEquals(Sleep(MonitoringMode.Paused), decide(mode = MonitoringMode.Paused))
    assertEquals(-1, decide(mode = MonitoringMode.Paused).reportedMode.value)
  }

  @Test
  fun `battery saver ignores the battery and the still timer`() {
    val a = decide(mode = MonitoringMode.SignificantChanges, battery = 5, still = 0)
    val b = decide(mode = MonitoringMode.SignificantChanges, battery = 90, still = 100_000)
    assertEquals(a, b)
  }

  // Manual

  @Test
  fun `manual uses the move knobs while moving and the significant knobs otherwise`() {
    val knobs =
        LocatorKnobs(
            intervalSeconds = 120,
            displacementMeters = 50,
            priority = null,
            moveModeIntervalSeconds = 7,
        )
    assertEquals(
        Track(HighAccuracy, 7, null, MonitoringMode.Auto),
        decide(mode = MonitoringMode.Manual, activity = MotionActivity.VEHICLE, knobs = knobs),
    )
    assertEquals(
        Track(BalancedPowerAccuracy, 120, 50f, MonitoringMode.SignificantChanges),
        decide(mode = MonitoringMode.Manual, activity = MotionActivity.STILL, knobs = knobs),
    )
  }

  @Test
  fun `manual priority knob wins and manual never sleeps`() {
    val decision =
        decide(
            mode = MonitoringMode.Manual,
            activity = MotionActivity.WALKING,
            battery = 2,
            still = 100_000,
            knobs = LocatorKnobs(priority = LowPower),
        )
    assertEquals(LowPower, (decision as Track).priority)
  }

  // Wire compatibility

  @Test
  fun `every decision reports a value stock OwnTracks understands`() {
    MonitoringMode.entries.forEach { mode ->
      MotionActivity.entries.forEach { activity ->
        listOf(0L, 10_000L).forEach { still ->
          val m =
              decide(mode = mode, activity = activity, still = still, sinceHeartbeat = still)
                  .reportedMode
                  .value
          assert(m in -1..2) { "$mode $activity $still -> $m" }
        }
      }
    }
  }

  @Test
  fun `auto reports move while moving and significant while asleep`() {
    assertEquals(2, decide(still = 0).reportedMode.value)
    assertEquals(1, decide(still = 1000).reportedMode.value)
  }

  // SOS override

  @Test
  fun `an SOS overrides every mode, Paused included, with high accuracy every 10 s`() {
    MonitoringMode.entries.forEach { mode ->
      listOf(MotionActivity.STILL, MotionActivity.VEHICLE).forEach { activity ->
        assertEquals(
            "$mode / $activity",
            Track(HighAccuracy, TrackingPolicy.SOS_INTERVAL_SECONDS, 0f, MonitoringMode.Auto),
            TrackingPolicy.decide(
                TrackingInputs(
                    mode,
                    activity,
                    batteryPercent = 5,
                    charging = false,
                    secondsStill = 60 * 60,
                    secondsSinceHeartbeat = 2 * 60 * 60,
                    knobs = LocatorKnobs(intervalSeconds = 900, priority = LowPower),
                    sos = true,
                ),
            ),
        )
      }
    }
    assertEquals(10L, TrackingPolicy.SOS_INTERVAL_SECONDS)
  }

  @Test
  fun `without an SOS Paused still sleeps`() {
    assertEquals(Sleep(MonitoringMode.Paused), decide(mode = MonitoringMode.Paused))
  }
}
