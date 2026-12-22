package org.owntracks.android.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class TourStepsTest {
  // people, groups (hidden: not a Trailkeep server), everyone, invite (hidden), sos, mode, location
  private val visible = listOf(true, false, true, false, true, true, true)

  @Test
  fun `next skips hidden steps and ends with -1`() {
    assertEquals(0, TourSteps.next(visible, -1))
    assertEquals(2, TourSteps.next(visible, 0))
    assertEquals(4, TourSteps.next(visible, 2))
    assertEquals(-1, TourSteps.next(visible, 6))
    assertEquals(-1, TourSteps.next(listOf(false, false), -1))
  }

  @Test
  fun `position counts only visible steps`() {
    assertEquals(1 to 5, TourSteps.position(visible, 0))
    assertEquals(2 to 5, TourSteps.position(visible, 2))
    assertEquals(5 to 5, TourSteps.position(visible, 6))
  }
}
