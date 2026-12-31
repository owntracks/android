package org.owntracks.android.model.messages

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

/**
 * A tour: a window of this device's locations that a server, such as the OwnTracks Recorder, shares
 * with anyone who has its [url]. See https://owntracks.org/booklet/features/tours/
 *
 * @property from when it starts, in ISO 8601
 * @property to when it ends, in ISO 8601
 * @property uuid the server's name for it, once it's made it
 */
@Serializable
data class Tour(
    val label: String = "",
    val from: String,
    val to: String,
    val uuid: String? = null,
    val url: String? = null,
) {
  val fromInstant: Instant?
    get() = parseTourTime(from)

  val toInstant: Instant?
    get() = parseTourTime(to)

  companion object {
    /** A tour to ask a server for, with its times to the second, in UTC, as iOS sends them. */
    fun of(label: String, from: Instant, to: Instant) =
        Tour(
            label = label,
            from = from.truncatedTo(ChronoUnit.SECONDS).toString(),
            to = to.truncatedTo(ChronoUnit.SECONDS).toString(),
        )

    /** Reads a tour's time: ISO 8601 with a zone or offset, or without, taken as UTC. */
    fun parseTourTime(value: String): Instant? =
        try {
          OffsetDateTime.parse(value).toInstant()
        } catch (_: DateTimeParseException) {
          try {
            LocalDateTime.parse(value).toInstant(ZoneOffset.UTC)
          } catch (_: DateTimeParseException) {
            null
          }
        }
  }
}
