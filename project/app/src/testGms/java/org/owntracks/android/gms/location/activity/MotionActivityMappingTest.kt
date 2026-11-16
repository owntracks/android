package org.owntracks.android.gms.location.activity

import com.google.android.gms.location.DetectedActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.owntracks.android.location.activity.MotionActivity

class MotionActivityMappingTest {
  @Test
  fun `detected activities map to the values OwnTracks iOS sends`() {
    assertEquals(MotionActivity.AUTOMOTIVE, motionActivityFor(DetectedActivity.IN_VEHICLE))
    assertEquals(MotionActivity.CYCLING, motionActivityFor(DetectedActivity.ON_BICYCLE))
    assertEquals(MotionActivity.WALKING, motionActivityFor(DetectedActivity.WALKING))
    assertEquals(MotionActivity.WALKING, motionActivityFor(DetectedActivity.ON_FOOT))
    assertEquals(MotionActivity.RUNNING, motionActivityFor(DetectedActivity.RUNNING))
    assertEquals(MotionActivity.STATIONARY, motionActivityFor(DetectedActivity.STILL))
  }

  @Test
  fun `tilting and unknown are not sent`() {
    assertNull(motionActivityFor(DetectedActivity.TILTING))
    assertNull(motionActivityFor(DetectedActivity.UNKNOWN))
  }
}
