package org.owntracks.android.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.filters.MediumTest
import com.adevinta.android.barista.assertion.BaristaVisibilityAssertions.assertDisplayed
import com.adevinta.android.barista.assertion.BaristaVisibilityAssertions.assertNotDisplayed
import com.adevinta.android.barista.interaction.BaristaClickInteractions.clickOn
import com.adevinta.android.barista.interaction.BaristaDrawerInteractions.openDrawer
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.TestWithAnMQTTBroker
import org.owntracks.android.testutils.TestWithAnMQTTBrokerImpl
import org.owntracks.android.testutils.WaypointEditor
import org.owntracks.android.testutils.addWaypoint
import org.owntracks.android.testutils.getText
import org.owntracks.android.testutils.grantNotificationAndForegroundPermissions
import org.owntracks.android.ui.waypoint.WaypointTestTags
import org.owntracks.android.ui.waypoints.WaypointsActivity

@OptIn(ExperimentalUnsignedTypes::class)
@MediumTest
@HiltAndroidTest
class WaypointsActivityTests :
    TestWithAnActivity<WaypointsActivity>(), TestWithAnMQTTBroker by TestWithAnMQTTBrokerImpl() {
  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

  private val editor by lazy { WaypointEditor(composeRule) }

  @Before
  fun grantPermissions() {
    grantNotificationAndForegroundPermissions()
  }

  @Test
  fun initial_regions_activity_is_empty() {
    assertDisplayed(R.string.waypointListPlaceholder)
    assertDisplayed(R.id.add)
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

    assertDisplayed(waypointName)

    clickOn(waypointName)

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
    clickOn(R.id.add)
    editor.fill("test waypoint", "0-3", "0.123", "20")
    editor.assertSaveEnabled(false)
    editor.assertError(R.string.invalidLatitudeError)
  }

  @Test
  fun when_adding_a_waypoint_with_invalid_longitude_then_an_error_is_shown() {
    clickOn(R.id.add)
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

    assertDisplayed(waypointName)

    clickOn(waypointName)

    editor.waitUntilOpen()
    editor.delete()

    assertNotDisplayed(waypointName)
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
    openDrawer()
    clickOn(R.string.title_activity_preferences)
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
