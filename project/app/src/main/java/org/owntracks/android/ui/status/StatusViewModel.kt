package org.owntracks.android.ui.status

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Application
import android.content.Context
import android.location.Location
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.PermissionChecker
import androidx.core.content.PermissionChecker.PERMISSION_DENIED
import androidx.core.content.PermissionChecker.PERMISSION_GRANTED
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.owntracks.android.R
import org.owntracks.android.data.EndpointStatus
import org.owntracks.android.data.repos.EndpointStateRepo
import org.owntracks.android.data.repos.LocationRepo

@HiltViewModel
class StatusViewModel
@Inject
constructor(
    application: Application,
    endpointStateRepo: EndpointStateRepo,
    locationRepo: LocationRepo,
) : AndroidViewModel(application) {
  private val powerManager =
      (getApplication<Application>().applicationContext.getSystemService(Context.POWER_SERVICE)
          as PowerManager)
  private val dozeWhitelisted = MutableStateFlow(false)

  private val mutableLocationPermissions =
      MutableStateFlow(R.string.statusLocationPermissionsUnknown)

  private val notificationsEnabled = MutableStateFlow(areNotificationsEnabled())

  val uiState: StateFlow<StatusUiState> =
      combine(
              endpointStateRepo.endpointState,
              endpointStateRepo.endpointQueueLength,
              locationRepo.currentPublishedLocation,
              endpointStateRepo.serviceStartedDate,
              dozeWhitelisted,
              mutableLocationPermissions,
              notificationsEnabled,
          ) { values ->
            @Suppress("UNCHECKED_CAST")
            StatusUiState(
                endpointStatus = values[0] as EndpointStatus,
                queueLength = values[1] as Int,
                lastLocationTime = (values[2] as Location?)?.time?.takeIf { it != 0L },
                serviceStarted = values[3] as Instant?,
                batteryOptimizationExempt = values[4] as Boolean,
                locationPermissions = values[5] as Int,
                notificationsEnabled = values[6] as Boolean,
            )
          }
          .stateIn(
              viewModelScope,
              SharingStarted.WhileSubscribed(5_000),
              StatusUiState(
                  endpointStatus = endpointStateRepo.endpointState.value,
                  queueLength = endpointStateRepo.endpointQueueLength.value,
                  lastLocationTime =
                      locationRepo.currentPublishedLocation.value?.time?.takeIf { it != 0L },
                  serviceStarted = endpointStateRepo.serviceStartedDate.value,
                  batteryOptimizationExempt = dozeWhitelisted.value,
                  locationPermissions = mutableLocationPermissions.value,
                  notificationsEnabled = notificationsEnabled.value,
              ),
          )

  fun refreshLocationPermissions() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val permissions =
              listOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION).map {
                PermissionChecker.checkSelfPermission(getApplication(), it)
              }
          when (permissions) {
            listOf(PERMISSION_DENIED, PERMISSION_DENIED, PERMISSION_DENIED) ->
                R.string.statusLocationPermissionsNone
            listOf(PERMISSION_GRANTED, PERMISSION_DENIED, PERMISSION_DENIED) ->
                R.string.statusLocationPermissionsCoarseForeground
            listOf(PERMISSION_GRANTED, PERMISSION_GRANTED, PERMISSION_DENIED) ->
                R.string.statusLocationPermissionsFineForeground
            listOf(PERMISSION_GRANTED, PERMISSION_DENIED, PERMISSION_GRANTED) ->
                R.string.statusLocationPermissionsCoarseBackground
            listOf(PERMISSION_GRANTED, PERMISSION_GRANTED, PERMISSION_GRANTED) ->
                R.string.statusLocationPermissionsFineBackground
            else -> R.string.statusLocationPermissionsUnknown
          }
        } else {
          val permissions =
              listOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION).map {
                PermissionChecker.checkSelfPermission(getApplication(), it)
              }
          when (permissions) {
            listOf(PERMISSION_DENIED, PERMISSION_DENIED) -> R.string.statusLocationPermissionsNone
            listOf(PERMISSION_GRANTED, PERMISSION_DENIED) ->
                R.string.statusLocationPermissionsCoarseForeground
            listOf(PERMISSION_GRANTED, PERMISSION_GRANTED) ->
                R.string.statusLocationPermissionsFineForeground
            else -> R.string.statusLocationPermissionsUnknown
          }
        }
        .run { mutableLocationPermissions.value = this }
  }

  /**
   * Whether the app may show notifications: on Android 13 and later its notification permission,
   * and on any version, whether the user has turned its notifications off.
   */
  fun refreshNotificationsEnabled() {
    notificationsEnabled.value = areNotificationsEnabled()
  }

  private fun areNotificationsEnabled(): Boolean =
      NotificationManagerCompat.from(getApplication<Application>()).areNotificationsEnabled()

  fun refreshDozeModeWhitelisted() {
    dozeWhitelisted.value = isIgnoringBatteryOptimizations()
  }

  private fun isIgnoringBatteryOptimizations(): Boolean {
    return powerManager.isIgnoringBatteryOptimizations(
        getApplication<Application>().applicationContext.packageName,
    )
  }
}
