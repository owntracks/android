package org.owntracks.android.data.history

import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Somewhere a contact stayed for a while. */
data class Stop(val latitude: Double, val longitude: Double, val arrived: Long, val left: Long) {
  val durationSeconds: Long
    get() = left - arrived
}

/**
 * A stretch of a track.
 *
 * @property isGap nothing was reported between these points, so the way taken isn't known
 */
data class Leg(val points: List<HistoryPoint>, val isGap: Boolean)

/** A contact's movements, worked out from the points they reported. */
data class Track(
    val points: List<HistoryPoint>,
    val stops: List<Stop>,
    val legs: List<Leg>,
    val distanceMetres: Double,
) {
  /** The last point reported at or before [timestamp]: where they were, as far as is known. */
  fun pointAt(timestamp: Long): HistoryPoint? {
    val index = points.binarySearchBy(timestamp) { it.timestamp }
    return points.getOrNull(if (index >= 0) index else max(0, -index - 2))
  }

  companion object {
    /** A fix this vague says more about the cell tower than the contact. */
    private const val MAX_ACCURACY_METRES = 1000
    private const val STOP_RADIUS_METRES = 100.0

    // How far a vague fix may stray and still count as being at the stop
    private const val MAX_STOP_RADIUS_METRES = 250.0
    private val MIN_STOP_SECONDS = TimeUnit.MINUTES.toSeconds(10)
    private val GAP_SECONDS = TimeUnit.HOURS.toSeconds(1)
    private const val GAP_METRES = 1000.0
    private const val EARTH_RADIUS_METRES = 6_371_000.0

    /** @param points in time order, one per timestamp */
    fun of(points: List<HistoryPoint>): Track {
      val usable = points.filter { it.accuracy <= MAX_ACCURACY_METRES }.ifEmpty { points }
      val stops = findStops(usable)
      return Track(usable, stops, legs(usable), distance(usable, stops))
    }

    private fun findStops(points: List<HistoryPoint>): List<Stop> {
      val stops = mutableListOf<Stop>()
      var start = 0
      while (start < points.size) {
        var latitude = points[start].latitude
        var longitude = points[start].longitude
        var end = start
        while (end + 1 < points.size) {
          val next = points[end + 1]
          val radius = next.accuracy.toDouble().coerceIn(STOP_RADIUS_METRES, MAX_STOP_RADIUS_METRES)
          if (metresBetween(latitude, longitude, next.latitude, next.longitude) > radius) break
          end++
          val count = end - start + 1
          latitude += (next.latitude - latitude) / count
          longitude += (next.longitude - longitude) / count
        }
        val stop = Stop(latitude, longitude, points[start].timestamp, points[end].timestamp)
        if (stop.durationSeconds >= MIN_STOP_SECONDS) {
          val previous = stops.lastOrNull()
          if (previous != null && isSameStay(previous, stop)) {
            stops[stops.lastIndex] = previous.copy(left = stop.left)
          } else {
            stops += stop
          }
          start = end + 1
        } else {
          start++
        }
      }
      return stops
    }

    /** Whether a stray fix split one stay into two. */
    private fun isSameStay(first: Stop, second: Stop) =
        second.arrived - first.left < MIN_STOP_SECONDS &&
            metresBetween(first.latitude, first.longitude, second.latitude, second.longitude) <=
                STOP_RADIUS_METRES

    private fun legs(points: List<HistoryPoint>): List<Leg> {
      val legs = mutableListOf<Leg>()
      var current = points.take(1).toMutableList()
      points.zipWithNext { previous, next ->
        if (isGap(previous, next)) {
          if (current.size > 1) legs += Leg(current, false)
          legs += Leg(listOf(previous, next), true)
          current = mutableListOf(next)
        } else {
          current += next
        }
      }
      if (current.size > 1) legs += Leg(current, false)
      return legs
    }

    private fun isGap(previous: HistoryPoint, next: HistoryPoint) =
        next.timestamp - previous.timestamp > GAP_SECONDS &&
            metresBetween(
                previous.latitude,
                previous.longitude,
                next.latitude,
                next.longitude,
            ) > GAP_METRES

    /**
     * Counts each stop as a single place. The fixes reported from one wander about, which would
     * otherwise add up to kilometres over a night spent at home.
     */
    private fun distance(points: List<HistoryPoint>, stops: List<Stop>): Double {
      var stopIndex = 0
      return points
          .map { point ->
            while (stopIndex < stops.size && stops[stopIndex].left < point.timestamp) stopIndex++
            val stop = stops.getOrNull(stopIndex)?.takeIf { it.arrived <= point.timestamp }
            if (stop != null) stop.latitude to stop.longitude else point.latitude to point.longitude
          }
          .zipWithNext { a, b -> metresBetween(a.first, a.second, b.first, b.second) }
          .sum()
    }

    /** Haversine. Not [android.location.Location.distanceBetween], which unit tests can't call. */
    internal fun metresBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
      val dLat = Math.toRadians(lat2 - lat1)
      val dLon = Math.toRadians(lon2 - lon1)
      val h =
          sin(dLat / 2).pow(2) +
              cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
      return 2 * EARTH_RADIUS_METRES * asin(min(1.0, sqrt(h)))
    }
  }
}
