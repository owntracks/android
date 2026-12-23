package org.owntracks.android.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.net.http.BatteryReport
import org.owntracks.android.preferences.types.ConnectionMode

class ContactTest {
  private fun locationMessage(timestamp: Long, inregions: List<String>? = null) =
      MessageLocation().apply {
        this.timestamp = timestamp
        this.trackerId = "ab"
        this.inregions = inregions
      }

  @Test
  fun `contact stores the regions from a location message`() {
    val contact = Contact("test")
    assertTrue(
        contact.setLocationFromMessageLocation(locationMessage(1000, listOf("home", "work"))),
    )
    assertEquals(listOf("home", "work"), contact.inregions)
    assertEquals("home, work", contact.inRegionsDisplay)
  }

  @Test
  fun `contact with no regions has no regions display text`() {
    val contact = Contact("test")
    contact.setLocationFromMessageLocation(locationMessage(1000, null))
    assertTrue(contact.inregions.isEmpty())
    assertNull(contact.inRegionsDisplay)
  }

  @Test
  fun `an older location message does not overwrite the regions`() {
    val contact = Contact("test")
    contact.setLocationFromMessageLocation(locationMessage(2000, listOf("home")))
    assertFalse(contact.setLocationFromMessageLocation(locationMessage(1000, listOf("work"))))
    assertEquals(listOf("home"), contact.inregions)
  }

  @Test
  fun `the published topic comes from the body over HTTP, but can't be spoofed over MQTT`() {
    fun message(mode: ConnectionMode) =
        MessageLocation().apply {
          topic = "whatever"
          modeId = mode
          visibleTopic = "owntracks/jane/phone"
          timestamp = 100
        }
    fun publishedTopic(id: String, mode: ConnectionMode) =
        Contact(id).apply { setLocationFromMessageLocation(message(mode)) }.publishedTopic
    assertEquals("owntracks/jane/phone", publishedTopic("owntracks/http/ja", ConnectionMode.HTTP))
    assertEquals("owntracks/http/ja", publishedTopic("owntracks/http/ja", ConnectionMode.MQTT))
    assertEquals("owntracks/joe/phone", publishedTopic("owntracks/joe/phone", ConnectionMode.MQTT))
  }

  private fun locationWithoutBattery(tst: Long, mode: ConnectionMode) =
      MessageLocation().apply {
        topic = "owntracks/http/ja"
        modeId = mode
        trackerId = "ja"
        timestamp = tst
      }

  @Test
  fun `a battery level that's looked up is only replaced by a newer one`() {
    fun location(tst: Long) = locationWithoutBattery(tst, ConnectionMode.HTTP)
    val contact = Contact("owntracks/http/ja")
    contact.setLocationFromMessageLocation(location(100))
    contact.setBatteryFromLookup(BatteryReport(99, 80))
    assertNull(contact.battery)
    // The Recorder can already have the next location, which then arrives without its level
    contact.setBatteryFromLookup(BatteryReport(200, 80))
    contact.setLocationFromMessageLocation(location(200))
    assertEquals(80, contact.battery)
    assertTrue(contact.isBatteryCurrent)
    // Still shows while looking up the next one, but not if that finds nothing
    contact.setLocationFromMessageLocation(location(300))
    assertEquals(80, contact.battery)
    assertFalse(contact.isBatteryCurrent)
    contact.setBatteryFromLookup(null)
    assertNull(contact.battery)
  }

  @Test
  fun `over MQTT a location without a battery level means it's unknown`() {
    val contact = Contact("owntracks/jane/phone")
    contact.setLocationFromMessageLocation(
        locationWithoutBattery(100, ConnectionMode.MQTT).apply { battery = 80 },
    )
    assertEquals(80, contact.battery)
    contact.setLocationFromMessageLocation(locationWithoutBattery(200, ConnectionMode.MQTT))
    assertNull(contact.battery)
  }
}
