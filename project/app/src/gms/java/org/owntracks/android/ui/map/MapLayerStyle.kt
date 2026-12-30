package org.owntracks.android.ui.map

import androidx.databinding.ViewDataBinding
import kotlinx.serialization.Serializable
import org.owntracks.android.R
import org.owntracks.android.preferences.types.FromConfiguration
import org.owntracks.android.ui.map.osm.OSMMapFragment

@Serializable
enum class MapLayerStyle {
  GoogleMapDefault,
  GoogleMapHybrid,
  GoogleMapSatellite,
  GoogleMapTerrain,
  OpenStreetMapNormal,
  OpenStreetMapWikimedia;

  fun isSameProviderAs(mapLayerStyle: MapLayerStyle): Boolean {
    return setOf("GoogleMap", "OpenStreetMap").any {
      name.startsWith(it) && mapLayerStyle.name.startsWith(it)
    }
  }

  fun getFragmentClass(): Class<out MapFragment<out ViewDataBinding>> {
    return when (this) {
      GoogleMapDefault,
      GoogleMapHybrid,
      GoogleMapSatellite,
      GoogleMapTerrain -> GoogleMapFragment::class.java
      OpenStreetMapNormal,
      OpenStreetMapWikimedia -> OSMMapFragment::class.java
    }
  }

  companion object {
    @JvmStatic
    @FromConfiguration
    fun getByValue(value: String): MapLayerStyle =
        entries.firstOrNull { it.name.equals(value, true) } ?: GoogleMapDefault
  }
}

val mapLayerOptions =
    listOf(
        MapLayerOption(
            MapLayerStyle.GoogleMapDefault,
            R.drawable.ic_baseline_map_24,
            R.string.mapLayerGoogleMapDefaultLabel,
        ),
        MapLayerOption(
            MapLayerStyle.GoogleMapHybrid,
            R.drawable.ic_baseline_satellite_alt_24,
            R.string.mapLayerGoogleMapHybridLabel,
        ),
        MapLayerOption(
            MapLayerStyle.GoogleMapTerrain,
            R.drawable.ic_baseline_terrain_24,
            R.string.mapLayerGoogleMapTerrainLabel,
        ),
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
