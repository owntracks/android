package org.owntracks.android.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.location.LatLng

abstract class MapFragment : Fragment() {
  /** Makes the view of the map this fragment shows, when its view is created. */
  protected abstract fun createMapView(context: Context): View

  abstract fun updateCamera(latLng: LatLng)

  abstract fun updateMarkerOnMap(id: String, latLng: LatLng, image: Bitmap)

  abstract fun removeMarkerFromMap(id: String)

  abstract fun currentMarkersOnMap(): Set<String>

  /**
   * Init map is called to initialize the given fragments implementation of the map. This needs to
   * take care of initializing the specific map implementation, setting the theme, drawing the
   * waypoints and the contacts on the map.
   */
  abstract fun initMap()

  abstract fun setMapViewportPadding(insets: Insets)

  abstract fun reDrawRegions(regions: Set<WaypointModel>)

  abstract fun setMapLayerType(mapLayerStyle: MapLayerStyle)

  protected fun drawAllContactsAndRegions() {
    updateAllMarkers(viewModel.contactMarkers.value)
  }

  protected val viewModel: MapViewModel by activityViewModels()

  protected fun getRegionColor(): Int {
    val typedValue = TypedValue()
    requireContext().theme.resolveAttribute(R.attr.colorRegion, typedValue, true)
    return typedValue.data
  }

  override fun onCreateView(
      inflater: LayoutInflater,
      container: ViewGroup?,
      savedInstanceState: Bundle?,
  ): View {
    val mapView =
        createMapView(inflater.context).apply {
          layoutParams =
              ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
              )
        }

    // Draw the contacts and regions as they are, and again whenever they change
    viewModel.apply {
      lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
          launch { mapCenter.collect { updateCamera(it) } }
          launch { contactMarkers.collect(::updateAllMarkers) }
          launch { regions.collect { reDrawRegions(it.toSet()) } }
          launch { mapLayerStyle.collect { setMapLayerType(it) } }
        }
      }

      onMapReady()
    }
    return mapView
  }

  private fun updateAllMarkers(markers: List<ContactMarker>) {
    currentMarkersOnMap().subtract(markers.map { it.id }.toSet()).forEach(::removeMarkerFromMap)
    markers.forEach { updateMarkerOnMap(it.id, it.latLng, it.image) }
  }

  fun onMapClick() {
    viewModel.onMapClick()
  }

  fun onMarkerClicked(id: String) {
    viewModel.onMarkerClick(id)
  }
}
