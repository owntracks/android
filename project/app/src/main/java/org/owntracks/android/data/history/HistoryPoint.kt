package org.owntracks.android.data.history

import androidx.room.Entity
import org.owntracks.android.location.LatLng
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.net.http.HttpMessageProcessorEndpoint
import org.owntracks.android.preferences.types.ConnectionMode

/** Somewhere a contact was, at a moment in time. */
data class HistoryPoint(
    /** Epoch seconds */
    val timestamp: Long,
    val latitude: Double,
    val longitude: Double,
    /** Metres. 0 if not reported */
    val accuracy: Int = 0,
    /** km/h */
    val velocity: Int = 0,
    val battery: Int? = null,
) {
  val latLng: LatLng
    get() = LatLng(latitude, longitude)
}

/**
 * A location received from a contact, kept so that their history can be shown without a Recorder.
 *
 * The key makes storing idempotent: brokers redeliver retained messages on every reconnect.
 */
@Entity(tableName = "history", primaryKeys = ["topic", "timestamp"])
data class HistoryEntity(
    val topic: String,
    val timestamp: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracy: Int,
    val velocity: Int,
    val battery: Int?,
) {
  fun toPoint() = HistoryPoint(timestamp, latitude, longitude, accuracy, velocity, battery)
}

fun MessageLocation.toHistoryEntity() =
    HistoryEntity(
        topic = historyTopic(),
        timestamp = timestamp,
        latitude = latitude,
        longitude = longitude,
        accuracy = accuracy,
        velocity = velocity,
        battery = battery,
    )

/**
 * The topic this location was really published to, which is what identifies a user and device to
 * the Recorder.
 *
 * In HTTP mode the contact's own id is only a pseudo-topic made from its two character tracker ID.
 * The Recorder puts the real one in the message body. That's only believed for what came over HTTP:
 * over MQTT the body is written by the sender, who could use it to add points to somebody else's
 * history.
 */
fun MessageLocation.historyTopic(): String =
    if (modeId == ConnectionMode.HTTP && topic.startsWith(HttpMessageProcessorEndpoint.HTTPTOPIC)) {
      visibleTopic.ifBlank { topic }
    } else {
      getContactId()
    }
