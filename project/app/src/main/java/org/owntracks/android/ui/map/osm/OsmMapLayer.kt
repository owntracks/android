package org.owntracks.android.ui.map.osm

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.Insets
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.owntracks.android.location.LatLng
import org.owntracks.android.ui.map.MapLayerStyle
import org.owntracks.android.ui.map.MapViewModel

/**
 * The map, when it's OpenStreetMap's: osmdroid's [org.osmdroid.views.MapView], which has no Compose
 * version, drawing the contacts and regions the view model says.
 */
@Composable
fun OsmMapLayer(
    viewModel: MapViewModel,
    mapLayerStyle: MapLayerStyle,
    contentPadding: PaddingValues,
    onMapLongClick: (LatLng) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnMapLongClick by rememberUpdatedState(onMapLongClick)
  val map = remember {
    OsmMap(context, viewModel, lifecycleOwner, onLongClick = { currentOnMapLongClick(it) })
  }
  val dark = isSystemInDarkTheme()

  // The map view has its own lifecycle, which it's told of as the screen's goes by
  DisposableEffect(lifecycleOwner, map) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> map.onResume()
        Lifecycle.Event.ON_PAUSE -> map.onPause()
        else -> {}
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      map.onDetach()
    }
  }

  LaunchedEffect(map) {
    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      launch { viewModel.mapCenter.collect(map::moveTo) }
      launch { viewModel.contactMarkers.collect(map::showContacts) }
      launch { viewModel.regions.collect(map::showRegions) }
    }
  }
  LaunchedEffect(map) { viewModel.onMapReady() }
  LaunchedEffect(map, mapLayerStyle) { map.setLayer(mapLayerStyle) }
  LaunchedEffect(map, dark) { map.setNight(dark) }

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
  AndroidView(
      factory = { map.mapView },
      modifier = Modifier.fillMaxSize(),
      update = { map.setViewportPadding(padding) },
  )
}
