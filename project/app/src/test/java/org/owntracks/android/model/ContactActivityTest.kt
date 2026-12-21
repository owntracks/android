package org.owntracks.android.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.model.messages.MessageLocation

class ContactActivityTest {
  @Test
  fun `each motion activity is shown as such`() {
    assertEquals(ContactActivity.IN_VEHICLE, ContactActivity.from(listOf("automotive")))
    assertEquals(ContactActivity.CYCLING, ContactActivity.from(listOf("cycling")))
    assertEquals(ContactActivity.RUNNING, ContactActivity.from(listOf("running")))
    assertEquals(ContactActivity.WALKING, ContactActivity.from(listOf("walking")))
    assertEquals(ContactActivity.NOT_MOVING, ContactActivity.from(listOf("stationary")))
  }

  @Test
  fun `no motion activity shows nothing`() {
    assertNull(ContactActivity.from(null))
    assertNull(ContactActivity.from(emptyList()))
  }

  @Test
  fun `an unknown motion activity shows nothing`() {
    assertNull(ContactActivity.from(listOf("teleporting")))
  }

  @Test
  fun `only the first of several activities from iOS is shown`() {
    assertEquals(ContactActivity.CYCLING, ContactActivity.from(listOf("cycling", "walking")))
  }

  @Test
  fun `a location more than 10 minutes old is stale`() {
    assertFalse(ContactActivity.isStale(1_000_000, 1_000_000 + 10 * 60))
    assertTrue(ContactActivity.isStale(1_000_000, 1_000_000 + 30 * 60))
  }

  @Test
  fun `a contact's activity comes from its latest location and is hidden once stale`() {
    val contact = Contact("owntracks/user/device")
    contact.setLocationFromMessageLocation(
        MessageLocation().apply {
          timestamp = 1_700_000_200
          motionActivities = listOf("automotive")
        },
    )
    assertEquals(ContactActivity.IN_VEHICLE, contact.activityAt(1_700_000_260))
    assertNull(contact.activityAt(1_700_000_200 + 30 * 60))

    contact.setLocationFromMessageLocation(MessageLocation().apply { timestamp = 1_700_000_300 })
    assertNull(contact.activityAt(1_700_000_360))
  }
}
