package org.owntracks.android.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.owntracks.android.location.LatLng

class FitTargetTest {
  @Test
  fun `nothing to show gives no target`() {
    assertNull(FitTarget.of(emptyList()))
  }

  @Test
  fun `a single point is centered on`() {
    assertEquals(FitTarget.Point(LatLng(51.5, -0.1)), FitTarget.of(listOf(LatLng(51.5, -0.1))))
  }

  @Test
  fun `points practically on top of each other are centered on rather than framed`() {
    val target = FitTarget.of(listOf(LatLng(51.5, -0.1), LatLng(51.5001, -0.1001)))
    assertEquals(FitTarget.Point(LatLng(51.50005, -0.10005)), target)
  }

  @Test
  fun `spread out points are framed by their bounding box`() {
    val target = FitTarget.of(listOf(LatLng(51.5, -0.1), LatLng(48.85, 2.35), LatLng(52.52, 13.4)))
    assertEquals(FitTarget.Bounds(LatLng(48.85, -0.1), LatLng(52.52, 13.4)), target)
  }

  @Test
  fun `points close in latitude but apart in longitude are still framed`() {
    val target = FitTarget.of(listOf(LatLng(51.5, -0.1), LatLng(51.5, 0.1)))
    assertEquals(FitTarget.Bounds(LatLng(51.5, -0.1), LatLng(51.5, 0.1)), target)
  }

  @Test
  fun `fit padding is kept when there is room for it`() {
    assertEquals(72, FitTarget.paddingThatFits(72, 1080, 1920))
  }

  @Test
  fun `fit padding is shrunk to leave room in a small viewport`() {
    // 100px tall: 2 x 49px of padding leaves 2px of room
    assertEquals(49, FitTarget.paddingThatFits(72, 1080, 100))
  }

  @Test
  fun `fit padding is dropped when the viewport has barely any room`() {
    assertEquals(0, FitTarget.paddingThatFits(72, 1080, 1))
  }

  @Test
  fun `no fit padding at all when the viewport has no room`() {
    assertNull(FitTarget.paddingThatFits(72, 1080, 0))
    assertNull(FitTarget.paddingThatFits(72, 1080, -40))
  }
}
