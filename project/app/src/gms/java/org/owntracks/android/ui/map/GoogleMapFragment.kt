package org.owntracks.android.ui.map

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.maps.CameraUpdate
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMap.MAP_TYPE_HYBRID
import com.google.android.gms.maps.GoogleMap.MAP_TYPE_NORMAL
import com.google.android.gms.maps.GoogleMap.MAP_TYPE_SATELLITE
import com.google.android.gms.maps.GoogleMap.MAP_TYPE_TERRAIN
import com.google.android.gms.maps.GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE
import com.google.android.gms.maps.LocationSource
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.OnMapsSdkInitializedCallback
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.data.history.HistoryPoint
import org.owntracks.android.data.history.Stop
import org.owntracks.android.data.history.Track
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.databinding.GoogleMapFragmentBinding
import org.owntracks.android.gms.location.toGMSLatLng
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.geofencing.Latitude
import org.owntracks.android.location.geofencing.Longitude
import org.owntracks.android.location.toLatLng
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.ContactImageBindingAdapter
import org.owntracks.android.ui.map.osm.OSMMapFragment
import timber.log.Timber

class GoogleMapFragment
internal constructor(
    private val preferences: Preferences,
    contactImageBindingAdapter: ContactImageBindingAdapter,
) :
    MapFragment<GoogleMapFragmentBinding>(contactImageBindingAdapter, preferences),
    OnMapReadyCallback,
    OnMapsSdkInitializedCallback {

  data class WaypointOnMap(val marker: Marker, val circle: Circle)

  override val layout: Int
    get() = R.layout.google_map_fragment

  private val googleMapLocationSource: LocationSource by lazy {
    object : LocationSource {
      private var locationJob: Job? = null

      override fun activate(onLocationChangedListener: LocationSource.OnLocationChangedListener) {
        // Only collect while started: the subscription keeps the high-accuracy blue-dot location
        // request alive, and the map isn't guaranteed to deactivate its LocationSource when the
        // app goes to the background.
        locationJob =
            viewLifecycleOwner.lifecycleScope.launch {
              viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.currentLocation.collect { location ->
                  if (location != null) {
                    onLocationObserved(location) {
                      onLocationChangedListener.onLocationChanged(location)
                    }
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

  private var googleMap: GoogleMap? = null
  private var mapViewportPadding: Insets = Insets.NONE
  private val markersOnMap: MutableMap<String, Marker> = HashMap()
  private val regionsOnMap: MutableMap<Long, WaypointOnMap> = mutableMapOf()

  override fun onCreateView(
      inflater: LayoutInflater,
      container: ViewGroup?,
      savedInstanceState: Bundle?,
  ): View {
    val root = super.onCreateView(inflater, container, savedInstanceState)
    binding.googleMapView.onCreate(savedInstanceState)
    binding.googleMapView.getMapAsync(this)
    return root
  }

  override fun onMapReady(googleMap: GoogleMap) {
    this.googleMap = googleMap
    initMap()
  }

  private fun setMapStyle() {
    if (
        resources.configuration.uiMode.and(Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    ) {
      googleMap?.setMapStyle(
          MapStyleOptions.loadRawResourceStyle(requireContext(), R.raw.google_maps_night_theme),
      )
    }
  }

  private fun MapLocationZoomLevelAndRotation.toCameraUpdate(): CameraUpdate =
      CameraUpdateFactory.newCameraPosition(
          CameraPosition.builder()
              .target(this.latLng.toGMSLatLng())
              .zoom(convertStandardZoomToGoogleZoom(this.zoom).toFloat())
              .bearing(
                  if (preferences.enableMapRotation) {
                    convertBetweenStandardRotationAndBearing(this.rotation)
                  } else {
                    0f
                  },
              )
              .build(),
      )

  override fun initMap() {
    MapsInitializer.initialize(requireContext(), MapsInitializer.Renderer.LATEST, this)
    this.googleMap?.run {
      val myLocationEnabled = viewModel.hasLocationPermission()
      if (viewModel.hasLocationPermission()) {
        Timber.d("GoogleMapFragment initMap hasLocationCapability=$myLocationEnabled")
        @SuppressLint("MissingPermission") // We've guarded this already
        isMyLocationEnabled = myLocationEnabled
      }

      setMaxZoomPreference(MAX_ZOOM_LEVEL.toFloat())
      setMinZoomPreference(MIN_ZOOM_LEVEL.toFloat())
      isIndoorEnabled = false
      uiSettings.apply {
        isMyLocationButtonEnabled = false
        isMapToolbarEnabled = false
        setAllGesturesEnabled(true)
      }
      preferences.enableMapRotation.run {
        uiSettings.isCompassEnabled = this
        uiSettings.isRotateGesturesEnabled = this
      }

      setLocationSource(googleMapLocationSource)

      setMapStyle()

      viewModel.initMapStartingLocation().run { moveCamera(toCameraUpdate()) }

      setOnMarkerClickListener {
        when (val tag = it.tag) {
          is String -> onMarkerClicked(tag)
          is Stop -> historyViewModel.selectStop(tag)
          else -> return@setOnMarkerClickListener false
        }
        true
      }

      setOnMapClickListener { onMapClick() }
      setOnCameraMoveStartedListener { reason ->
        if (reason == REASON_GESTURE) {
          onMapClick()
        }
      }

      setOnCameraIdleListener {
        viewModel.setMapLocationFromMapMoveEvent(
            this.cameraPosition.run {
              MapLocationZoomLevelAndRotation(
                  LatLng(Latitude(target.latitude), Longitude(target.longitude)),
                  convertGoogleZoomToStandardZoom(zoom.toDouble()),
                  convertBetweenStandardRotationAndBearing(bearing),
              )
            },
        )
      }

      setMapLayerType(viewModel.mapLayerStyle.value)
      drawAllContactsAndRegions()
      applyMapViewportPadding()
      drawHistory()
    }
  }

  override fun setMapViewportPadding(insets: Insets) {
    if (insets == mapViewportPadding) return
    mapViewportPadding = insets
    applyMapViewportPadding()
    onViewportChanged()
  }

  private fun applyMapViewportPadding() {
    googleMap?.setPadding(
        mapViewportPadding.left,
        mapViewportPadding.top,
        mapViewportPadding.right,
        mapViewportPadding.bottom,
    )
  }

  override fun updateCamera(latLng: LatLng) {
    googleMap?.moveCamera(CameraUpdateFactory.newLatLng(latLng.toGMSLatLng()))
  }

  override fun updateMarkerOnMap(id: String, latLng: LatLng, image: Bitmap) {
    googleMap?.run { // If we don't have a google Map, we can't add markers to it
      markersOnMap
          .getOrPut(id) {
            addMarker(
                    MarkerOptions()
                        .position(latLng.toGMSLatLng())
                        .anchor(0.5f, 0.5f)
                        .visible(false),
                )!!
                .also { it.tag = id }
          }
          .run {
            position = latLng.toGMSLatLng()
            setIcon(BitmapDescriptorFactory.fromBitmap(image))
            isVisible = true
          }
    }
  }

  override fun removeMarkerFromMap(id: String) {
    markersOnMap.remove(id)?.remove()
  }

  override fun currentMarkersOnMap(): Set<String> = markersOnMap.keys

  override val isMapReady: Boolean
    get() = googleMap != null

  private val trackLines = mutableListOf<Polyline>()
  private val trackStops = mutableListOf<Marker>()
  private var trackCursor: Marker? = null

  override fun drawTrack(track: Track?) {
    trackLines.forEach { it.remove() }
    trackLines.clear()
    trackStops.forEach { it.remove() }
    trackStops.clear()
    val map = googleMap ?: return
    track?.legs?.mapTo(trackLines) { leg ->
      map.addPolyline(
          PolylineOptions()
              .addAll(leg.points.map { it.latLng.toGMSLatLng() })
              .color(historyMarkers.lineColor)
              .width(historyMarkers.lineWidth)
              .jointType(JointType.ROUND)
              .apply {
                if (leg.isGap) {
                  pattern(
                      listOf(Dash(historyMarkers.dashLength), Gap(historyMarkers.dashLength)),
                  )
                } else {
                  startCap(RoundCap())
                  endCap(RoundCap())
                }
              },
      )
    }
    track?.stops?.forEachIndexed { index, stop ->
      map.addMarker(
              MarkerOptions()
                  .position(LatLng(stop.latitude, stop.longitude).toGMSLatLng())
                  .icon(BitmapDescriptorFactory.fromBitmap(historyMarkers.stop(index + 1)))
                  .anchor(0.5f, 0.5f)
                  .zIndex(1f),
          )
          ?.let {
            it.tag = stop
            trackStops += it
          }
    }
  }

  override fun drawTrackCursor(point: HistoryPoint?) {
    if (point == null) {
      trackCursor?.remove()
      trackCursor = null
      return
    }
    trackCursor?.let { it.position = point.latLng.toGMSLatLng() }
        ?: run {
          trackCursor =
              googleMap?.addMarker(
                  MarkerOptions()
                      .position(point.latLng.toGMSLatLng())
                      .icon(BitmapDescriptorFactory.fromBitmap(historyMarkers.cursor()))
                      .anchor(0.5f, 0.5f)
                      .zIndex(2f),
              )
        }
  }

  override fun fitTrack(track: Track) {
    val bounds =
        LatLngBounds.builder()
            .apply { track.points.forEach { include(it.latLng.toGMSLatLng()) } }
            .build()
    // Fitting to bounds needs to know the size of the map, which it doesn't until it's laid out
    binding.googleMapView.post {
      googleMap?.run {
        try {
          moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, historyMarkers.fitPadding))
          if (cameraPosition.zoom > MAX_FIT_ZOOM_LEVEL) {
            moveCamera(CameraUpdateFactory.zoomTo(MAX_FIT_ZOOM_LEVEL))
          }
        } catch (e: IllegalStateException) {
          Timber.w(e, "Map isn't laid out, unable to fit track")
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    binding.googleMapView.onResume()
    setMapStyle()
    viewModel.mapStartingLocationOnResume()?.run { googleMap?.animateCamera(toCameraUpdate()) }
  }

  override fun onLowMemory() {
    binding.googleMapView.onLowMemory()
    super.onLowMemory()
  }

  override fun onPause() {
    binding.googleMapView.onPause()
    super.onPause()
  }

  override fun onDestroy() {
    binding.googleMapView.onDestroy()
    super.onDestroy()
  }

  override fun onSaveInstanceState(outState: Bundle) {
    binding.googleMapView.onSaveInstanceState(outState)
    super.onSaveInstanceState(outState)
  }

  override fun onStart() {
    super.onStart()
    binding.googleMapView.onStart()
  }

  override fun onStop() {
    binding.googleMapView.onStop()
    super.onStop()
  }

  override fun onMapsSdkInitialized(renderer: MapsInitializer.Renderer) {
    Timber.d("Maps SDK initialized with renderer: ${renderer.name}")
  }

  override fun addRegion(waypoint: WaypointModel) {
    if (preferences.showRegionsOnMap) {
      googleMap?.run {
        Timber.d("Adding region to map $waypoint")
        WaypointOnMap(
                MarkerOptions()
                    .apply {
                      position(waypoint.getLocation().toLatLng().toGMSLatLng())
                      anchor(0.5f, 1.0f)
                      title(waypoint.description)
                    }
                    .let { addMarker(it)!! },
                CircleOptions()
                    .apply {
                      center(waypoint.getLocation().toLatLng().toGMSLatLng())
                      radius(waypoint.geofenceRadius.toDouble())
                      fillColor(getRegionColor())
                      strokeWidth(1.0f)
                    }
                    .let { addCircle(it) },
            )
            .run { regionsOnMap.put(waypoint.id, this) }
      }
    }
  }

  override fun deleteRegion(waypoint: WaypointModel) {
    if (preferences.showRegionsOnMap) {
      googleMap?.run {
        Timber.d("Deleting region from map $waypoint")
        regionsOnMap[waypoint.id]?.run {
          circle.remove()
          marker.remove()
        }
      }
    }
  }

  override fun updateRegion(waypoint: WaypointModel) {
    if (preferences.showRegionsOnMap) {
      googleMap?.run {
        Timber.d("Updating region on map $waypoint")
        regionsOnMap[waypoint.id]?.run {
          circle.center = waypoint.getLocation().toLatLng().toGMSLatLng()
          circle.radius = waypoint.geofenceRadius.toDouble()
          marker.position = waypoint.getLocation().toLatLng().toGMSLatLng()
          marker.title = waypoint.description
        }
      }
    }
  }

  override fun reDrawRegions(regions: Set<WaypointModel>) {
    if (preferences.showRegionsOnMap) {
      googleMap?.run {
        Timber.d("Drawing regions on map: $regions")
        regionsOnMap.values.forEach {
          it.circle.remove()
          it.marker.remove()
        }
        regions.forEach(::addRegion)
      }
    }
  }

  companion object {
    private const val MIN_ZOOM_LEVEL: Double = 1.0
    private const val MAX_ZOOM_LEVEL: Double = 20.0
    private const val MAX_FIT_ZOOM_LEVEL = 17f
  }

  /**
   * Convert standard rotation to google bearing. OSM uses a "map rotation" concept to represent how
   * the map is oriented, whereas google uses the "bearing". These are not the same thing, so this
   * converts from a rotation to a bearing and back again (because it's reversable)
   *
   * @param input
   * @return an equivalent bearing
   */
  private fun convertBetweenStandardRotationAndBearing(input: Float): Float = -input % 360

  /**
   * Converts standard (OSM) zoom to Google Maps zoom level. Simple linear conversion
   *
   * @param inputZoom Zoom level from standard (OSM)
   * @return Equivalent zoom level on Google Maps
   */
  private fun convertStandardZoomToGoogleZoom(inputZoom: Double): Double =
      linearConversion(
          OSMMapFragment.MIN_ZOOM_LEVEL..OSMMapFragment.MAX_ZOOM_LEVEL,
          MIN_ZOOM_LEVEL..MAX_ZOOM_LEVEL,
          inputZoom,
      )

  /**
   * Converts Google Maps zoom to Standard (OSM) zoom level. Simple linear conversion
   *
   * @param inputZoom Zoom level from Google Maps
   * @return Equivalent zoom level on Standard (OSM)
   */
  private fun convertGoogleZoomToStandardZoom(inputZoom: Double): Double =
      linearConversion(
          MIN_ZOOM_LEVEL..MAX_ZOOM_LEVEL,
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

  override fun setMapLayerType(mapLayerStyle: MapLayerStyle) {
    when (mapLayerStyle) {
      MapLayerStyle.GoogleMapDefault -> {
        googleMap?.mapType = MAP_TYPE_NORMAL
      }
      MapLayerStyle.GoogleMapHybrid -> {
        googleMap?.mapType = MAP_TYPE_HYBRID
      }
      MapLayerStyle.GoogleMapSatellite -> {
        googleMap?.mapType = MAP_TYPE_SATELLITE
      }
      MapLayerStyle.GoogleMapTerrain -> {
        googleMap?.mapType = MAP_TYPE_TERRAIN
      }
      else -> {
        Timber.w("Unsupported map layer type $mapLayerStyle")
      }
    }
  }
}
