package org.owntracks.android.ui.welcome

import android.os.Build
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.RequirementsChecker

enum class WelcomePage {
  INTRO,
  CONNECTION_SETUP,
  LOCATION_PERMISSION,
  NOTIFICATION_PERMISSION,
  PLAY_SERVICES,
  FINISH,
}

/** How much location access the app has. */
enum class LocationAccess {
  NONE,
  FOREGROUND_ONLY,
  FOREGROUND_AND_BACKGROUND,
}

/** What the welcome flow shows. */
data class WelcomeUiState(
    val pages: List<WelcomePage>,
    val currentPageIndex: Int = 0,
    val locationAccess: LocationAccess = LocationAccess.NONE,
    val notificationPermissionGranted: Boolean = false,
    val playServices: PlayServicesStatus = PlayServicesStatus(available = true),
    /** Whether the user can move on from the current page. */
    val canProceed: Boolean = true,
) {
  val currentPage: WelcomePage
    get() = pages[currentPageIndex]
}

/**
 * The pages to show: the notification permission page only where that permission exists (Android
 * 13+), and the Play Services page only when Play Services needs fixing.
 */
internal fun welcomePages(sdkInt: Int, playServicesAvailable: Boolean): List<WelcomePage> =
    WelcomePage.entries.filter {
      when (it) {
        WelcomePage.NOTIFICATION_PERMISSION -> sdkInt >= Build.VERSION_CODES.TIRAMISU
        WelcomePage.PLAY_SERVICES -> !playServicesAvailable
        else -> true
      }
    }

@HiltViewModel
class WelcomeViewModel
@Inject
constructor(
    private val preferences: Preferences,
    private val requirementsChecker: RequirementsChecker,
    private val playServicesChecker: PlayServicesChecker,
) : ViewModel() {
  private val pages = welcomePages(Build.VERSION.SDK_INT, playServicesChecker.status().available)

  private val mutableUiState = MutableStateFlow(stateAt(0))
  val uiState: StateFlow<WelcomeUiState> = mutableUiState.asStateFlow()

  /**
   * Re-reads permissions and Play Services, which can change while the app is in the background.
   */
  fun refresh() {
    mutableUiState.value = stateAt(uiState.value.currentPageIndex)
  }

  fun nextPage() {
    if (uiState.value.canProceed) moveToPage(uiState.value.currentPageIndex + 1)
  }

  fun previousPage() {
    moveToPage(uiState.value.currentPageIndex - 1)
  }

  fun onLocationPermissionResult(granted: Boolean) {
    preferences.userDeclinedEnableLocationPermissions = !granted
    refresh()
  }

  fun onBackgroundLocationPermissionResult(granted: Boolean) {
    preferences.userDeclinedEnableBackgroundLocationPermissions = !granted
    refresh()
  }

  fun onNotificationPermissionResult(granted: Boolean) {
    preferences.userDeclinedEnableNotificationPermissions = !granted
    refresh()
  }

  private fun moveToPage(index: Int) {
    val page = index.coerceIn(pages.indices)
    // Reaching the end is enough: the user has seen every step.
    if (pages[page] == WelcomePage.FINISH) preferences.setupCompleted = true
    mutableUiState.value = stateAt(page)
  }

  private fun stateAt(pageIndex: Int): WelcomeUiState {
    val hasLocation = requirementsChecker.hasLocationPermissions()
    val hasNotifications = requirementsChecker.hasNotificationPermissions()
    val playServices = playServicesChecker.status()
    // A permission the user turned down doesn't stop them carrying on.
    val canProceed =
        when (pages[pageIndex]) {
          WelcomePage.LOCATION_PERMISSION ->
              hasLocation || preferences.userDeclinedEnableLocationPermissions
          WelcomePage.NOTIFICATION_PERMISSION ->
              hasNotifications || preferences.userDeclinedEnableNotificationPermissions
          WelcomePage.PLAY_SERVICES -> playServices.available
          WelcomePage.FINISH -> false
          else -> true
        }
    return WelcomeUiState(
        pages = pages,
        currentPageIndex = pageIndex,
        locationAccess =
            when {
              !hasLocation -> LocationAccess.NONE
              !requirementsChecker.hasBackgroundLocationPermission() ->
                  LocationAccess.FOREGROUND_ONLY
              else -> LocationAccess.FOREGROUND_AND_BACKGROUND
            },
        notificationPermissionGranted = hasNotifications,
        playServices = playServices,
        canProceed = canProceed,
    )
  }
}
