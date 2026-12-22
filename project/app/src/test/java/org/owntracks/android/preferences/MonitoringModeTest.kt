package org.owntracks.android.preferences

import org.junit.Assert.assertEquals
import org.junit.Test
import org.owntracks.android.preferences.types.MonitoringMode

class MonitoringModeTest {

  // Stored OwnTracks ints migrate in place to the Trailkeep modes
  @Test
  fun `Stored quiet (-1) migrates to battery saver paused`() {
    assertEquals(MonitoringMode.Paused, MonitoringMode.getByValue(-1))
  }

  @Test
  fun `Stored manual (0) stays manual`() {
    assertEquals(MonitoringMode.Manual, MonitoringMode.getByValue(0))
  }

  @Test
  fun `Stored significant (1) migrates to battery saver significant changes`() {
    assertEquals(MonitoringMode.SignificantChanges, MonitoringMode.getByValue(1))
  }

  @Test
  fun `Stored move (2) migrates to auto`() {
    assertEquals(MonitoringMode.Auto, MonitoringMode.getByValue(2))
  }

  @Test
  fun `Every 15 minutes round-trips through its stored value`() {
    assertEquals(MonitoringMode.Every15Minutes, MonitoringMode.getByValue(3))
  }

  @Test
  fun `Resolving unknown value gets default auto mode`() {
    assertEquals(MonitoringMode.Auto, MonitoringMode.getByValue(50))
  }

  @Test
  fun `Legacy OwnTracks mode names still resolve`() {
    assertEquals(MonitoringMode.Paused, MonitoringMode.getByValue("quiet"))
    assertEquals(MonitoringMode.SignificantChanges, MonitoringMode.getByValue("Significant"))
    assertEquals(MonitoringMode.Auto, MonitoringMode.getByValue("move"))
    assertEquals(MonitoringMode.Manual, MonitoringMode.getByValue("manual"))
    assertEquals(MonitoringMode.Every15Minutes, MonitoringMode.getByValue("every15minutes"))
  }

  @Test
  fun `Only OwnTracks values go on the wire`() {
    assertEquals(MonitoringMode.SignificantChanges, MonitoringMode.Every15Minutes.legacy)
    MonitoringMode.entries.forEach { assert(it.legacy.value in -1..2) }
  }

  @Test
  fun `Battery saver covers its three sub-modes only`() {
    assertEquals(
        setOf(
            MonitoringMode.SignificantChanges,
            MonitoringMode.Every15Minutes,
            MonitoringMode.Paused,
        ),
        MonitoringMode.entries.filter { it.isBatterySaver }.toSet(),
    )
  }

  @Test
  fun `Next cycles through every mode once`() {
    val seen = generateSequence(MonitoringMode.Auto) { it.next() }.take(5).toList()
    assertEquals(MonitoringMode.entries.toSet(), seen.toSet())
    assertEquals(MonitoringMode.Auto, seen.last().next())
  }
}
