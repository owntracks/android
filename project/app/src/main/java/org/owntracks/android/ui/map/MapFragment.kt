package org.owntracks.android.ui.map

import android.graphics.Bitmap
import android.location.Location
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.databinding.DataBindingUtil
import androidx.databinding.ViewDataBinding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.data.history.HistoryPoint
import org.owntracks.android.data.history.Track
import org.owntracks.android.data.repos.ContactsRepoChange
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.data.waypoints.WaypointsRepo
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.toLatLng
import org.owntracks.android.model.Contact
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.ContactImageBindingAdapter
import org.owntracks.android.ui.map.history.HistoryMarkers
import org.owntracks.android.ui.map.history.HistoryViewModel
import timber.log.Timber

abstract class MapFragment<V : ViewDataBinding>
internal constructor(
    private val contactImageBindingAdapter: ContactImageBindingAdapter,
    preferences: Preferences,
) : Fragment() {
  protected abstract val layout: Int
  protected lateinit var binding: V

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

  abstract fun addRegion(waypoint: WaypointModel)

  abstract fun deleteRegion(waypoint: WaypointModel)

  abstract fun updateRegion(waypoint: WaypointModel)

  abstract fun setMapLayerType(mapLayerStyle: MapLayerStyle)

  /** Replaces the track on the map, or takes it away if there's none. */
  abstract fun drawTrack(track: Track?)

  /** Moves the marker for where the contact was at the time that's selected. */
  abstract fun drawTrackCursor(point: HistoryPoint?)

  /** Moves the camera to show the whole track. */
  abstract fun fitTrack(track: Track)

  protected val historyMarkers by lazy {
    HistoryMarkers(resources, requireContext().getColor(R.color.OTPrimaryBlue))
  }

  /** Draws the history that's showing on a map that has only just become ready. */
  protected fun drawHistory() {
    val state = historyViewModel.uiState.value
    onTrackChanged(state?.track?.takeIf { it.points.isNotEmpty() })
    drawTrackCursor(state?.selected)
  }

  protected abstract val isMapReady: Boolean

  // The whole of the track is kept in view until the user moves the map, or picks another day
  private var isFollowingTrack = true
  private var shownDay: Pair<String, LocalDate>? = null

  private fun onTrackChanged(track: Track?) {
    if (!isMapReady) return
    val day = historyViewModel.uiState.value?.run { topic to date }
    if (day != shownDay) {
      shownDay = day
      isFollowingTrack = true
    }
    drawTrack(track)
    keepTrackInView(track)
  }

  /** Call when the space there is to show the map in has changed. */
  protected fun onViewportChanged() {
    if (isMapReady) keepTrackInView(historyViewModel.uiState.value?.track)
  }

  private fun keepTrackInView(track: Track?) {
    if (isFollowingTrack && track != null && track.points.isNotEmpty()) fitTrack(track)
  }

  protected fun drawAllContactsAndRegions() {
    viewModel.allContacts.values.toSet().run(::updateAllMarkers)
    //    viewModel.allWaypoints.toSet().run(::reDrawRegions)
  }

  protected val viewModel: MapViewModel by activityViewModels()
  protected val historyViewModel: HistoryViewModel by activityViewModels()

  /* Callback that's fired when a new location is observed */
  protected val onLocationObserved: (Location, () -> Unit) -> Unit =
      { location, additionalCallback ->
        preferences.ignoreInaccurateLocations.run {
          if (this > 0 && location.accuracy >= this) {
            Timber.d("Ignoring location with accuracy ${location.accuracy} >= $this")
            return@run
          }
        }
        viewModel.setCurrentBlueDotLocation(location.toLatLng())
        if (viewModel.viewMode == MapViewModel.ViewMode.Device) {
          updateCamera(location.toLatLng())
        }
        additionalCallback()
      }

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
    binding =
        DataBindingUtil.inflate<V>(inflater, layout, container, false).apply {
          lifecycleOwner = this@MapFragment.viewLifecycleOwner
        }

    // Here we set up all the flow collectors to react to the universe changing. Usually contacts
    // and waypoints coming and going.
    viewModel.apply {
      lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
          updateAllMarkers(allContacts.values.toSet())
          launch { mapCenter.collect { updateCamera(it) } }
          launch {
            contactUpdatedEvent.collect {
              when (it) {
                ContactsRepoChange.AllCleared -> {
                  updateAllMarkers(emptySet())
                }
                is ContactsRepoChange.ContactAdded -> {
                  updateMarkerForContact(it.contact)
                }
                is ContactsRepoChange.ContactLocationUpdated -> {
                  updateMarkerForContact(it.contact)
                  if (
                      viewMode == MapViewModel.ViewMode.Contact(true) &&
                          currentContact.value == it.contact
                  ) {
                    it.contact.latLng?.run(this@MapFragment::updateCamera)
                  }
                }
                is ContactsRepoChange.ContactCardUpdated -> {
                  updateMarkerForContact(it.contact)
                }
                is ContactsRepoChange.ContactRemoved -> {
                  removeMarkerFromMap(it.contact.id)
                }
              }
            }
          }
          launch { reDrawRegions(getAllWaypoints().toSet()) }
          launch {
            viewModel.waypointUpdatedEvent.collect {
              Timber.d("waypointUpdatedEvent $it")
              when (it) {
                is WaypointsRepo.WaypointOperation.Clear -> reDrawRegions(emptySet())
                is WaypointsRepo.WaypointOperation.Delete -> deleteRegion(it.waypoint)
                is WaypointsRepo.WaypointOperation.Insert -> addRegion(it.waypoint)
                is WaypointsRepo.WaypointOperation.Update -> updateRegion(it.waypoint)
                is WaypointsRepo.WaypointOperation.InsertMany -> it.waypoints.forEach(::addRegion)
              }
            }
          }
          launch { historyViewModel.track.collect(::onTrackChanged) }
          launch {
            historyViewModel.uiState
                .map { it?.selected }
                .distinctUntilChanged()
                .collect(::drawTrackCursor)
          }
          launch {
            historyViewModel.showOnMap.collect {
              isFollowingTrack = false
              updateCamera(it)
            }
          }
          launch { mapLayerStyle.collect { setMapLayerType(it) } }
        }
      }

      onMapReady()
    }
    return binding.root
  }

  private fun updateAllMarkers(contacts: Set<Contact>) {
    currentMarkersOnMap().subtract(contacts.map { it.id }.toSet()).forEach(::removeMarkerFromMap)
    contacts.forEach(::updateMarkerForContact)
  }

  private fun updateMarkerForContact(contact: Contact) {
    if (contact.latLng == null) {
      Timber.w("unable to update marker for $contact. no location")
      return
    }
    Timber.v("updating marker for contact: ${contact.id}")
    lifecycleScope.launch {
      contactImageBindingAdapter.run {
        updateMarkerOnMap(contact.id, contact.latLng!!, getBitmapFromCache(contact))
      }
      if (contact == viewModel.currentContact.value) {
        viewModel.refreshGeocodeForContact(contact)
      }
    }
  }

  fun onMapClick() {
    isFollowingTrack = false
    viewModel.onMapClick()
  }

  fun onMarkerClicked(id: String) {
    viewModel.onMarkerClick(id)
  }
}
