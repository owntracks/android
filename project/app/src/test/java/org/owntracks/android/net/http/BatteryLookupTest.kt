package org.owntracks.android.net.http

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.owntracks.android.model.Contact
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.preferences.types.ConnectionMode

class BatteryLookupTest {
  private fun Contact.moveTo(tst: Long, level: Int? = null) =
      setLocationFromMessageLocation(
          MessageLocation().apply {
            topic = id
            modeId = ConnectionMode.HTTP
            trackerId = "ja"
            timestamp = tst
            battery = level
          },
      )

  @Test
  fun `asks once per location, until it's reset`() = runTest {
    val client = mock<LastReportClient> { onBlocking { getBattery(any()) } doReturn null }
    val lookup = BatteryLookup(client, this)
    val contact = Contact("owntracks/http/ja").apply { moveTo(100) }
    repeat(3) {
      lookup.refresh(contact)
      runCurrent()
    }
    verify(client, times(1)).getBattery(any())
    contact.moveTo(200)
    lookup.refresh(contact)
    runCurrent()
    verify(client, times(2)).getBattery(any())
    lookup.reset()
    lookup.refresh(contact)
    runCurrent()
    verify(client, times(3)).getBattery(any())
  }

  @Test
  fun `asks nothing over MQTT, or when the level is already known`() = runTest {
    val client = mock<LastReportClient>()
    val lookup = BatteryLookup(client, this)
    lookup.refresh(Contact("owntracks/jane/phone").apply { moveTo(100) })
    lookup.refresh(Contact("owntracks/http/ja").apply { moveTo(100, level = 50) })
    runCurrent()
    verify(client, never()).getBattery(any())
  }

  @Test
  fun `an answer about an earlier location is dropped, and the last level shows until then`() =
      runTest {
        val answers = List(2) { CompletableDeferred<BatteryReport?>() }
        var asked = 0
        val client =
            mock<LastReportClient> {
              onBlocking { getBattery(any()) } doSuspendableAnswer { answers[asked++].await() }
            }
        val lookup = BatteryLookup(client, this)
        val contact = Contact("owntracks/http/ja").apply { moveTo(100, level = 80) }
        contact.moveTo(200)
        lookup.refresh(contact)
        runCurrent()
        contact.moveTo(300)
        lookup.refresh(contact)
        answers[0].complete(null)
        runCurrent()
        assertEquals(80, contact.battery)
        answers[1].complete(null)
        runCurrent()
        assertNull(contact.battery)
      }
}
