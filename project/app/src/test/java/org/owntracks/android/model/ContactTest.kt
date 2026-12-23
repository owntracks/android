package org.owntracks.android.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.net.http.BatteryReport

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
    val message =
        MessageLocation().apply {
          topic = "whatever"
          visibleTopic = "owntracks/jane/phone"
          timestamp = 100
        }
    fun publishedTopic(id: String) =
        Contact(id).apply { setLocationFromMessageLocation(message) }.publishedTopic
    assertEquals("owntracks/jane/phone", publishedTopic("owntracks/http/ja"))
    assertEquals("owntracks/joe/phone", publishedTopic("owntracks/joe/phone"))
  }

  @Test
  fun `a battery level fetched separately lasts until there's a newer location`() {
    fun location(tst: Long) =
        MessageLocation().apply {
          topic = "owntracks/http/ja"
          trackerId = "ja"
          timestamp = tst
        }
    fun report(tst: Long) = BatteryReport(tst, 80)
    val contact = Contact("owntracks/http/ja")
    contact.setLocationFromMessageLocation(location(100))
    contact.setBatteryFrom(report(99))
    assertNull(contact.battery)
    contact.setBatteryFrom(report(100))
    contact.setLocationFromMessageLocation(location(100))
    assertEquals(80, contact.battery)
    contact.setLocationFromMessageLocation(location(101))
    assertNull(contact.battery)
  }
}
