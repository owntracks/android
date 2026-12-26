package org.owntracks.android.net.http

import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageLocation

/** The topic a contact gets over HTTP when nothing names its device: made from its tracker ID. */
internal fun trackerIdTopic(trackerId: String?) = "owntracks/http/$trackerId"

/** What a message that isn't about a contact is keyed by. */
internal const val NO_CONTACT_TOPIC = "NOKEY"

/**
 * Sets the topic, which says which contact a message is for, on each message of one HTTP response.
 *
 * Over HTTP, a message's topic is in its body, if anywhere. The Recorder puts each friend's on
 * their location but not on their card, which it sends just before; other servers may send no
 * topics at all. So:
 * - a location keeps its own topic, else gets one made from its tracker ID;
 * - a card gets the topic of the next location in the response with its tracker ID, or failing that
 *   the last one before it, else of the contact [knownContactForTrackerId] finds for it, else one
 *   made from its tracker ID;
 * - anything else isn't for a contact.
 *
 * If the response's topics don't tell friends apart, as from a server that echoes ours back on
 * every friend, none of them are used: two locations with the same topic but different tracker IDs
 * would otherwise make one contact of two.
 */
internal fun assignContactTopics(
    messages: List<MessageBase>,
    knownContactForTrackerId: (String) -> String?,
) {
  val locations = messages.withIndex().filter { it.value is MessageLocation }
  val topicsTellFriendsApart =
      locations
          .map { it.value as MessageLocation }
          .filter { it.visibleTopic.isNotBlank() }
          .groupBy { it.visibleTopic }
          .values
          .all { sameTopic -> sameTopic.map { it.trackerId }.distinct().size == 1 }

  locations.forEach { (_, message) ->
    message as MessageLocation
    message.topic =
        message.visibleTopic.takeIf { topicsTellFriendsApart && it.isNotBlank() }
            ?: trackerIdTopic(message.trackerId)
  }
  messages.forEachIndexed { index, message ->
    when (message) {
      is MessageLocation -> Unit
      is MessageCard -> {
        val sameTrackerId = locations.filter {
          (it.value as MessageLocation).trackerId == message.trackerId
        }
        message.topic =
            (sameTrackerId.firstOrNull { it.index > index } ?: sameTrackerId.lastOrNull())
                ?.value
                ?.topic
                ?: message.trackerId?.let(knownContactForTrackerId)
                ?: trackerIdTopic(message.trackerId)
      }
      else -> message.topic = NO_CONTACT_TOPIC
    }
  }
}
