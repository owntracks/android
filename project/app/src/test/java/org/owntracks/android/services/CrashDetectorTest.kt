package org.owntracks.android.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.services.MotionActivity.CYCLING
import org.owntracks.android.services.MotionActivity.RUNNING
import org.owntracks.android.services.MotionActivity.VEHICLE
import org.owntracks.android.services.MotionActivity.WALKING

class CrashDetectorTest {
  private val detector = CrashDetector()
  private var t = 1_000_000L
  private val detected = mutableListOf<ImpactKind>()

  /** Which phone axis points down: Z while carried upright, X once lying on the ground */
  private var down = 2

  private fun sample(g: Float, activity: MotionActivity) {
    val v = FloatArray(3).also { it[down] = g }
    detector.onAccel(t, v[0], v[1], v[2], activity)?.let(detected::add)
    t += SAMPLE_MS
  }

  /** 50 Hz, like SENSOR_DELAY_GAME */
  private fun samples(ms: Long, activity: MotionActivity, g: (Int) -> Float) {
    repeat((ms / SAMPLE_MS).toInt()) { sample(g(it), activity) }
  }

  // Road or pedalling vibration: about 0.3 g either side of gravity, phone carried upright
  private fun moving(ms: Long, activity: MotionActivity) {
    down = 2
    samples(ms, activity) { if (it % 2 == 0) 1.3f else 0.7f }
  }

  // Breathing, an idling engine: a couple of hundredths of a g, phone turned on its side
  private fun lyingStill(ms: Long, activity: MotionActivity) {
    down = 0
    samples(ms, activity) { if (it % 2 == 0) 1.02f else 0.98f }
  }

  // Same stillness, but the phone stays the way it was carried (standing, phone in a pocket)
  private fun standingStill(ms: Long, activity: MotionActivity) {
    down = 2
    samples(ms, activity) { if (it % 2 == 0) 1.02f else 0.98f }
  }

  private fun drivingAt(kmh: Float, ms: Long = 5_000) {
    detector.onSpeed(t, kmh)
    moving(ms, VEHICLE)
  }

  @Test
  fun `a vehicle crash at speed followed by stillness is detected once`() {
    drivingAt(60f)
    sample(6f, VEHICLE)
    assertTrue(detector.pending)
    lyingStill(13_000, VEHICLE)
    assertEquals(listOf(ImpactKind.CRASH), detected)
    assertFalse(detector.pending)
    lyingStill(60_000, VEHICLE)
    assertEquals(listOf(ImpactKind.CRASH), detected)
  }

  @Test
  fun `a crash is only reported after the full still window`() {
    drivingAt(60f)
    sample(6f, VEHICLE)
    lyingStill(CrashDetector.SETTLE_MS + CrashDetector.STILL_MS - 500, VEHICLE)
    assertTrue(detected.isEmpty())
    lyingStill(1_000, VEHICLE)
    assertEquals(listOf(ImpactKind.CRASH), detected)
  }

