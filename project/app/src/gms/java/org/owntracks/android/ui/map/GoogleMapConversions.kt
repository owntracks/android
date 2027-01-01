package org.owntracks.android.ui.map

import org.owntracks.android.ui.map.osm.OSMMapFragment

internal const val GOOGLE_MIN_ZOOM_LEVEL: Double = 1.0
internal const val GOOGLE_MAX_ZOOM_LEVEL: Double = 20.0

/**
 * Convert standard rotation to google bearing. OSM uses a "map rotation" concept to represent how
 * the map is oriented, whereas google uses the "bearing". These are not the same thing, so this
 * converts from a rotation to a bearing and back again (because it's reversable)
 *
 * @param input
 * @return an equivalent bearing
 */
internal fun convertBetweenStandardRotationAndBearing(input: Float): Float = -input % 360

/**
 * Converts standard (OSM) zoom to Google Maps zoom level. Simple linear conversion
 *
 * @param inputZoom Zoom level from standard (OSM)
 * @return Equivalent zoom level on Google Maps
 */
internal fun convertStandardZoomToGoogleZoom(inputZoom: Double): Double =
    linearConversion(
        OSMMapFragment.MIN_ZOOM_LEVEL..OSMMapFragment.MAX_ZOOM_LEVEL,
        GOOGLE_MIN_ZOOM_LEVEL..GOOGLE_MAX_ZOOM_LEVEL,
        inputZoom,
    )

/**
 * Converts Google Maps zoom to Standard (OSM) zoom level. Simple linear conversion
 *
 * @param inputZoom Zoom level from Google Maps
 * @return Equivalent zoom level on Standard (OSM)
 */
internal fun convertGoogleZoomToStandardZoom(inputZoom: Double): Double =
    linearConversion(
        GOOGLE_MIN_ZOOM_LEVEL..GOOGLE_MAX_ZOOM_LEVEL,
        OSMMapFragment.MIN_ZOOM_LEVEL..OSMMapFragment.MAX_ZOOM_LEVEL,
        inputZoom,
    )

/**
 * Linear conversion of a point in a range to the equivalent point in another range
 *
 * @param fromRange Starting range the given point is in
 * @param toRange Range to translate the point to
 * @param point point in the starting range
 * @return a value that's at the same location in [toRange] as [point] is in [fromRange]
 */
fun linearConversion(
    fromRange: ClosedRange<Double>,
    toRange: ClosedRange<Double>,
    point: Double,
): Double {
  if (!fromRange.contains(point)) {
    throw Exception("Given point $point is not in fromRange $fromRange")
  }
  return ((point - fromRange.start) / (fromRange.endInclusive - fromRange.start)) *
      (toRange.endInclusive - toRange.start) + toRange.start
}
