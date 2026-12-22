package org.owntracks.android.services

import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityClassifierTest {
  private val min = 60_000L

  private fun ActivityClassifier.walk(at: Long) = (0 until 10).forEach { onStep(at - it * 1000) }

  @Test
  fun `two fast fixes enter vehicle, one does not`() {
    val c = ActivityClassifier()
    assertEquals(MotionActivity.CYCLING, c.onLocation(40f, 10f, 1_000))
    assertEquals(MotionActivity.VEHICLE, c.onLocation(45f, 10f, 11_000))
  }

  @Test
  fun `red light keeps vehicle, long stop ends it`() {
    val c = ActivityClassifier()
    c.onLocation(50f, 10f, 1_000)
    c.onLocation(50f, 10f, 2_000)
    assertEquals(MotionActivity.VEHICLE, c.onLocation(0f, 10f, 3_000))
    assertEquals(MotionActivity.VEHICLE, c.onLocation(0f, 10f, 3_000 + 4 * min))
    assertEquals(MotionActivity.STILL, c.onLocation(0f, 10f, 3_000 + 5 * min))
  }

  @Test
  fun `stepping after parking ends vehicle after two minutes`() {
    val c = ActivityClassifier().apply { stepSensorActive = true }
    c.onLocation(50f, 10f, 1_000)
    c.onLocation(50f, 10f, 2_000)
    c.onLocation(3f, 10f, 3_000)
    val t = 3_000 + 2 * min
    c.walk(t)
    assertEquals(MotionActivity.WALKING, c.onLocation(4f, 10f, t))
  }

  @Test
  fun `steps classify walking and running, no steps is still`() {
    val c = ActivityClassifier().apply { stepSensorActive = true }
    assertEquals(MotionActivity.STILL, c.onLocation(4f, 10f, 1_000)) // GPS drift, no steps
    c.walk(100_000)
    assertEquals(MotionActivity.WALKING, c.onLocation(5f, 10f, 100_000))
    c.walk(200_000)
    assertEquals(MotionActivity.RUNNING, c.onLocation(12f, 10f, 200_000))
  }

  @Test
  fun `fast runner with steps is never a vehicle`() {
    val c = ActivityClassifier().apply { stepSensorActive = true }
    c.walk(1_000)
    c.onLocation(26f, 10f, 1_000)
    c.walk(2_000)
    assertEquals(MotionActivity.RUNNING, c.onLocation(26f, 10f, 2_000))
  }

  @Test
  fun `inaccurate, speedless and repeated fixes are ignored`() {
    val c = ActivityClassifier()
    c.onLocation(50f, 10f, 1_000)
    assertEquals(MotionActivity.CYCLING, c.onLocation(50f, 10f, 1_000)) // same fix again
    assertEquals(MotionActivity.CYCLING, c.onLocation(50f, 200f, 2_000))
    assertEquals(MotionActivity.CYCLING, c.onLocation(null, 10f, 3_000))
    assertEquals(MotionActivity.VEHICLE, c.onLocation(50f, 10f, 4_000))
  }

  @Test
  fun `a step burst sets off once, then just extends movement`() {
    val c = ActivityClassifier()
    assertEquals(false, (0 until 5).map { c.onStep(100_000L + it * 500) }.any { it })
    assertEquals(true, c.onStep(103_000))
    assertEquals(false, c.onStep(103_500))
    assertEquals(103_500L, c.lastMovement)
    // A new burst after a quiet spell sets off again
    assertEquals(true, (0 until 6).map { c.onStep(200_000L + it * 500) }.last())
  }

  @Test
  fun `only usable fixes not classified still count as movement`() {
    val c = ActivityClassifier().apply { stepSensorActive = true }
    c.onLocation(4f, 10f, 1_000) // drift without steps is still
    assertEquals(0L, c.lastMovement)
    c.onLocation(30f, 200f, 2_000) // inaccurate
    assertEquals(0L, c.lastMovement)
    c.onLocation(15f, 10f, 3_000)
    assertEquals(3_000L, c.lastMovement)
    c.markMoving(2_000) // never goes backwards
    assertEquals(3_000L, c.lastMovement)
  }
}
