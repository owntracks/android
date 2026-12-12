package org.owntracks.android.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.espresso.Espresso.pressBack
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.WelcomeFlow
import org.owntracks.android.testutils.getCurrentActivity
import org.owntracks.android.testutils.waitUntilTrue
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.preferences.PreferencesActivity
import org.owntracks.android.ui.welcome.WelcomeActivity

@MediumTest
@HiltAndroidTest
class WelcomeActivityTests : TestWithAnActivity<WelcomeActivity>() {
  @get:Rule(order = 0) override var hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

  private val welcome by lazy { WelcomeFlow(composeRule) }

  @Test
  fun welcome_activity_starts_with_intro_fragment() {
    welcome.assertHeading(R.string.welcome_heading)
    welcome.assertShown(R.string.welcome_description)
    welcome.assertNextShown()
  }

  @Test
  fun welcome_activity_shows_connection_setup_details() {
    welcome.clickNext()
    welcome.assertHeading(R.string.welcome_connection_setup_title)
    welcome.assertShown(R.string.welcome_connection_setup_description)
    welcome.assertNextShown()
  }

  @SdkSuppress(minSdkVersion = 34)
  @Test
  fun welcome_activity_starts_the_map_activity_when_done() {
    goToFinishPage()
    welcome.clickDone()
    waitUntilTrue { getCurrentActivity() is MapActivity }
  }

  @SdkSuppress(minSdkVersion = 34)
  @Test
  fun going_back_from_preferences_returns_to_the_finish_page() {
    goToFinishPage()
    welcome.click(R.string.welcome_finish_open_preferences_button_label)
    waitUntilTrue { getCurrentActivity() is PreferencesActivity }
    pressBack()
    welcome.assertHeading(R.string.done_heading)
    welcome.clickDone()
    waitUntilTrue { getCurrentActivity() is MapActivity }
  }

  private fun goToFinishPage() {
    welcome.clickNext() // Intro
    welcome.clickNext() // Connection setup
    welcome.grantLocationPermissionIfNeeded()
    welcome.clickNext()
    welcome.grantNotificationPermissionIfNeeded()
    welcome.clickNext()
  }

  @SdkSuppress(minSdkVersion = 29)
  @Test
  fun welcome_activity_prompts_for_background_location_permission() {
    welcome.clickNext()
    welcome.clickNext()

    welcome.assertShown(R.string.welcome_location_permission_description)
    welcome.grantLocationPermissionIfNeeded()

    welcome.assertNextShown()
    welcome.assertShown(R.string.welcome_background_location_permission_request)
  }

  @SdkSuppress(maxSdkVersion = 28)
  @Test
  fun welcome_activity_doesnt_prompt_for_background_location_permission() {
    welcome.clickNext()
    welcome.clickNext()

    welcome.assertShown(R.string.welcome_location_permission_description)
    welcome.grantLocationPermissionIfNeeded()

    welcome.assertNextShown()
    welcome.assertNotShown(R.string.welcome_background_location_permission_request)
  }

  @SdkSuppress(minSdkVersion = 34)
  @Test
  fun welcome_activity_displays_correct_fragments_with_notification_permissions() {
    welcome.assertHeading(R.string.welcome_heading)
    welcome.clickNext()

    welcome.assertHeading(R.string.welcome_connection_setup_title)
    welcome.assertShown(R.string.welcome_connection_setup_description)
    welcome.clickNext()

    welcome.assertShown(R.string.welcome_location_permission_description)
    welcome.grantLocationPermissionIfNeeded()
    welcome.assertShown(R.string.welcome_background_location_permission_request)
    welcome.clickNext()

    welcome.assertShown(R.string.welcome_notification_permission_description)
    welcome.grantNotificationPermissionIfNeeded()
    welcome.clickNext()

    welcome.assertHeading(R.string.done_heading)
    welcome.assertShown(R.string.enjoy_description)
    welcome.assertShown(R.string.welcome_finish_open_preferences_button_label)
    welcome.assertDoneShown()
  }

  @Test
  fun welcome_activity_can_be_swiped_back_to_start() {
    welcome.clickNext()
    pressBack()
    welcome.assertHeading(R.string.welcome_heading)
  }
}
