package org.owntracks.android.model.messages

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.MqttQos

/**
 * A request to the server, published to this device's topic followed by "/request", and answered
 * with a [MessageCmd] whose action is [org.owntracks.android.model.CommandAction.RESPONSE]. Used
 * for tours: see https://owntracks.org/booklet/features/tours/
 */
@Serializable
@SerialName(MessageRequest.TYPE)
class MessageRequest(@Transient private val messageWithId: MessageWithId = MessageWithRandomId()) :
    MessageBase(), MessageWithId {
  @EncodeDefault(EncodeDefault.Mode.ALWAYS)
  @SerialName("_id")
  override var messageId: MessageId = messageWithId.messageId

  var request: String? = null
  var tour: Tour? = null
  var uuid: String? = null

  override fun isValidMessage(): Boolean = super.isValidMessage() && request != null

  override fun toString(): String = "[MessageRequest request=$request]"

  override fun annotateFromPreferences(preferences: Preferences) {
    topic = preferences.pubTopicBaseWithUserDetails + BASETOPIC_SUFFIX
    // Each is asked once, so make sure it gets there, and never left for later subscribers
    qos = MqttQos.One.value
    retained = false
  }

  override val baseTopicSuffix: String
    get() = BASETOPIC_SUFFIX

  companion object {
    const val TYPE = "request"
    const val BASETOPIC_SUFFIX = "/request"
    const val TOUR = "tour"
    const val TOURS = "tours"
    const val UNTOUR = "untour"

    /** Asks for a new tour. */
    fun createTour(tour: Tour) =
        MessageRequest().apply {
          request = TOUR
          this.tour = tour
        }

    /** Asks for this device's tours. */
    fun listTours() = MessageRequest().apply { request = TOURS }

    /** Asks for one of this device's tours to be deleted. */
    fun deleteTour(uuid: String) =
        MessageRequest().apply {
          request = UNTOUR
          this.uuid = uuid
        }
  }
}
