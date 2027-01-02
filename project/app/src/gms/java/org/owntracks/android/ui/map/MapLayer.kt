package org.owntracks.android.ui.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import org.owntracks.android.location.LatLng
import org.owntracks.android.ui.map.osm.OsmMapLayer

/** The map the layer style says: Google's, or OpenStreetMap's. */
@Composable
fun MapLayer(
    viewModel: MapViewModel,
    mapLayerStyle: MapLayerStyle,
    contentPadding: PaddingValues,
    onMapLongClick: (LatLng) -> Unit,
) {
  when (mapLayerStyle) {
    MapLayerStyle.GoogleMapDefault,
    MapLayerStyle.GoogleMapHybrid,
    MapLayerStyle.GoogleMapSatellite,
    MapLayerStyle.GoogleMapTerrain ->
        GoogleMapLayer(viewModel, mapLayerStyle, contentPadding, onMapLongClick)
    MapLayerStyle.OpenStreetMapNormal,
    MapLayerStyle.OpenStreetMapWikimedia ->
        OsmMapLayer(viewModel, mapLayerStyle, contentPadding, onMapLongClick)
  }
}
