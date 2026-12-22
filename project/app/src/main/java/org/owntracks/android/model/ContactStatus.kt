package org.owntracks.android.model

import android.content.Context
import org.owntracks.android.R

/**
 * The status line under a person's name, worded as in the Trailkeep design system ("Driving at
 * 54 km/h", "At Home", "Stopped"). Null means "no activity to show": callers fall back to the
 * place/address line, which is what stock OwnTracks clients (no `act`) get.
 */
object ContactStatus {
  private const val STALE_SECONDS = 60 * 60L

  internal enum class Kind {
    DRIVING,
    CYCLING,
    RUNNING,
    WALKING,
    AT_PLACE,
    STOPPED,
  }

  internal fun kind(activity: String?, place: String?, ageSeconds: Long): Kind? =
      if (ageSeconds >= STALE_SECONDS) null // an old activity is a lie; show "last seen" instead
      else
          when (activity) {
            "vehicle" -> Kind.DRIVING
            "cycling" -> Kind.CYCLING
            "running" -> Kind.RUNNING
            "walking" -> Kind.WALKING
            "still" -> if (place != null) Kind.AT_PLACE else Kind.STOPPED
            else -> null
          }

  /** Takes fields, not the Contact, so data binding re-evaluates when any of them changes. */
  @JvmStatic
  fun line(
      context: Context,
      activity: String?,
      velocity: Int,
      inregions: List<String>?,
      locationTimestamp: Long,
  ): String? {
    val place = inregions?.firstOrNull()
    val age = System.currentTimeMillis() / 1000 - locationTimestamp
    return when (kind(activity, place, age)) {
      Kind.DRIVING -> context.getString(R.string.status_driving, velocity)
      Kind.CYCLING -> context.getString(R.string.status_cycling, velocity)
      Kind.RUNNING -> context.getString(R.string.status_running)
      Kind.WALKING -> context.getString(R.string.status_walking)
      Kind.AT_PLACE -> context.getString(R.string.status_at_place, place)
      Kind.STOPPED -> context.getString(R.string.status_stopped)
      null -> null
    }
  }

  @JvmStatic
  fun isDriving(activity: String?, locationTimestamp: Long): Boolean =
      kind(activity, null, System.currentTimeMillis() / 1000 - locationTimestamp) == Kind.DRIVING
}
