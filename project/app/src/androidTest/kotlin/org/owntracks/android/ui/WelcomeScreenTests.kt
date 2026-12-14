package org.owntracks.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.R
import org.owntracks.android.testutils.WelcomeFlow
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.welcome.LocationAccess
import org.owntracks.android.ui.welcome.PlayServicesStatus
import org.owntracks.android.ui.welcome.WelcomeActions
import org.owntracks.android.ui.welcome.WelcomePage
import org.owntracks.android.ui.welcome.WelcomeScreen
import org.owntracks.android.ui.welcome.WelcomeTestTags
import org.owntracks.android.ui.welcome.WelcomeUiState

@SmallTest
@RunWith(AndroidJUnit4::class)
class WelcomeScreenTests {
  @get:Rule val composeRule = createComposeRule()

  private val welcome = WelcomeFlow(composeRule)

  private val pages = WelcomePage.entries.toList()

  private fun stateOn(page: WelcomePage, canProceed: Boolean = true) =
      WelcomeUiState(pages = pages, currentPageIndex = pages.indexOf(page), canProceed = canProceed)

  private fun setContent(uiState: WelcomeUiState, actions: WelcomeActions = WelcomeActions()) {
    composeRule.setContent { OwnTracksTheme { WelcomeScreen(uiState, actions) } }
  }

  @Test
  fun given_the_intro_page_when_shown_then_it_offers_next() {
    var next = false
    setContent(stateOn(WelcomePage.INTRO), WelcomeActions(onNext = { next = true }))
    welcome.assertHeading(R.string.welcome_heading)
    welcome.clickNext()
    assertTrue(next)
  }

  @Test
  fun given_the_user_cannot_move_on_when_shown_then_there_is_no_next() {
    setContent(stateOn(WelcomePage.LOCATION_PERMISSION, canProceed = false))
    composeRule.onAllNodesWithTag(WelcomeTestTags.NEXT).assertCountEquals(0)
  }

  @Test
  fun given_no_location_access_when_requesting_then_the_location_permission_is_asked_for() {
    var requested = false
    setContent(
        stateOn(WelcomePage.LOCATION_PERMISSION, canProceed = false),
        WelcomeActions(onRequestLocationPermission = { requested = true }),
    )
    welcome.clickTag(WelcomeTestTags.LOCATION_PERMISSION_REQUEST)
    assertTrue(requested)
    welcome.assertNotShown(R.string.welcome_background_location_permission_request)
  }

  @Test
  fun given_foreground_location_access_when_requesting_then_background_access_is_asked_for() {
    var requested = false
    setContent(
        stateOn(WelcomePage.LOCATION_PERMISSION)
            .copy(locationAccess = LocationAccess.FOREGROUND_ONLY),
        WelcomeActions(onRequestBackgroundLocationPermission = { requested = true }),
    )
    welcome.assertTagNotShown(WelcomeTestTags.LOCATION_PERMISSION_REQUEST)
    welcome.click(R.string.welcome_background_location_permission_request)
    assertTrue(requested)
  }

  @Test
  fun given_full_location_access_when_shown_then_it_says_so_with_no_request() {
    setContent(
        stateOn(WelcomePage.LOCATION_PERMISSION)
            .copy(locationAccess = LocationAccess.FOREGROUND_AND_BACKGROUND),
    )
    welcome.assertShown(R.string.welcome_location_permission_granted)
    welcome.assertTagNotShown(WelcomeTestTags.LOCATION_PERMISSION_REQUEST)
    welcome.assertNotShown(R.string.welcome_background_location_permission_request)
  }

  @Test
  fun given_notifications_granted_when_shown_then_it_says_so_with_no_request() {
    setContent(
        stateOn(WelcomePage.NOTIFICATION_PERMISSION).copy(notificationPermissionGranted = true),
    )
    welcome.assertShown(R.string.welcome_notification_permission_granted)
    welcome.assertTagNotShown(WelcomeTestTags.NOTIFICATION_PERMISSION_REQUEST)
  }

  @Test
  fun given_no_browser_when_learning_more_then_the_user_is_told() {
    setContent(stateOn(WelcomePage.CONNECTION_SETUP), WelcomeActions(onLearnMore = { false }))
    welcome.click(R.string.welcome_connection_setup_learn_more_button_label)
    welcome.assertShown(R.string.noBrowserInstalled)
  }

  @Test
  fun given_play_services_with_no_fix_dialog_when_fixing_then_the_user_is_told() {
    setContent(
        stateOn(WelcomePage.PLAY_SERVICES, canProceed = false)
            .copy(
                playServices =
                    PlayServicesStatus(
                        available = false,
                        fixAvailable = true,
                        message = R.string.play_services_update_required,
                    ),
            ),
        WelcomeActions(onFixPlayServices = { false }),
    )
    welcome.assertShown(R.string.play_services_update_required)
    welcome.click(R.string.welcomeFixIssue)
    welcome.assertShown(R.string.play_services_not_available)
  }

  @Test
  fun given_play_services_with_no_fix_when_shown_then_there_is_no_fix_button() {
    setContent(
        stateOn(WelcomePage.PLAY_SERVICES, canProceed = false)
            .copy(playServices = PlayServicesStatus(available = false, fixAvailable = false)),
    )
    welcome.assertNotShown(R.string.welcomeFixIssue)
  }

  @Test
  fun given_the_finish_page_when_shown_then_it_offers_done_and_preferences() {
    var done = false
    var preferences = false
    setContent(
        stateOn(WelcomePage.FINISH, canProceed = false),
        WelcomeActions(onDone = { done = true }, onOpenPreferences = { preferences = true }),
    )
    composeRule.onAllNodesWithTag(WelcomeTestTags.NEXT).assertCountEquals(0)
    welcome.click(R.string.welcome_finish_open_preferences_button_label)
    welcome.clickDone()
    assertTrue(preferences)
    assertTrue(done)
  }

  @Test
  fun given_a_new_current_page_when_the_state_changes_then_that_page_is_shown() {
    var uiState by mutableStateOf(stateOn(WelcomePage.INTRO))
    composeRule.setContent { OwnTracksTheme { WelcomeScreen(uiState, WelcomeActions()) } }
    uiState = stateOn(WelcomePage.CONNECTION_SETUP)
    welcome.assertHeading(R.string.welcome_connection_setup_title)
  }

  @Test
  fun given_a_later_page_when_pressing_back_then_it_goes_back() {
    var back = false
    setContent(stateOn(WelcomePage.CONNECTION_SETUP), WelcomeActions(onBack = { back = true }))
    composeRule.waitForIdle()
    pressBack()
    assertTrue(back)
  }
}
