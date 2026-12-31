package org.owntracks.android.mqtt

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import dagger.hilt.android.testing.HiltAndroidTest
import io.github.davidepianca98.mqtt.packets.mqtt.MQTTPublish
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.owntracks.android.R
import org.owntracks.android.model.CommandAction
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageCmd
import org.owntracks.android.model.messages.MessageRequest
import org.owntracks.android.model.messages.Tour
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.TestWithAnMQTTBroker
import org.owntracks.android.testutils.TestWithAnMQTTBrokerImpl
import org.owntracks.android.ui.tours.ToursActivity
import org.owntracks.android.ui.tours.ToursTestTags

@LargeTest
@RunWith(AndroidJUnit4::class)
@HiltAndroidTest
class MQTTToursTests :
    TestWithAnActivity<ToursActivity>(false), TestWithAnMQTTBroker by TestWithAnMQTTBrokerImpl() {

  /** Waits for the device to publish a request for [request], and returns it. */
  private fun awaitRequest(request: String): MessageRequest {
    var found: MessageRequest? = null
    composeRule.waitUntil(20.seconds.inWholeMilliseconds) {
      found =
          synchronized(mqttPacketsReceived) {
                mqttPacketsReceived
                    .filterIsInstance<MQTTPublish>()
                    .filter { it.topicName == "owntracks/$mqttUsername/$deviceId/request" }
                    .map { Parser(null).fromJson(it.payload!!.toByteArray()) }
              }
              .filterIsInstance<MessageRequest>()
              .lastOrNull { it.request == request }
      found != null
    }
    return found!!
  }

  private fun respond(build: MessageCmd.() -> Unit) =
      MessageCmd()
          .apply {
            action = CommandAction.RESPONSE
            build()
          }
          .sendFromBroker(broker, "owntracks/$mqttUsername/$deviceId")

  @Test
  fun the_device_lists_its_tours_and_asks_for_a_new_one() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }

    awaitRequest(MessageRequest.TOURS)
    respond {
      request = MessageRequest.TOURS
      tours =
          listOf(
              Tour(
                  label = "Old trip",
                  from = "2025-01-01T00:00:00Z",
                  to = "2025-01-02T00:00:00Z",
                  uuid = "old",
                  url = "https://example.com/view/old",
              ),
          )
    }
    composeRule.waitUntil(10.seconds.inWholeMilliseconds) {
      composeRule
          .onAllNodesWithTag(ToursTestTags.ROW_PREFIX + "old")
          .fetchSemanticsNodes()
          .isNotEmpty()
    }
    composeRule.onNodeWithText("Old trip").assertIsDisplayed()

    composeRule.onNodeWithTag(ToursTestTags.NEW).performClick()
    composeRule.onNodeWithTag(ToursTestTags.LABEL).performTextInput("Meeting")
    composeRule.onNodeWithText(app.getString(R.string.toursCreate)).performClick()

    val created = awaitRequest(MessageRequest.TOUR)
    val tour = created.tour!!
    assertEquals("Meeting", tour.label)
    assertEquals(3600L, tour.toInstant!!.epochSecond - tour.fromInstant!!.epochSecond)

    respond {
      request = MessageRequest.TOUR
      status = 200
      this.tour = tour.copy(uuid = "new", url = "https://example.com/view/new")
    }
    composeRule.waitUntil(10.seconds.inWholeMilliseconds) {
      composeRule
          .onAllNodesWithTag(ToursTestTags.ROW_PREFIX + "new")
          .fetchSemanticsNodes()
          .isNotEmpty()
    }
    composeRule.onNodeWithText(app.getString(R.string.toursCreated)).assertIsDisplayed()
  }
}
