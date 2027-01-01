package org.owntracks.android.ui.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.graphics.Insets
import androidx.fragment.compose.AndroidFragment
import org.owntracks.android.ui.map.osm.OSMMapFragment

/** The map, when it's OpenStreetMap's: still the osmdroid fragment, for now. */
@Composable
fun OsmMapLayer(contentPadding: PaddingValues) {
  val layoutDirection = LocalLayoutDirection.current
  val padding =
      with(LocalDensity.current) {
        Insets.of(
            contentPadding.calculateStartPadding(layoutDirection).roundToPx(),
            contentPadding.calculateTopPadding().roundToPx(),
            contentPadding.calculateEndPadding(layoutDirection).roundToPx(),
            contentPadding.calculateBottomPadding().roundToPx(),
        )
      }
  AndroidFragment(OSMMapFragment::class.java) { it.setMapViewportPadding(padding) }
}
