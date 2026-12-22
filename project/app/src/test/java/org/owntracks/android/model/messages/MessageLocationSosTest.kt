package org.owntracks.android.model.messages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.owntracks.android.model.Contact
import org.owntracks.android.model.Parser
import org.owntracks.android.services.SosReason
import org.owntracks.android.services.sosFields

class MessageLocationSosTest {
  private fun message() =
      MessageLocation().apply {
        latitude = 51.0
        longitude = 0.3
        timestamp = 1_700_000_000
        trackerId = "ab"
      }

  private fun json(message: MessageLocation) =
      Json.parseToJsonElement(Parser(null).toJsonPlain(message)).jsonObject

  @Test
  fun `without an SOS neither field is sent`() {
    val json = json(message())
    assertFalse(json.containsKey("sos"))
    assertFalse(json.containsKey("sosReason"))
  }

  @Test
  fun `an active SOS sends sos true and the reason`() {
    SosReason.entries.forEach { reason ->
      val (sos, r) = sosFields(reason, null)!!
      val json = json(message().apply {
        this.sos = sos
        sosReason = r.value
      })
      assertTrue(json["sos"]!!.jsonPrimitive.boolean)
      assertEquals(reason.value, json["sosReason"]!!.jsonPrimitive.content)
    }
  }

  @Test
  fun `I'm safe sends sos false once`() {
    val (sos, reason) = sosFields(null, SosReason.CRASH)!!
    val json = json(message().apply {
      this.sos = sos
      sosReason = reason.value
    })
    assertFalse(json["sos"]!!.jsonPrimitive.boolean)
    assertEquals("crash", json["sosReason"]!!.jsonPrimitive.content)
    // once consumed, nothing pending: fields omitted again
    assertNull(sosFields(null, null))
  }

  @Test
  fun `an active SOS wins over a pending end`() {
    assertEquals(true to SosReason.FALL, sosFields(SosReason.FALL, SosReason.MANUAL))
  }

  @Test
  fun `reason values match the server contract`() {
    assertEquals(listOf("manual", "crash", "fall"), SosReason.entries.map { it.value })
  }

  @Test
  fun `an incoming friend location with sos is parsed onto the contact, and cleared after`() {
    val parser = Parser(null)
    val sosMessage =
        parser.fromJson(
            """{"_type":"location","lat":51.0,"lon":0.3,"tst":1700000000,"tid":"mi","sos":true,"sosReason":"fall"}""",
        ) as MessageLocation
    assertEquals(true, sosMessage.sos)
    assertEquals("fall", sosMessage.sosReason)

    val contact = Contact("owntracks/mila/phone")
    contact.setLocationFromMessageLocation(sosMessage)
    assertTrue(contact.sos)
    assertEquals("fall", contact.sosReason)

    val safe =
        parser.fromJson(
            """{"_type":"location","lat":51.0,"lon":0.3,"tst":1700000010,"tid":"mi","sos":false,"sosReason":"fall"}""",
        ) as MessageLocation
    contact.setLocationFromMessageLocation(safe)
    assertFalse(contact.sos)
    assertNull(contact.sosReason)

    val plain =
        parser.fromJson("""{"_type":"location","lat":51.0,"lon":0.3,"tst":1700000020,"tid":"mi"}""")
            as MessageLocation
    assertNull(plain.sos)
  }
}
