package org.owntracks.android.ui.map

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import com.adevinta.android.barista.interaction.BaristaClickInteractions.clickBack
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.addWaypoint
import org.owntracks.android.testutils.clickOnDialogOption
import org.owntracks.android.testutils.clickOnPreference
import org.owntracks.android.testutils.di.setLocation
import org.owntracks.android.testutils.grantMapActivityPermissions
import org.owntracks.android.testutils.setNotFirstStartPreferences

@MediumTest
@HiltAndroidTest
// @JustThisTestPlease
class CommonMapActivityTests : TestWithAnActivity<MapActivity>(false) {

  @Test
  fun monitoring_mode_button_shows_dialog_and_allows_us_to_select_quiet_mode() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()
    mapNode(MapTestTags.MONITORING_MODE).performClick()

    MonitoringMode.entries.forEach {
      composeRule.onNodeWithText(app.getString(it.optionTitle)).assertIsDisplayed()
    }
    composeRule.onNodeWithText(app.getString(MonitoringMode.Quiet.optionTitle)).performClick()
    assertMonitoringMode(MonitoringMode.Quiet)
  }

  @Test
  fun monitoring_mode_button_shows_dialog_and_allows_us_to_select_manual_mode() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()
    mapNode(MapTestTags.MONITORING_MODE).performClick()

    MonitoringMode.entries.forEach {
      composeRule.onNodeWithText(app.getString(it.optionTitle)).assertIsDisplayed()
    }
    composeRule.onNodeWithText(app.getString(MonitoringMode.Manual.optionTitle)).performClick()
    assertMonitoringMode(MonitoringMode.Manual)
  }

  @Test
  fun monitoring_mode_button_shows_dialog_and_allows_us_to_select_significant_mode() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()
    mapNode(MapTestTags.MONITORING_MODE).performClick()

    MonitoringMode.entries.forEach {
      composeRule.onNodeWithText(app.getString(it.optionTitle)).assertIsDisplayed()
    }
    composeRule.onNodeWithText(app.getString(MonitoringMode.Significant.optionTitle)).performClick()
    assertMonitoringMode(MonitoringMode.Significant)
  }

  @Test
  fun monitoring_mode_button_shows_dialog_and_allows_us_to_select_move_mode() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()
    mapNode(MapTestTags.MONITORING_MODE).performClick()

    MonitoringMode.entries.forEach {
      composeRule.onNodeWithText(app.getString(it.optionTitle)).assertIsDisplayed()
    }
    composeRule.onNodeWithText(app.getString(MonitoringMode.Move.optionTitle)).performClick()
    assertMonitoringMode(MonitoringMode.Move)
  }

  @Test
  fun map_can_switch_to_night_mode() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()
    drawerItem(R.string.title_activity_preferences).assertIsNotDisplayed()

    openNavigationDrawer()

    drawerItem(R.string.title_activity_preferences).assertIsDisplayed().assertIsEnabled()

    clickOnDrawerItem(R.string.title_activity_preferences)

    composeRule.clickOnPreference(R.string.preferencesTheme)

    composeRule.clickOnDialogOption("Always in dark theme")

    navigateViaDrawer(R.string.title_activity_map)
    mapNode(MapTestTags.MAP).assertIsDisplayed()
  }

  @Test
  fun regions_can_be_drawn_on_map() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()

    reportLocationFromMap(mockLocationIdlingResource) {
      mockLocationProviderClient.setLocation(51.0, 0.0)
    }

    navigateViaDrawer(R.string.title_activity_waypoints)

    composeRule.addWaypoint("testwaypoint", "51.0", "0", "250")

    navigateViaDrawer(R.string.title_activity_preferences)
    composeRule.clickOnPreference(R.string.preferencesMap)
    composeRule.clickOnPreference(R.string.preferencesShowWaypointsOnMap)
    // The drawer is on the top-level preferences
    clickBack()
    navigateViaDrawer(R.string.title_activity_map)
    mapNode(MapTestTags.MAP).assertIsDisplayed()
  }
}
