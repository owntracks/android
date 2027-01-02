package org.owntracks.android.ui.waypoint

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.owntracks.android.data.repos.LocationRepo
import org.owntracks.android.data.waypoints.WaypointModel
import org.owntracks.android.data.waypoints.WaypointsRepo
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.geofencing.Latitude
import org.owntracks.android.location.geofencing.Longitude
import org.owntracks.android.location.roundForDisplay
import timber.log.Timber

/** The waypoint form, as the user has typed it. */
data class WaypointUiState(
    val description: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val radius: String = "",
    /** Whether an existing waypoint is still loading, so the form can't be edited or saved. */
    val isLoading: Boolean = false,
    val isExistingWaypoint: Boolean = false,
) {
  val latitudeInvalid: Boolean
    get() = !isLoading && latitude.toDoubleOrNull() == null

  val longitudeInvalid: Boolean
    get() = !isLoading && longitude.toDoubleOrNull() == null

  val canSave: Boolean
    get() =
        !isLoading &&
            listOf(description, latitude, longitude, radius).none { it.isBlank() } &&
            !latitudeInvalid &&
            !longitudeInvalid

  val canDelete: Boolean
    get() = !isLoading && isExistingWaypoint
}

@HiltViewModel
class WaypointViewModel
@Inject
constructor(
    private val waypointsRepo: WaypointsRepo,
    locationRepo: LocationRepo,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
  /** The waypoint being edited: a new one, or the existing one once it has loaded. */
  private var waypoint: WaypointModel

  private val mutableUiState: MutableStateFlow<WaypointUiState>
  val uiState: StateFlow<WaypointUiState>

  init {
    val waypointId = savedStateHandle.get<Long>(WAYPOINT_ID)
    if (waypointId != null) {
      // Loading is async (it comes from Room). Until it completes the form is empty and locked,
      // so nothing shows or saves the device's location in place of the waypoint's (#2130).
      waypoint = WaypointModel(id = waypointId)
      mutableUiState =
          MutableStateFlow(WaypointUiState(isLoading = true, isExistingWaypoint = true))
      viewModelScope.launch {
        Timber.d("Loading waypoint $waypointId")
        val loaded = waypointsRepo.get(waypointId)
        if (loaded != null) {
          waypoint = loaded
          mutableUiState.value = loaded.toUiState()
        } else {
          Timber.w("Waypoint $waypointId not found in the repo")
          mutableUiState.update { it.copy(isLoading = false) }
        }
      }
    } else {
      val latitude = savedStateHandle.get<Double>(LATITUDE)
      val longitude = savedStateHandle.get<Double>(LONGITUDE)
      val location =
          if (latitude != null && longitude != null) {
            LatLng(latitude, longitude)
          } else {
            locationRepo.currentBlueDotOnMapLocation
          }
      waypoint =
          WaypointModel(
              geofenceLatitude = location?.latitude ?: Latitude(0.0),
              geofenceLongitude = location?.longitude ?: Longitude(0.0),
              geofenceRadius = 20,
          )
      mutableUiState = MutableStateFlow(waypoint.toUiState())
    }
    uiState = mutableUiState.asStateFlow()
  }

  fun setDescription(description: String) = mutableUiState.update {
    it.copy(description = description)
  }

  fun setLatitude(latitude: String) = mutableUiState.update { it.copy(latitude = latitude) }

  fun setLongitude(longitude: String) = mutableUiState.update { it.copy(longitude = longitude) }

  fun setRadius(radius: String) = mutableUiState.update { it.copy(radius = radius) }

  /** Saves the form to the waypoint, then calls [onSaved]. Does nothing if it can't be saved. */
  fun save(onSaved: () -> Unit) {
    val form = uiState.value
    if (!form.canSave) return
    viewModelScope.launch {
      waypointsRepo.insert(
          waypoint.apply {
            description = form.description
            geofenceLatitude = Latitude(form.latitude.toDouble())
            geofenceLongitude = Longitude(form.longitude.toDouble())
            geofenceRadius = form.radius.toIntOrNull() ?: 1
          },
      )
      onSaved()
    }
  }

  /** Deletes the waypoint, then calls [onDeleted]. */
  fun delete(onDeleted: () -> Unit) {
    if (!uiState.value.canDelete) return
    viewModelScope.launch {
      waypointsRepo.delete(waypoint)
      onDeleted()
    }
  }

  private fun WaypointModel.toUiState() =
      WaypointUiState(
          description = description,
          latitude = geofenceLatitude.value.roundForDisplay(),
          longitude = geofenceLongitude.value.roundForDisplay(),
          radius = geofenceRadius.toString(),
          isExistingWaypoint = id != 0L,
      )

  companion object {
    /** The intent extra holding the id of the waypoint to edit. Without it, a new one is made. */
    const val WAYPOINT_ID = "waypointId"

    /**
     * The intent extras holding where to put a new waypoint. Without them, it's where the device
     * is.
     */
    const val LATITUDE = "latitude"
    const val LONGITUDE = "longitude"
  }
}
