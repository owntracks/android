package org.owntracks.android.data.repos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.owntracks.android.location.activity.MotionActivity

class MotionActivityRepoTest {
  @Test
  fun `entering an activity makes it the current one`() {
    val repo = MotionActivityRepo()
    repo.onActivityEntered(MotionActivity.WALKING)
    repo.onActivityEntered(MotionActivity.AUTOMOTIVE)
    assertEquals(MotionActivity.AUTOMOTIVE, repo.currentActivity.value)
  }

  @Test
  fun `exiting the current activity forgets it`() {
    val repo = MotionActivityRepo()
    repo.onActivityEntered(MotionActivity.CYCLING)
    repo.onActivityExited(MotionActivity.CYCLING)
    assertNull(repo.currentActivity.value)
  }

  @Test
  fun `exiting the previous activity after entering the next keeps the next`() {
    val repo = MotionActivityRepo()
    repo.onActivityEntered(MotionActivity.STATIONARY)
    repo.onActivityEntered(MotionActivity.WALKING)
    repo.onActivityExited(MotionActivity.STATIONARY)
    assertEquals(MotionActivity.WALKING, repo.currentActivity.value)
  }
}
