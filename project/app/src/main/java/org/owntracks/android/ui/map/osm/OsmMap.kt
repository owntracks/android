package org.owntracks.android.ui.map.osm

import android.content.Context
import android.hardware.display.DisplayManager
import android.location.Location
import android.os.Build
import android.util.TypedValue
import android.view.Display
import android.view.MotionEvent.ACTION_BUTTON_RELEASE
import android.view.Surface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.Insets
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.TileSystemWebMercator
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.compass.CompassOverlay
import org.osmdroid.views.overlay.compass.IOrientationConsumer
import org.osmdroid.views.overlay.compass.IOrientationProvider
import org.osmdroid.views.overlay.infowindow.MarkerInfoWindow
import org.osmdroid.views.overlay.mylocation.IMyLocationConsumer
import org.osmdroid.views.overlay.mylocation.IMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import org.owntracks.android.R
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.toGeoPoint
import org.owntracks.android.location.toLatLng
import org.owntracks.android.ui.map.ContactMarker
import org.owntracks.android.ui.map.FitTarget
import org.owntracks.android.ui.map.MapLayerStyle
import org.owntracks.android.ui.map.MapLocationZoomLevelAndRotation
import org.owntracks.android.ui.map.MapViewModel
import timber.log.Timber

/**
 * osmdroid's [MapView], and what [OsmMapLayer] does to it: osmdroid's overlays are changed one by
 * one, so this keeps track of the ones it's drawn.
 */
