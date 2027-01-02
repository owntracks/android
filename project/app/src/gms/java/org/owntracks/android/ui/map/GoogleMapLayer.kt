package org.owntracks.android.ui.map

import android.util.TypedValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.maps.CameraUpdate
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.LocationSource
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.gms.location.toGMSLatLng
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.geofencing.Latitude
import org.owntracks.android.location.geofencing.Longitude
import org.owntracks.android.location.toLatLng

/** The map, when it's one of Google's: the contacts, the regions and the device's blue dot. */
@Composable
fun GoogleMapLayer(
    viewModel: MapViewModel,
    mapLayerStyle: MapLayerStyle,
    contentPadding: PaddingValues,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()
  val contacts by viewModel.contactMarkers.collectAsStateWithLifecycle()
  val regions by viewModel.regions.collectAsStateWithLifecycle()
  val rotation = remember { viewModel.enableMapRotation }
  val hasLocationPermission = remember { viewModel.hasLocationPermission() }
  val cameraPositionState = rememberCameraPositionState {
    position = viewModel.initMapStartingLocation().toCameraPosition(rotation)
  }
  var mapLoaded by remember { mutableStateOf(false) }
  val locationSource = rememberBlueDotLocationSource(viewModel, lifecycleOwner)
  val nightStyle =
      if (isSystemInDarkTheme()) {
        remember { MapStyleOptions.loadRawResourceStyle(context, R.raw.google_maps_night_theme) }
      } else {
        null
      }
  val regionColor = remember {
    TypedValue()
        .also { context.theme.resolveAttribute(R.attr.colorRegion, it, true) }
        .data
        .let(::Color)
  }

  // Wherever the view model says to look, keeping the zoom and bearing
  LaunchedEffect(cameraPositionState) {
    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      viewModel.mapCenter.collect {
        cameraPositionState.position =
            CameraPosition.Builder(cameraPositionState.position).target(it.toGMSLatLng()).build()
      }
    }
  }
  // Everyone on the map, when asked
  var mapSize by remember { mutableStateOf(IntSize.Zero) }
  val layoutDirection = LocalLayoutDirection.current
  val fitPadding by
      rememberUpdatedState(
          with(LocalDensity.current) {
            FitTarget.paddingThatFits(
                FitTarget.PADDING.roundToPx(),
                mapSize.width -
                    contentPadding.calculateStartPadding(layoutDirection).roundToPx() -
                    contentPadding.calculateEndPadding(layoutDirection).roundToPx(),
                mapSize.height -
                    contentPadding.calculateTopPadding().roundToPx() -
                    contentPadding.calculateBottomPadding().roundToPx(),
            )
          },
      )
  LaunchedEffect(cameraPositionState) {
    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      viewModel.fitTarget.collect { target ->
        // There's no camera to move before there's a map. Each move is its own job, because a move
        // that's interrupted cancels the job it's in.
        if (cameraPositionState.projection != null) {
          launch { cameraPositionState.animate(target.toCameraUpdate(fitPadding)) }
        }
      }
    }
  }
  LaunchedEffect(Unit) { viewModel.onMapReady() }

  // Back to the device, if it's following it
  LifecycleResumeEffect(mapLoaded) {
    if (mapLoaded) {
      viewModel.mapStartingLocationOnResume()?.let {
        scope.launch {
          cameraPositionState.animate(
              CameraUpdateFactory.newCameraPosition(it.toCameraPosition(rotation)),
          )
        }
      }
    }
    onPauseOrDispose {}
  }

  // Moving the map lets go of whoever it was following, and where it's left is remembered
  LaunchedEffect(cameraPositionState) {
    snapshotFlow { cameraPositionState.isMoving to cameraPositionState.cameraMoveStartedReason }
        .filter { (moving, reason) -> moving && reason == CameraMoveStartedReason.GESTURE }
        .collect { viewModel.onMapClick() }
  }
  LaunchedEffect(cameraPositionState) {
    snapshotFlow { cameraPositionState.isMoving }
        .filter { !it }
        .collect {
          viewModel.setMapLocationFromMapMoveEvent(
              cameraPositionState.position.run {
                MapLocationZoomLevelAndRotation(
                    LatLng(Latitude(target.latitude), Longitude(target.longitude)),
                    convertGoogleZoomToStandardZoom(zoom.toDouble()),
                    convertBetweenStandardRotationAndBearing(bearing),
                )
              },
          )
        }
  }

  GoogleMap(
      modifier = Modifier.onSizeChanged { mapSize = it },
      cameraPositionState = cameraPositionState,
      contentPadding = contentPadding,
      locationSource = locationSource,
      properties =
          MapProperties(
              isIndoorEnabled = false,
              isMyLocationEnabled = hasLocationPermission,
              mapStyleOptions = nightStyle,
              mapType = mapLayerStyle.toMapType(),
              maxZoomPreference = GOOGLE_MAX_ZOOM_LEVEL.toFloat(),
              minZoomPreference = GOOGLE_MIN_ZOOM_LEVEL.toFloat(),
          ),
      uiSettings =
          MapUiSettings(
              compassEnabled = rotation,
              indoorLevelPickerEnabled = false,
              mapToolbarEnabled = false,
              myLocationButtonEnabled = false,
              rotationGesturesEnabled = rotation,
              zoomControlsEnabled = false,
          ),
      onMapClick = { viewModel.onMapClick() },
      onMapLoaded = { mapLoaded = true },
  ) {
    regions.forEach { region ->
      key(region.id) {
        val center = region.getLocation().toLatLng().toGMSLatLng()
        Circle(
            center = center,
            radius = region.geofenceRadius.toDouble(),
            fillColor = regionColor,
            strokeWidth = 1f,
        )
        Marker(
            state = rememberUpdatedMarkerState(center),
            anchor = Offset(0.5f, 1f),
            title = region.description,
        )
      }
    }
    contacts.forEach { contact ->
      key(contact.id) {
        val icon = remember(contact.image) { BitmapDescriptorFactory.fromBitmap(contact.image) }
        Marker(
            state = rememberUpdatedMarkerState(contact.latLng.toGMSLatLng()),
            anchor = Offset(0.5f, 0.5f),
            icon = icon,
            tag = contact.id,
            // Over the regions
            zIndex = 1f,
            onClick = {
              viewModel.onMarkerClick(contact.id)
              true
            },
        )
      }
    }
  }
}

