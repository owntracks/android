package org.owntracks.android.net.http

import org.junit.Assert.assertEquals
import org.junit.Test
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageLocation

class HttpContactTopicsTest {
  private fun location(trackerId: String, topic: String = "") =
      MessageLocation().apply {
        this.trackerId = trackerId
        visibleTopic = topic
      }

  private fun card(trackerId: String) = MessageCard().apply { this.trackerId = trackerId }

  private fun assign(
      vararg messages: MessageBase,
      knownContactForTrackerId: (String) -> String? = { null },
  ) = messages.toList().also { assignContactTopics(it, knownContactForTrackerId) }

  @Test
  fun `locations with topics, as from the Recorder, are keyed by them`() {
    val (jane, john) =
        assign(location("ab", "owntracks/jane/phone"), location("cd", "owntracks/john/phone"))
    assertEquals("owntracks/jane/phone", jane.getContactId())
    assertEquals("owntracks/john/phone", john.getContactId())
  }

  @Test
  fun `locations without topics are keyed by tracker ID, as before`() {
    val (only) = assign(location("ab"))
    assertEquals("owntracks/http/ab", only.getContactId())
  }

  @Test
  fun `each card goes with the location next to it, even when friends share a tracker ID`() {
    val messages =
        assign(
            card("ab"),
            location("ab", "owntracks/jane/phone"),
            card("ab"),
            location("ab", "owntracks/john/phone"),
        )
    assertEquals(
        listOf(
            "owntracks/jane/phone",
            "owntracks/jane/phone",
            "owntracks/john/phone",
            "owntracks/john/phone",
        ),
        messages.map { it.getContactId() },
    )
  }

  @Test
  fun `topics that don't tell friends apart aren't used`() {
    val (first, second, card) =
        assign(
            location("ab", "owntracks/me/phone"),
            location("cd", "owntracks/me/phone"),
            card("cd"),
        )
    assertEquals("owntracks/http/ab", first.getContactId())
    assertEquals("owntracks/http/cd", second.getContactId())
    assertEquals("owntracks/http/cd", card.getContactId())
  }

  @Test
  fun `a card on its own goes with the contact we have for its tracker ID`() {
    val (known) = assign(card("ab")) { if (it == "ab") "owntracks/jane/phone" else null }
    assertEquals("owntracks/jane/phone", known.getContactId())

    val (unknown) = assign(card("cd")) { null }
    assertEquals("owntracks/http/cd", unknown.getContactId())
  }

  @Test
  fun `messages that aren't about a contact get no contact`() {
    val (command) = assign(MessageCmd())
    assertEquals("NOKEY", command.getContactId())
  }
}
