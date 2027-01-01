package org.owntracks.android.ui.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

/** The map: there's only OpenStreetMap's without Google's services. */
@Composable
fun MapLayer(
    @Suppress("UNUSED_PARAMETER") viewModel: MapViewModel,
    @Suppress("UNUSED_PARAMETER") mapLayerStyle: MapLayerStyle,
    contentPadding: PaddingValues,
) {
  OsmMapLayer(contentPadding)
}
