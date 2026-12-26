package org.owntracks.android.ui

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.adevinta.android.barista.interaction.BaristaClickInteractions.clickOn
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.TestWithAnMQTTBroker
import org.owntracks.android.testutils.TestWithAnMQTTBrokerImpl
import org.owntracks.android.testutils.WaypointEditor
import org.owntracks.android.testutils.addWaypoint
import org.owntracks.android.testutils.getText
import org.owntracks.android.testutils.grantNotificationAndForegroundPermissions
import org.owntracks.android.testutils.waitUntilTextShown
import org.owntracks.android.testutils.waitUntilWaypointShows
import org.owntracks.android.testutils.waitUntilWaypointsShown
import org.owntracks.android.ui.waypoint.WaypointTestTags
import org.owntracks.android.ui.waypoints.WaypointsActivity
import org.owntracks.android.ui.waypoints.WaypointsTestTags

@OptIn(ExperimentalUnsignedTypes::class)
@MediumTest
@HiltAndroidTest
class WaypointsActivityTests :
    TestWithAnActivity<WaypointsActivity>(), TestWithAnMQTTBroker by TestWithAnMQTTBrokerImpl() {

  private val editor by lazy { WaypointEditor(composeRule) }

  private fun string(@StringRes id: Int) =
      InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

  @Before
  fun grantPermissions() {
    grantNotificationAndForegroundPermissions()
  }

  @Test
  fun initial_regions_activity_is_empty() {
    composeRule.waitUntilTextShown(R.string.waypointListPlaceholder)
    composeRule.onNodeWithContentDescription(string(R.string.addWaypoint)).assertIsDisplayed()
  }

  private fun addWaypoint(
      waypointName: String,
      latitude: Double,
      longitude: Double,
      radius: Int,
      expectedLatitude: Double = latitude,
      expectedLongitude: Double = longitude,
  ) {
    composeRule.addWaypoint(
        waypointName,
        latitude.toString(),
        longitude.toString(),
        radius.toString(),
    )

    composeRule.waitUntilWaypointShows(0, waypointName)
    composeRule.onNodeWithTag(WaypointsTestTags.ROW_PREFIX + 0).performClick()

    editor.assertField(WaypointTestTags.DESCRIPTION, waypointName)
    editor.assertField(WaypointTestTags.LATITUDE, expectedLatitude.toString())
    editor.assertField(WaypointTestTags.LONGITUDE, expectedLongitude.toString())
    editor.assertField(WaypointTestTags.RADIUS, radius.toString())
  }

  @Test
  fun when_adding_a_waypoint_then_the_waypoint_is_shown() {
    val waypointName = "test waypoint"
    val latitude = 51.123
    val longitude = 0.456
    val radius = 159
    addWaypoint(waypointName, latitude, longitude, radius)
  }

  @Test
  fun when_adding_a_waypoint_with_negative_longitude_then_the_waypoint_is_shown() {
    val waypointName = "test waypoint"
    val latitude = 51.123
    val longitude = -0.456
    val radius = 159
    addWaypoint(waypointName, latitude, longitude, radius)
  }

  @Test
  fun when_adding_a_waypoint_with_negative_latitude_then_the_waypoint_is_shown() {
    val waypointName = "test waypoint"
    val latitude = -51.0
    val longitude = 0.456
    val radius = 159
    addWaypoint(waypointName, latitude, longitude, radius)
  }

  @Test
  fun when_adding_a_waypoint_with_out_of_range_latitude_then_the_latitude_is_ranged() {
    val waypointName = "test waypoint"
    val latitude = -1234.0
    val expectedLatitude = -26.0
    val longitude = 0.456
    val radius = 159
    addWaypoint(waypointName, latitude, longitude, radius, expectedLatitude)
  }

  @Test
  fun when_adding_a_waypoint_with_out_of_range_longitude_then_the_latitude_is_ranged() {
    val waypointName = "test waypoint"
    val latitude = 25.123
    val longitude = -974.0
    val expectedLongitude = 106.0
    val radius = 159
    addWaypoint(waypointName, latitude, longitude, radius, expectedLongitude = expectedLongitude)
  }

  @Test
  fun when_adding_a_waypoint_with_invalid_latitude_then_an_error_is_shown() {
    composeRule.onNodeWithContentDescription(string(R.string.addWaypoint)).performClick()
    editor.fill("test waypoint", "0-3", "0.123", "20")
    editor.assertSaveEnabled(false)
    editor.assertError(R.string.invalidLatitudeError)
  }

  @Test
  fun when_adding_a_waypoint_with_invalid_longitude_then_an_error_is_shown() {
    composeRule.onNodeWithContentDescription(string(R.string.addWaypoint)).performClick()
    editor.fill("test waypoint", "0", "0.123-3", "20")
    editor.assertSaveEnabled(false)
    editor.assertError(R.string.invalidLongitudeError)
  }

  @Test
  fun when_adding_a_waypoint_and_then_deleting_it_then_the_waypoint_is_not_shown() {
    val waypointName = "test waypoint to be deleted"
    val latitude = 51.123
    val longitude = 0.456
    val radius = 159
    composeRule.addWaypoint(
        waypointName,
        latitude.toString(),
        longitude.toString(),
        radius.toString(),
    )

    composeRule.waitUntilWaypointShows(0, waypointName)
    composeRule.onNodeWithTag(WaypointsTestTags.ROW_PREFIX + 0).performClick()

    editor.waitUntilOpen()
    editor.delete()

    composeRule.waitUntilWaypointsShown(0)
  }

  @Test
  fun editor_exported_config_contains_correct_waypoints() {
    val waypointName = "test waypoint to be deleted"
    val latitude = 51.123
    val longitude = 0.456
    val radius = 159

    composeRule.addWaypoint(
        waypointName,
        latitude.toString(),
        longitude.toString(),
        radius.toString(),
    )
    navigateViaDrawer(R.string.title_activity_preferences)
    clickOn(R.string.configurationManagement)
    val effectiveConfiguration = getText(onView(withId(R.id.effectiveConfiguration)))

    val json = Json.parseToJsonElement(effectiveConfiguration).jsonObject
    assertTrue(json.containsKey("waypoints"))
    val waypoints = json["waypoints"]!!.jsonArray
    assertEquals(1, waypoints.size)
    assertEquals(waypointName, waypoints[0].jsonObject["desc"]!!.jsonPrimitive.content)
    assertEquals(
        latitude,
        waypoints[0].jsonObject["lat"]!!.jsonPrimitive.content.toDouble(),
        0.0001,
    )
    assertEquals(
        longitude,
        waypoints[0].jsonObject["lon"]!!.jsonPrimitive.content.toDouble(),
        0.0001,
    )
    assertEquals(radius, waypoints[0].jsonObject["rad"]!!.jsonPrimitive.content.toInt())
  }
}
