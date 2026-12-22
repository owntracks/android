package org.owntracks.android.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.owntracks.android.model.ContactStatus.Kind

class ContactStatusTest {
  @Test
  fun `activities map to design system status kinds`() {
    assertEquals(Kind.DRIVING, ContactStatus.kind("vehicle", null, 10))
    assertEquals(Kind.CYCLING, ContactStatus.kind("cycling", null, 10))
    assertEquals(Kind.RUNNING, ContactStatus.kind("running", null, 10))
    assertEquals(Kind.WALKING, ContactStatus.kind("walking", "Home", 10))
  }

  @Test
  fun `still is at a place when inside one, otherwise stopped`() {
    assertEquals(Kind.AT_PLACE, ContactStatus.kind("still", "Home", 10))
    assertEquals(Kind.STOPPED, ContactStatus.kind("still", null, 10))
  }

  @Test
  fun `stock clients, unknown activity and stale reports fall back`() {
    assertNull(ContactStatus.kind(null, "Home", 10))
    assertNull(ContactStatus.kind("unknown", null, 10))
    assertNull(ContactStatus.kind("vehicle", null, 60 * 60))
  }
}
