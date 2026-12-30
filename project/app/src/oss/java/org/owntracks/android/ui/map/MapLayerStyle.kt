package org.owntracks.android.ui.map

import kotlinx.serialization.Serializable
import org.owntracks.android.R
import org.owntracks.android.preferences.types.FromConfiguration

@Serializable
enum class MapLayerStyle {
  OpenStreetMapNormal,
  OpenStreetMapWikimedia;

  fun isSameProviderAs(@Suppress("UNUSED_PARAMETER") mapLayerStyle: MapLayerStyle): Boolean = true

  companion object {
    @JvmStatic
    @FromConfiguration
    fun getByValue(value: String): MapLayerStyle =
        MapLayerStyle.values().firstOrNull { it.name.equals(value, true) } ?: OpenStreetMapNormal
  }
}

val mapLayerOptions =
    listOf(
        MapLayerOption(
            MapLayerStyle.OpenStreetMapNormal,
            R.drawable.ic_osm_logo_simple,
            R.string.mapLayerOpenStreetMapLabel,
        ),
        MapLayerOption(
            MapLayerStyle.OpenStreetMapWikimedia,
            R.drawable.ic_wikimedia_logo,
            R.string.mapLayerOpenStreetMapWikimediaLabel,
        ),
    )