/**
 * Gives the map the device's location for its blue dot while the screen's started: the subscription
 * keeps a high-accuracy location request alive, and the map isn't guaranteed to deactivate its
 * source when the app goes to the background.
 */
@Composable
private fun rememberBlueDotLocationSource(
    viewModel: MapViewModel,
    lifecycleOwner: LifecycleOwner,
): LocationSource {
  val locationSource =
      remember(viewModel, lifecycleOwner) {
        object : LocationSource {
          private var locationJob: Job? = null

          override fun activate(listener: LocationSource.OnLocationChangedListener) {
            locationJob?.cancel()
            locationJob =
                lifecycleOwner.lifecycleScope.launch {
                  lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    viewModel.currentLocation.collect { location ->
                      if (location != null && viewModel.onBlueDotLocation(location)) {
                        listener.onLocationChanged(location)
                      }
                    }
                  }
                }
          }

          override fun deactivate() {
            locationJob?.cancel()
            locationJob = null
          }
        }
      }
  DisposableEffect(locationSource) { onDispose { locationSource.deactivate() } }
  return locationSource
}

private fun MapLocationZoomLevelAndRotation.toCameraPosition(rotation: Boolean): CameraPosition =
    CameraPosition.builder()
        .target(latLng.toGMSLatLng())
        .zoom(convertStandardZoomToGoogleZoom(zoom).toFloat())
        .bearing(if (rotation) convertBetweenStandardRotationAndBearing(this.rotation) else 0f)
        .build()

/**
 * newLatLngBounds throws if its padding, on top of the map's own, leaves no room in the view.
 *
 * @param padding the padding there's room for, or null if there's none even unpadded, or the map
 *   isn't laid out yet: then the map's just centred on the box
 */
private fun FitTarget.toCameraUpdate(padding: Int?): CameraUpdate =
    when (this) {
      is FitTarget.Point ->
          CameraUpdateFactory.newLatLngZoom(
              latLng.toGMSLatLng(),
              convertStandardZoomToGoogleZoom(FitTarget.POINT_ZOOM).toFloat(),
          )
      is FitTarget.Bounds -> {
        val bounds = LatLngBounds(southWest.toGMSLatLng(), northEast.toGMSLatLng())
        if (padding != null) CameraUpdateFactory.newLatLngBounds(bounds, padding)
        else CameraUpdateFactory.newLatLng(bounds.center)
      }
    }

private fun MapLayerStyle.toMapType(): MapType =
    when (this) {
      MapLayerStyle.GoogleMapHybrid -> MapType.HYBRID
      MapLayerStyle.GoogleMapSatellite -> MapType.SATELLITE
      MapLayerStyle.GoogleMapTerrain -> MapType.TERRAIN
      else -> MapType.NORMAL
    }
