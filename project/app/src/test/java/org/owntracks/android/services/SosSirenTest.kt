package org.owntracks.android.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SosSirenTest {
  @Test
  fun `the siren is one second at full scale, mostly clipped`() {
    val wave = SosSiren.sirenWail(44_100)
    assertEquals(44_100, wave.size)
    assertEquals(Short.MAX_VALUE, wave.max())
    val atRail = wave.count { it >= Short.MAX_VALUE - 1 || it <= -Short.MAX_VALUE }
    assertTrue("near-square: most samples at the rails, got $atRail", atRail > wave.size / 2)
  }


  @Test
  fun `the torch spells S O S in Morse`() {
    val morse =
        SosSiren.SOS_MORSE.filter { it.first }.joinToString("") { if (it.second > 250L) "-" else "." }
    assertEquals("...---...", morse)
    // dot = 1 unit, dash = 3 units, word gap = 7 units in all
    assertEquals(250L * 7, SosSiren.SOS_MORSE.takeLast(2).sumOf { it.second })
  }
}