internal class OsmMap(
    private val context: Context,
    private val viewModel: MapViewModel,
    private val lifecycleOwner: LifecycleOwner,
) {
  init {
    // osmdroid reads its configuration when a MapView is made
    Configuration.getInstance().apply {
      load(context, PreferenceManager.getDefaultSharedPreferences(context))
      osmdroidBasePath.resolve("tiles").run {
        if (exists()) {
          deleteRecursively()
        }
      }
      osmdroidTileCache = context.noBackupFilesDir.resolve("osmdroid/tiles")
    }
  }

  val mapView = MapView(context)

  private val contactMarkers = mutableMapOf<String, Marker>()
  private var regionOverlays = emptyList<Overlay>()
  private var viewportPadding = Insets.NONE

  private val locationProvider: IMyLocationProvider =
      object : IMyLocationProvider {
        private var locationJob: Job? = null

        override fun startLocationProvider(myLocationConsumer: IMyLocationConsumer?): Boolean {
          val provider: IMyLocationProvider = this
          // Only collect while started: the subscription keeps the high-accuracy blue-dot
          // location request alive, which shouldn't outlive the map being visible.
          locationJob?.cancel()
          locationJob =
              lifecycleOwner.lifecycleScope.launch {
                lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                  viewModel.currentLocation.collect { location ->
                    if (location != null && viewModel.onBlueDotLocation(location)) {
                      myLocationConsumer?.onLocationChanged(location, provider)
                    }
                  }
                }
              }
          return true
        }

        override fun stopLocationProvider() {
          locationJob?.cancel()
          locationJob = null
        }

        override fun getLastKnownLocation(): Location? = viewModel.currentLocation.value

        override fun destroy() {
          stopLocationProvider()
        }
      }

  private val orientationProvider = MapRotationOrientationProvider(context)

  private val regionColor =
      TypedValue().also { context.theme.resolveAttribute(R.attr.colorRegion, it, true) }.data

  init {
    mapView.apply {
      minZoomLevel = MIN_ZOOM_LEVEL
      maxZoomLevel = MAX_ZOOM_LEVEL
      zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
      addMapListener(
          DelayedMapListener(
              object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean {
                  rememberWhereTheMapIs()
                  return true
                }

                override fun onZoom(event: ZoomEvent?): Boolean {
                  rememberWhereTheMapIs()
                  return true
                }
              },
          ),
      )
      overlays.add(
          MyLocationNewOverlay(locationProvider, this).apply {
            setOnClickListener { viewModel.onMapClick() }
            setOnTouchListener { v, event ->
              if (event.action == ACTION_BUTTON_RELEASE) {
                v.performClick()
              }
              viewModel.onMapClick()
              false
            }
            val bitmapDimension = (resources.displayMetrics.density * 24).roundToInt()
            setPersonIcon(
                ResourcesCompat.getDrawable(resources, R.drawable.location_dot, null)
                    ?.toBitmap(bitmapDimension, bitmapDimension),
            )
            setDirectionIcon(
                ResourcesCompat.getDrawable(resources, R.drawable.location_dot_arrow, null)
                    ?.toBitmap(bitmapDimension, bitmapDimension),
            )
            setPersonAnchor(0.5f, 0.5f)
            setDirectionAnchor(0.5f, 0.5f)
          },
      )
      if (viewModel.enableMapRotation) {
        overlays.add(RotationGestureOverlayWithDeadZone(this))
        addMapListener(
            object : MapListener {
              override fun onScroll(event: ScrollEvent?): Boolean {
                orientationProvider.updateOrientation(mapOrientation)
                return true
              }

              override fun onZoom(event: ZoomEvent?): Boolean {
                orientationProvider.updateOrientation(mapOrientation)
                return true
              }
            },
        )
        overlays.add(
            ClickableCompassOverlay(context.applicationContext, orientationProvider, this).apply {
              isPointerMode = false
              enableCompass()
            },
        )
      }
      overlays.add(CopyrightOverlay(context).apply { setAlignBottom(true) })
      overlays.add(ScaleBarOverlay(this))
      setMultiTouchControls(true)
      isTilesScaledToDpi = true
      tilesScaleFactor = viewModel.osmTileScaleFactor
      viewModel.initMapStartingLocation().run {
        controller.animateTo(latLng.toGeoPoint(), zoom, 0, rotation)
      }
    }
  }

  private fun rememberWhereTheMapIs() {
    mapView.run {
      viewModel.setMapLocationFromMapMoveEvent(
          MapLocationZoomLevelAndRotation(
              LatLng(mapCenter.latitude, mapCenter.longitude),
              zoomLevelDouble,
              mapOrientation,
          ),
      )
    }
  }

  fun setLayer(mapLayerStyle: MapLayerStyle) {
    when (mapLayerStyle) {
      MapLayerStyle.OpenStreetMapNormal -> mapView.setTileSource(TileSourceFactory.MAPNIK)
      MapLayerStyle.OpenStreetMapWikimedia -> mapView.setTileSource(TileSourceFactory.WIKIMEDIA)
      else -> Timber.w("Unsupported map layer type $mapLayerStyle")
    }
  }

  /** At night, the tiles' colours are inverted. */
  fun setNight(night: Boolean) {
    mapView.overlayManager.tilesOverlay.setColorFilter(
        if (night) TilesOverlay.INVERT_COLORS else null,
    )
  }

  fun setViewportPadding(padding: Insets) {
    if (padding == viewportPadding) return
    viewportPadding = padding
    mapView.run {
      setPadding(padding.left, padding.top, padding.right, padding.bottom)
      val density = resources.displayMetrics.density
      overlays.filterIsInstance<CompassOverlay>().forEach {
        // CompassOverlay.setCompassCenter takes dp, not pixels - it multiplies by density
        // internally. padding.left/top are real pixel insets, so convert them down to dp here.
        val compassMarginDp = 35f
        it.setCompassCenter(
            padding.left / density + compassMarginDp,
            padding.top / density + compassMarginDp,
        )
      }
      overlays.filterIsInstance<CopyrightOverlay>().forEach {
        val copyrightMargin = (density * 8).roundToInt()
        it.setAlignBottom(true)
        it.setAlignRight(false)
        it.setOffset(padding.left + copyrightMargin, padding.bottom + copyrightMargin)
      }
      invalidate()
    }
  }

  fun moveTo(latLng: LatLng) {
    mapView.controller.animateTo(latLng.toGeoPoint())
  }

  fun fit(target: FitTarget) {
    mapView.run {
      when (target) {
        is FitTarget.Point ->
            controller.animateTo(target.latLng.toGeoPoint(), FitTarget.POINT_ZOOM, null)
        is FitTarget.Bounds ->
            zoomToBoundingBox(
                BoundingBox(
                    target.northEast.latitude.value,
                    target.northEast.longitude.value,
                    target.southWest.latitude.value,
                    target.southWest.longitude.value,
                ),
                true,
                (FitTarget.PADDING.value * resources.displayMetrics.density).roundToInt(),
                MAX_FIT_ZOOM_LEVEL,
                null,
            )
      }
    }
  }

  /** Draws these contacts, and no others. */
  fun showContacts(contacts: List<ContactMarker>) {
    mapView.run {
      val ids = contacts.map { it.id }.toSet()
      contactMarkers.keys.filterNot(ids::contains).forEach {
        overlays.remove(contactMarkers.remove(it))
      }
      contacts.forEach { contact ->
        val marker =
            contactMarkers.getOrPut(contact.id) {
              Marker(this)
                  .apply {
                    id = contact.id
                    infoWindow = null
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { marker, _ ->
                      viewModel.onMarkerClick(marker.id)
                      true
                    }
                  }
                  // Under the blue dot
                  .also {
                    overlays.add(overlays.indexOfFirst { o -> o is MyLocationNewOverlay }, it)
                  }
            }
        marker.position = contact.latLng.toGeoPoint()
        marker.icon = contact.image.toDrawable(resources)
      }
      invalidate()
    }
  }

  /** Draws these regions, and no others, under everything else. */
  fun showRegions(regions: List<WaypointModel>) {
    mapView.run {
      Timber.d("Drawing ${regions.size} regions on map")
      overlays.removeAll(regionOverlays.toSet())
      regionOverlays = regions.flatMap { region ->
        val marker = regionMarker(region)
        listOf(regionCircle(region, marker), marker)
      }
      overlays.addAll(0, regionOverlays)
      invalidate()
    }
  }

  /** Tapping the circle shows the region's name, as tapping its marker does. */
  private fun regionCircle(waypoint: WaypointModel, marker: Marker): Polygon =
      Polygon(mapView).apply {
        points =
            Polygon.pointsAsCircle(
                    waypoint.getLocation().toLatLng().toGeoPoint(),
                    waypoint.geofenceRadius.toDouble(),
                )
                .filter {
                  (TileSystemWebMercator.MinLatitude..TileSystemWebMercator.MaxLatitude).contains(
                      it.latitude,
                  ) &&
                      (TileSystemWebMercator.MinLongitude..TileSystemWebMercator.MaxLongitude)
                          .contains(it.longitude)
                }
        fillPaint.color = regionColor
        outlinePaint.strokeWidth = 1f
        setOnClickListener { _, _, _ ->
          marker.showInfoWindow()
          true
        }
      }

  private fun regionMarker(waypoint: WaypointModel): Marker =
      Marker(mapView).apply {
        position = waypoint.getLocation().toLatLng().toGeoPoint()
        title = waypoint.description
        setInfoWindow(MarkerInfoWindow(R.layout.osm_region_bubble, mapView))
      }

  fun onResume() {
    mapView.onResume()
    viewModel.mapStartingLocationOnResume()?.run {
      mapView.controller.animateTo(latLng.toGeoPoint(), zoom, 0L, rotation)
    }
  }

  fun onPause() {
    mapView.onPause()
  }

  fun onDetach() {
    mapView.onDetach()
  }

  companion object {
    const val MIN_ZOOM_LEVEL: Double = 1.0
    const val MAX_ZOOM_LEVEL: Double = 21.0

    /** Fitting points close together stops short of the closest zoom. */
    private const val MAX_FIT_ZOOM_LEVEL: Double = 18.0
  }
}

/** Tells the compass which way the map's turned, as osmdroid's compass only knows the device's. */
private class MapRotationOrientationProvider(context: Context) : IOrientationProvider {
  private val display = context.safeGetDisplay()
  private var myOrientationConsumer: IOrientationConsumer? = null
  private var lastOrientation = 0f

  fun updateOrientation(orientation: Float) {
    lastOrientation = -(orientation + displayRotationToDegrees())
    myOrientationConsumer?.onOrientationChanged(lastOrientation, this)
  }

  private fun displayRotationToDegrees(): Float =
      when (display?.rotation) {
        Surface.ROTATION_0 -> 0f
        Surface.ROTATION_90 -> 90f
        Surface.ROTATION_180 -> 180f
        Surface.ROTATION_270 -> 270f
        else -> 0f
      }

  override fun startOrientationProvider(orientationConsumer: IOrientationConsumer?): Boolean {
    myOrientationConsumer = orientationConsumer
    return true
  }

  override fun stopOrientationProvider() {}

  override fun getLastKnownOrientation(): Float = lastOrientation

  override fun destroy() {}

  private fun Context.safeGetDisplay(): Display? =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display
      } else {
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).displays.firstOrNull()
      }
}
