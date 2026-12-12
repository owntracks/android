package org.owntracks.android.ui.welcome

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.owntracks.android.R
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.RequirementsChecker

internal class WelcomeViewModelTest {
  private class FakeRequirementsChecker : RequirementsChecker {
    var location = false
    var backgroundLocation = false
    var notifications = false

    override fun hasLocationPermissions() = location

    override fun hasBackgroundLocationPermission() = backgroundLocation

    override fun isLocationServiceEnabled() = true

    override fun isPlayServicesCheckPassed() = true

    override fun hasNotificationPermissions() = notifications
  }

  private class FakePlayServicesChecker(var status: PlayServicesStatus) : PlayServicesChecker {
    override fun status() = status

    override fun showResolution(activity: Activity) = false
  }

  private val preferences = Preferences(InMemoryPreferencesStore(), mock())
  private val requirements = FakeRequirementsChecker()
  private val playServices = FakePlayServicesChecker(PlayServicesStatus(available = true))

  private fun viewModel() = WelcomeViewModel(preferences, requirements, playServices)

  private fun WelcomeViewModel.goTo(page: WelcomePage) {
    while (uiState.value.currentPage != page) {
      val before = uiState.value.currentPageIndex
      nextPage()
      check(uiState.value.currentPageIndex != before) { "Stuck on ${uiState.value.currentPage}" }
    }
  }

  // The unit tests' android.jar reports SDK 0, so there's no notification page.
  @Test
  fun `given Play Services is available, when starting, then the pages skip it`() {
    assertEquals(
        listOf(
            WelcomePage.INTRO,
            WelcomePage.CONNECTION_SETUP,
            WelcomePage.LOCATION_PERMISSION,
            WelcomePage.FINISH,
        ),
        viewModel().uiState.value.pages,
    )
  }

  @Test
  fun `given Play Services needs fixing, when starting, then its page comes before the finish page`() {
    playServices.status = PlayServicesStatus(available = false)
    assertEquals(
        listOf(WelcomePage.PLAY_SERVICES, WelcomePage.FINISH),
        viewModel().uiState.value.pages.takeLast(2),
    )
  }

  @Test
  fun `given Android 13, when listing pages, then the notification page follows the location page`() {
    assertEquals(
        listOf(
            WelcomePage.INTRO,
            WelcomePage.CONNECTION_SETUP,
            WelcomePage.LOCATION_PERMISSION,
            WelcomePage.NOTIFICATION_PERMISSION,
            WelcomePage.FINISH,
        ),
        welcomePages(sdkInt = 33, playServicesAvailable = true),
    )
  }

  @Test
  fun `given no location permission, when on the location page, then the user can't move on`() {
    val viewModel = viewModel()
    viewModel.goTo(WelcomePage.LOCATION_PERMISSION)
    assertFalse(viewModel.uiState.value.canProceed)
    assertEquals(LocationAccess.NONE, viewModel.uiState.value.locationAccess)
    viewModel.nextPage()
    assertEquals(WelcomePage.LOCATION_PERMISSION, viewModel.uiState.value.currentPage)
  }

  @Test
  fun `given the location page, when the permission is granted, then the user can move on`() {
    val viewModel = viewModel()
    viewModel.goTo(WelcomePage.LOCATION_PERMISSION)
    requirements.location = true
    viewModel.onLocationPermissionResult(granted = true)
    assertTrue(viewModel.uiState.value.canProceed)
    assertEquals(LocationAccess.FOREGROUND_ONLY, viewModel.uiState.value.locationAccess)
    assertFalse(preferences.userDeclinedEnableLocationPermissions)
  }

  @Test
  fun `given the location page, when the permission is declined, then the user can still move on`() {
    val viewModel = viewModel()
    viewModel.goTo(WelcomePage.LOCATION_PERMISSION)
    viewModel.onLocationPermissionResult(granted = false)
    assertTrue(viewModel.uiState.value.canProceed)
    assertTrue(preferences.userDeclinedEnableLocationPermissions)
  }

  @Test
  fun `given a permission granted in settings, when refreshing, then the state shows it`() {
    val viewModel = viewModel()
    requirements.location = true
    requirements.backgroundLocation = true
    requirements.notifications = true
    viewModel.refresh()
    assertEquals(LocationAccess.FOREGROUND_AND_BACKGROUND, viewModel.uiState.value.locationAccess)
    assertTrue(viewModel.uiState.value.notificationPermissionGranted)
  }

  @Test
  fun `given a declined background permission, when the result arrives, then it's remembered`() {
    val viewModel = viewModel()
    viewModel.onBackgroundLocationPermissionResult(granted = false)
    assertTrue(preferences.userDeclinedEnableBackgroundLocationPermissions)
  }

  @Test
  fun `given a declined notification permission, when the result arrives, then it's remembered`() {
    val viewModel = viewModel()
    viewModel.onNotificationPermissionResult(granted = false)
    assertTrue(preferences.userDeclinedEnableNotificationPermissions)
  }

  @Test
  fun `given Play Services needs fixing, when on its page, then the user can move on only once fixed`() {
    playServices.status =
        PlayServicesStatus(
            available = false,
            fixAvailable = true,
            message = R.string.play_services_update_required,
        )
    requirements.location = true
    val viewModel = viewModel()
    viewModel.goTo(WelcomePage.PLAY_SERVICES)
    assertFalse(viewModel.uiState.value.canProceed)
    assertTrue(viewModel.uiState.value.playServices.fixAvailable)
    playServices.status =
        PlayServicesStatus(available = true, message = R.string.play_services_now_available)
    viewModel.refresh()
    assertTrue(viewModel.uiState.value.canProceed)
  }

  @Test
  fun `given setup isn't completed, when reaching the finish page, then it is`() {
    requirements.location = true
    val viewModel = viewModel()
    assertFalse(preferences.setupCompleted)
    viewModel.goTo(WelcomePage.FINISH)
    assertTrue(preferences.setupCompleted)
    assertFalse(viewModel.uiState.value.canProceed)
  }

  @Test
  fun `given a later page, when going back, then the previous page is shown`() {
    val viewModel = viewModel()
    viewModel.nextPage()
    viewModel.previousPage()
    assertEquals(WelcomePage.INTRO, viewModel.uiState.value.currentPage)
    viewModel.previousPage()
    assertEquals(WelcomePage.INTRO, viewModel.uiState.value.currentPage)
  }
}