  @Test
  fun `a vehicle impact needs crash speed in the preceding seconds`() {
    detector.onSpeed(t, 25f) // below 30 km/h
    moving(5_000, VEHICLE)
    sample(6f, VEHICLE)
    lyingStill(15_000, VEHICLE)

    detector.onSpeed(t, 60f) // fast, but too long before the impact
    moving(CrashDetector.PRE_IMPACT_SPEED_MS + 1_000, VEHICLE)
    sample(6f, VEHICLE)
    lyingStill(15_000, VEHICLE)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a vehicle impact below 4 g is not a crash`() {
    drivingAt(60f)
    sample(3.9f, VEHICLE)
    lyingStill(15_000, VEHICLE)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a fix taken around the impact still reporting the old speed does not cancel it`() {
    drivingAt(80f)
    sample(7f, VEHICLE)
    detector.onSpeed(t, 75f) // within the settle period
    lyingStill(4_000, VEHICLE)
    detector.onSpeed(t, 0.5f) // stopped
    lyingStill(10_000, VEHICLE)
    assertEquals(listOf(ImpactKind.CRASH), detected)
  }

  @Test
  fun `a phone dropped in a car that drives on is not a crash`() {
    drivingAt(60f)
    sample(5f, VEHICLE) // hits the floor
    lyingStill(4_000, VEHICLE) // lies on the floor mat
    detector.onSpeed(t, 55f) // but the car is still moving
    lyingStill(12_000, VEHICLE)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a phone dropped and picked up again is not a fall`() {
    moving(5_000, RUNNING)
    sample(4f, RUNNING) // dropped
    lyingStill(3_000, RUNNING)
    moving(10_000, RUNNING) // picked up, handled
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `steps after the impact cancel it even if the phone itself lies still`() {
    moving(5_000, RUNNING)
    sample(4f, RUNNING)
    lyingStill(3_000, RUNNING)
    detector.onStep(t)
    lyingStill(12_000, RUNNING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a step right at the impact is ignored`() {
    moving(5_000, RUNNING)
    sample(4f, RUNNING)
    detector.onStep(t)
    lyingStill(13_000, RUNNING)
    assertEquals(listOf(ImpactKind.FALL), detected)
  }

  @Test
  fun `a cycling fall at 3 g followed by lying still is detected`() {
    detector.onSpeed(t, 22f)
    moving(5_000, CYCLING)
    sample(3.2f, CYCLING)
    lyingStill(13_000, CYCLING)
    assertEquals(listOf(ImpactKind.FALL), detected)
  }

  @Test
  fun `a pothole while cycling on is not a fall`() {
    moving(5_000, CYCLING)
    sample(3.5f, CYCLING)
    moving(15_000, CYCLING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a cyclist who rides on after a bump is not a fall even if the phone is steady`() {
    sample(3.5f, CYCLING)
    lyingStill(5_000, CYCLING)
    detector.onSpeed(t, 18f)
    lyingStill(10_000, CYCLING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a tumble with several peaks is one fall`() {
    moving(5_000, CYCLING)
    sample(3.4f, CYCLING)
    moving(600, CYCLING)
    sample(5f, CYCLING)
    moving(400, CYCLING)
    sample(3.1f, CYCLING)
    lyingStill(30_000, CYCLING)
    assertEquals(listOf(ImpactKind.FALL), detected)
  }

  @Test
  fun `lying still without an impact is nothing`() {
    lyingStill(60_000, CYCLING)
    detector.onSpeed(t, 60f)
    lyingStill(60_000, VEHICLE)
    samples(30_000, RUNNING) { 2.9f } // hard strides just under the threshold
    lyingStill(30_000, RUNNING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `walking is not armed`() {
    sample(8f, WALKING)
    lyingStill(15_000, WALKING)
    assertTrue(detected.isEmpty())
    assertFalse(detector.pending)
  }

  @Test
  fun `after a detection it re-arms only once the cooldown has passed`() {
    sample(4f, CYCLING)
    lyingStill(13_000, CYCLING)
    assertEquals(1, detected.size)

    sample(4f, CYCLING) // e.g. the phone knocked while the alarm is going
    lyingStill(13_000, CYCLING)
    assertEquals(1, detected.size)

    lyingStill(CrashDetector.REARM_MS, CYCLING)
    moving(5_000, CYCLING) // back on the bike: a fall needs the phone to turn again
    sample(4f, CYCLING)
    lyingStill(13_000, CYCLING)
    assertEquals(2, detected.size)
  }

  @Test
  fun `too few samples to judge stillness is no trigger`() {
    sample(4f, CYCLING)
    t += 15_000 // sensor batched or paused
    sample(1f, CYCLING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `reset drops a pending impact`() {
    sample(4f, CYCLING)
    assertTrue(detector.pending)
    detector.reset()
    assertFalse(detector.pending)
    lyingStill(15_000, CYCLING)
    assertTrue(detected.isEmpty())
  }

  private companion object {
    const val SAMPLE_MS = 20L
  }

  @Test
  fun `a runner who stamps to a stop and stands still is not a fall`() {
    moving(10_000, RUNNING)
    sample(3.4f, RUNNING) // hard last stride
    standingStill(15_000, RUNNING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `a runner who falls and lies on the ground is a fall`() {
    moving(10_000, RUNNING)
    sample(3.4f, RUNNING)
    lyingStill(13_000, RUNNING)
    assertEquals(listOf(ImpactKind.FALL), detected)
  }

  @Test
  fun `a crash is detected even if the phone stays in its mount`() {
    drivingAt(60f)
    sample(6f, VEHICLE)
    standingStill(13_000, VEHICLE)
    assertEquals(listOf(ImpactKind.CRASH), detected)
  }

  @Test
  fun `at home, a fall while walking is detected when switched on`() {
    detector.homeFalls = true
    moving(5_000, WALKING)
    sample(3.5f, WALKING)
    lyingStill(13_000, WALKING)
    assertEquals(listOf(ImpactKind.FALL), detected)
  }

  @Test
  fun `at home, nothing happens when switched off`() {
    moving(5_000, WALKING)
    sample(3.5f, WALKING)
    lyingStill(13_000, WALKING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `at home, a phone tossed onto the sofa is not a fall`() {
    detector.homeFalls = true
    moving(5_000, WALKING)
    samples(400, WALKING) { 0.05f } // in the air
    sample(3.5f, WALKING) // lands
    lyingStill(13_000, WALKING)
    assertTrue(detected.isEmpty())
  }

  @Test
  fun `while running, a phone flung out of the pocket in a fall still counts`() {
    moving(5_000, RUNNING)
    samples(400, RUNNING) { 0.05f }
    sample(3.5f, RUNNING)
    lyingStill(13_000, RUNNING)
    assertEquals(listOf(ImpactKind.FALL), detected)
  }
}
