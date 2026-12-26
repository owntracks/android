package org.owntracks.android.mqtt

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.adevinta.android.barista.assertion.BaristaVisibilityAssertions.assertDisplayed
import com.google.android.material.bottomsheet.BottomSheetBehavior
import dagger.hilt.android.testing.HiltAndroidTest
import io.github.davidepianca98.mqtt.packets.mqtt.MQTTConnect
import io.github.davidepianca98.mqtt.packets.mqtt.MQTTPublish
import java.time.Instant
import javax.inject.Inject
import javax.inject.Named
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.R
import org.owntracks.android.model.BatteryStatus
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageWaypoints
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import org.owntracks.android.testutils.BottomSheetSetStateAction
import org.owntracks.android.testutils.OWNTRACKS_ICON_BASE64
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.TestWithAnMQTTBroker
import org.owntracks.android.testutils.TestWithAnMQTTBrokerImpl
import org.owntracks.android.testutils.addWaypoint
import org.owntracks.android.testutils.di.setLocation
import org.owntracks.android.testutils.getCurrentActivity
import org.owntracks.android.testutils.grantMapActivityPermissions
import org.owntracks.android.testutils.idlingresources.BottomSheetResource
import org.owntracks.android.testutils.setNotFirstStartPreferences
import org.owntracks.android.testutils.use
import org.owntracks.android.testutils.waitAndClickWithMinVisibility
import org.owntracks.android.testutils.waitUntilContactShows
import org.owntracks.android.testutils.waitUntilContactsShown
import org.owntracks.android.testutils.waitUntilTaggedTextContains
import org.owntracks.android.testutils.waitUntilTextShown
import org.owntracks.android.ui.contacts.ContactsTestTags
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.status.StatusTestTags

