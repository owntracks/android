package org.owntracks.android.data.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTest {
  private fun point(minute: Int, metresNorth: Double, accuracy: Int = 10) =
      HistoryPoint(minute * 60L, 48.0 + metresNorth / METRES_PER_DEGREE, 2.0, accuracy)

  @Test
  fun `a day with nothing in it is an empty track`() {
    val track = Track.of(emptyList())
    assertTrue(track.stops.isEmpty())
    assertTrue(track.legs.isEmpty())
    assertEquals(0.0, track.distanceMetres, 0.0)
    assertNull(track.pointAt(100))
  }

  @Test
  fun `coming back to where you started counts both ways`() {
    val track = Track.of(listOf(point(0, 0.0), point(5, 5000.0), point(10, 0.0)))
    assertEquals(3, track.points.size)
    assertEquals(3, track.legs.single().points.size)
    assertEquals(10_000.0, track.distanceMetres, 20.0)
  }

  @Test
  fun `staying somewhere is a stop, and passing through isn't`() {
    val track =
        Track.of(
            listOf(
                point(0, 0.0),
                point(20, 30.0),
                point(25, 2000.0),
                point(30, 4000.0),
                point(35, 6000.0),
                point(65, 6040.0),
            ),
        )
    assertEquals(
        listOf(0L to 20 * 60L, 35 * 60L to 65 * 60L),
        track.stops.map { it.arrived to it.left },
    )
  }

  @Test
  fun `wandering fixes at a stop don't add to the distance`() {
    val track = Track.of((0..60).map { point(it, if (it % 2 == 0) 0.0 else 40.0) })
    assertEquals(1, track.stops.size)
    assertEquals(0.0, track.distanceMetres, 0.001)
  }

  @Test
  fun `one stray fix doesn't split a stop in two`() {
    val track = Track.of((0..60).map { point(it, if (it == 30) 400.0 else 0.0) })
    assertEquals(0L to 3600L, track.stops.single().run { arrived to left })
  }

  @Test
  fun `a long silence that ends elsewhere is a gap`() {
    val track =
        Track.of(listOf(point(0, 0.0), point(5, 500.0), point(120, 9000.0), point(125, 9500.0)))
    assertEquals(listOf(false, true, false), track.legs.map { it.isGap })
  }

  @Test
  fun `a long silence in the same place isn't a gap`() {
    val track = Track.of(listOf(point(0, 0.0), point(500, 20.0)))
    assertFalse(track.legs.single().isGap)
  }

  @Test
  fun `hopelessly vague fixes are left out, unless there's nothing better`() {
    val vague = point(5, 9000.0, accuracy = 5000)
    assertEquals(2, Track.of(listOf(point(0, 0.0), vague, point(10, 0.0))).points.size)
    assertEquals(listOf(vague), Track.of(listOf(vague)).points)
  }

  @Test
  fun `the point at a time is the last one reported by then`() {
    val points = listOf(point(1, 0.0), point(2, 500.0), point(5, 900.0))
    val track = Track.of(points)
    assertEquals(points[0], track.pointAt(0))
    assertEquals(points[1], track.pointAt(120))
    assertEquals(points[1], track.pointAt(299))
    assertEquals(points[2], track.pointAt(9999))
  }

  private companion object {
    const val METRES_PER_DEGREE = 111_194.9
  }
}
