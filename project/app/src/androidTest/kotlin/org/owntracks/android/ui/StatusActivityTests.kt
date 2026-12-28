package org.owntracks.android.ui

import android.app.Activity.RESULT_OK
import android.app.Instrumentation
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.filters.MediumTest
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.hamcrest.Matchers.allOf
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.ui.status.StatusActivity

@MediumTest
@HiltAndroidTest
class StatusActivityTests : TestWithAnActivity<StatusActivity>() {
  @get:Rule(order = 0) override var hiltRule = HiltAndroidRule(this)

  private fun string(id: Int) = baristaRule.activityTestRule.activity.getString(id)

  @Test
  fun status_activity_shows_endpoint_state() {
    composeRule.onNodeWithText(string(R.string.status_endpoint_state_hint)).assertIsDisplayed()
  }

  @Test
  fun status_activity_shows_logs_launcher() {
    composeRule.onNodeWithText(string(R.string.viewLogs)).performScrollTo().assertIsDisplayed()
  }

  @Test
  fun when_clicking_battery_optimization_whitelist_then_dialog_is_shown() {
    composeRule
        .onNodeWithText(string(R.string.status_battery_optimization_whitelisted_hint))
        .performScrollTo()
        .assertIsDisplayed()
        .performClick()
    composeRule
        .onNodeWithText(string(R.string.batteryOptimizationWhitelistDialogTitle))
        .assertIsDisplayed()
    composeRule
        .onNodeWithText(string(R.string.batteryOptimizationWhitelistDialogMessage))
        .assertIsDisplayed()
    composeRule
        .onNodeWithText(string(R.string.batteryOptimizationWhitelistDialogButtonLabel))
        .assertIsDisplayed()
  }

  @Test
  fun permissions_list_notifications_and_open_their_settings() {
    composeRule.onNodeWithText(string(R.string.statusSectionPermissions)).assertIsDisplayed()
    val matcher =
        allOf(
            hasAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS),
            hasExtra(Settings.EXTRA_APP_PACKAGE, app.packageName),
        )
    intending(matcher).respondWith(Instrumentation.ActivityResult(RESULT_OK, null))
    composeRule
        .onNodeWithText(string(R.string.welcome_notification_permission_title))
        .performScrollTo()
        .assertIsDisplayed()
        .performClick()
    intended(matcher)
  }

  @Test
  fun the_navigation_drawer_lists_every_destination() {
    composeRule.onNodeWithContentDescription(string(R.string.navigation_drawer_open)).performClick()
    // Match the drawer items by their click action: "Status" is also the screen's title.
    DrawerDestination.entries.forEach {
      composeRule.onNode(hasText(string(it.title)) and hasClickAction()).assertIsDisplayed()
    }
    composeRule
        .onNode(hasText(string(R.string.title_activity_status)) and hasClickAction())
        .assertIsSelected()
  }
}