@ExperimentalUnsignedTypes
@LargeTest
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class MQTTMessagePublishTests :
    TestWithAnActivity<MapActivity>(false), TestWithAnMQTTBroker by TestWithAnMQTTBrokerImpl() {

  @Inject
  @Named("contactsActivityIdlingResource")
  lateinit var contactsActivityIdlingResource: ThresholdIdlingResourceInterface

  @Test
  fun given_an_MQTT_configured_client_when_the_report_button_is_pressed_then_the_broker_receives_a_packet_with_the_correct_location_message_in() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }

    val mockLatitude = 51.0
    val mockLongitude = 1.0

    reportLocationFromMap(mockLocationIdlingResource) {
      mockLocationProviderClient.setLocation(mockLatitude, mockLongitude)
    }
    baristaRule.activityTestRule.activity.outgoingQueueIdlingResource.use {
      navigateViaDrawer(R.string.title_activity_contacts)
    }

    assertTrue(
        "Packet has been received that is a location message with the correct latlng in it",
        mqttPacketsReceived
            .filterIsInstance<MQTTPublish>()
            .map { Parser(null).fromJson((it.payload)!!.toByteArray()) }
            .any {
              it is MessageLocation && it.latitude == mockLatitude && it.longitude == mockLongitude
            },
    )
  }

  @Test
  fun given_an_MQTT_configured_client_when_it_connects_then_the_broker_receives_a_will_with_a_timestamp() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    mqttConnectionIdlingResource.use { Espresso.onIdle() }

    val will =
        Json.parseToJsonElement(
                String(
                    mqttPacketsReceived
                        .filterIsInstance<MQTTConnect>()
                        .last()
                        .willPayload!!
                        .toByteArray(),
                ),
            )
            .jsonObject
    assertEquals("lwt", will["_type"]?.jsonPrimitive?.content)
    assertTrue("tst in $will", will["tst"]?.jsonPrimitive?.long != null)
    assertEquals(will["tst"]?.jsonPrimitive?.long, will["created_at"]?.jsonPrimitive?.long)
  }

  @Test
  fun given_an_MQTT_configured_client_when_the_wrong_credentials_are_used_then_the_status_screen_shows_that_the_broker_is_not_connected() {
    setNotFirstStartPreferences()
    launchActivity()
    grantMapActivityPermissions()
    configureMQTTConnectionToLocal(saveConfigurationIdlingResource, "not the right password")
    waitUntilActivityVisible()
    mqttConnectionIdlingResource.use {
      navigateViaDrawer(R.string.title_activity_status)
    }
    composeRule.waitUntilTaggedTextContains(StatusTestTags.ENDPOINT_STATE, R.string.ERROR)
  }

  @Test
  fun given_an_MQTT_configured_client_when_the_user_publishes_waypoints_then_the_broker_receives_a_waypoint_message() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }

    navigateViaDrawer(R.string.title_activity_waypoints)

    composeRule.addWaypoint("test waypoint", "51.0", "1.0", "20")
    composeRule.addWaypoint("test waypoint 2", "20.123456789", "1.234567", "20.987")

    baristaRule.activityTestRule.activity.publishResponseMessageIdlingResource.setIdleState(false)

    val context = getInstrumentation().targetContext
    composeRule
        .onNodeWithContentDescription(context.getString(R.string.logViewerMoreOptions))
        .performClick()
    composeRule.onNodeWithText(context.getString(R.string.exportWaypointsToEndpoint)).performClick()

    baristaRule.activityTestRule.activity.publishResponseMessageIdlingResource.use {
      Espresso.onIdle()
    }

    baristaRule.activityTestRule.activity.outgoingQueueIdlingResource.use {
      val packets =
          mqttPacketsReceived.filterIsInstance<MQTTPublish>().map {
            Parser(null).fromJson((it.payload)!!.toByteArray())
          }
      assertTrue(packets.any { it is MessageWaypoints })
    }
  }

  @Test
  fun given_an_MQTT_configured_client_when_the_broker_sends_a_location_for_a_cleared_contact_then_a_the_contact_returns_with_the_correct_details() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }

    navigateViaDrawer(R.string.title_activity_contacts)

    val contactName = "TestName"

    listOf(
            MessageLocation().apply {
              latitude = 52.123
              longitude = 0.56789
              altitude = 123
              accuracy = 456
              battery = 78
              batteryStatus = BatteryStatus.CHARGING
              velocity = 99
              timestamp = Instant.parse("2006-01-02T15:04:05Z").epochSecond
              trackerId = "testUser"
            },
            MessageCard().apply {
              name = contactName
              face = OWNTRACKS_ICON_BASE64
            },
        )
        .also { repeat(it.size) { contactsActivityIdlingResource.increment() } }
        .sendFromBroker(broker)

    contactsActivityIdlingResource.use { composeRule.onNodeWithText(contactName).performClick() }

    Espresso.onView(withId(R.id.bottomSheetLayout))
        .perform(BottomSheetSetStateAction(BottomSheetBehavior.STATE_EXPANDED))
    BottomSheetResource.BottomSheetStateResource(
            BottomSheetBehavior.from(getCurrentActivity()!!.findViewById(R.id.bottomSheetLayout)),
            BottomSheetBehavior.STATE_EXPANDED,
        )
        .use {
          assertDisplayed(R.id.contactClearButton)
          waitAndClickWithMinVisibility(R.id.contactClearButton)
        }

    navigateViaDrawer(R.string.title_activity_contacts)
    composeRule.waitUntilTextShown(R.string.contactsListPlaceholder)

    contactsActivityIdlingResource.increment()
    listOf(
            MessageLocation().apply {
              latitude = 50.123
              longitude = 3.56789
              timestamp = Instant.parse("2006-01-02T15:04:05Z").epochSecond
              trackerId = "testUser"
            },
        )
        .sendFromBroker(broker)

    contactsActivityIdlingResource.use {
      composeRule.waitUntilContactsShown(1)
      composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, "TestName")
      composeRule.waitUntilContactShows(0, ContactsTestTags.LOCATION, "50.1230, 3.5679")
      composeRule.waitUntilContactShows(
          0,
          ContactsTestTags.LOCATION_DATE,
          "1/2/06",
      ) // Default locale for emulator is en_US
    }
  }
}
