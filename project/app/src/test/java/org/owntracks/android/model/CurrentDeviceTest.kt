package org.owntracks.android.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.StringMaxTwoAlphaNumericChars
import org.owntracks.android.test.SimpleIdlingResource

class CurrentDeviceTest {
  private val preferences =
      Preferences(InMemoryPreferencesStore(), SimpleIdlingResource("mock", true)).apply {
        username = "Jane"
        deviceId = "Phone"
        tid = StringMaxTwoAlphaNumericChars("jp")
      }

  @Test
  fun `over MQTT, this device is the contact on our location topic`() {
    preferences.mode = ConnectionMode.MQTT
    assertTrue(preferences.isCurrentDeviceContact(preferences.pubTopicLocations))
    assertFalse(preferences.isCurrentDeviceContact("owntracks/john/phone"))
  }

  @Test
  fun `over HTTP, this device is the contact the Recorder names from our user and device`() {
    preferences.mode = ConnectionMode.HTTP
    preferences.url = "https://example.com/pub"
    // The Recorder lowercases them
    assertTrue(preferences.isCurrentDeviceContact("owntracks/jane/phone"))
    assertFalse(preferences.isCurrentDeviceContact("owntracks/john/phone"))
  }

  @Test
  fun `over HTTP, the user in the URL is the one the Recorder sees`() {
    preferences.mode = ConnectionMode.HTTP
    preferences.url = "https://urluser:secret@example.com/pub"
    assertTrue(preferences.isCurrentDeviceContact("owntracks/urluser/phone"))
    assertFalse(preferences.isCurrentDeviceContact("owntracks/jane/phone"))
  }

  @Test
  fun `over HTTP to a server that doesn't name devices, this device is the contact with our tracker ID`() {
    preferences.mode = ConnectionMode.HTTP
    preferences.url = "https://example.com/pub"
    assertTrue(preferences.isCurrentDeviceContact("owntracks/http/jp"))
    assertFalse(preferences.isCurrentDeviceContact("owntracks/http/jo"))
  }
}
