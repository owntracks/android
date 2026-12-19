package org.owntracks.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.filters.MediumTest
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.ui.status.StatusActivity

@MediumTest
@HiltAndroidTest
class StatusActivityTests : TestWithAnActivity<StatusActivity>() {
  @get:Rule(order = 0) override var hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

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
