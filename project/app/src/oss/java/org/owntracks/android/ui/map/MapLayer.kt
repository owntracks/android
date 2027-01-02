package org.owntracks.android.ui.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import org.owntracks.android.location.LatLng
import org.owntracks.android.ui.map.osm.OsmMapLayer

/** The map: there's only OpenStreetMap's without Google's services. */
@Composable
fun MapLayer(
    viewModel: MapViewModel,
    mapLayerStyle: MapLayerStyle,
    contentPadding: PaddingValues,
    onMapLongClick: (LatLng) -> Unit,
) {
  OsmMapLayer(viewModel, mapLayerStyle, contentPadding, onMapLongClick)
}
