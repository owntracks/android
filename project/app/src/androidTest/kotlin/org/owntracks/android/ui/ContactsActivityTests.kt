package org.owntracks.android.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import dagger.hilt.android.testing.HiltAndroidTest
import io.github.davidepianca98.mqtt.packets.Qos
import io.github.davidepianca98.mqtt.packets.mqtt.MQTTPublish
import io.github.davidepianca98.mqtt.packets.mqttv5.MQTT5Properties
import java.time.Instant
import javax.inject.Inject
import javax.inject.Named
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageCard
import org.owntracks.android.model.messages.MessageClear
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import org.owntracks.android.testutils.OWNTRACKS_ICON_BASE64
import org.owntracks.android.testutils.TIMEOUT
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.TestWithAnMQTTBroker
import org.owntracks.android.testutils.TestWithAnMQTTBrokerImpl
import org.owntracks.android.testutils.string
import org.owntracks.android.testutils.use
import org.owntracks.android.testutils.waitUntilContactShows
import org.owntracks.android.testutils.waitUntilContactsShown
import org.owntracks.android.testutils.waitUntilTextNotShown
import org.owntracks.android.testutils.waitUntilTextShown
import org.owntracks.android.ui.contacts.ContactCardTestTags
import org.owntracks.android.ui.contacts.ContactsActivity
import org.owntracks.android.ui.contacts.ContactsTestTags
import timber.log.Timber

@OptIn(ExperimentalUnsignedTypes::class)
@LargeTest
@HiltAndroidTest
class ContactsActivityTests :
    TestWithAnActivity<ContactsActivity>(false),
    TestWithAnMQTTBroker by TestWithAnMQTTBrokerImpl() {

  @Inject
  @Named("contactsActivityIdlingResource")
  lateinit var contactsIdlingResource: ThresholdIdlingResourceInterface

  @Test
  fun initial_regions_activity_is_empty() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    composeRule.waitUntilTextShown(R.string.contactsListPlaceholder)
  }

  @Test
  fun contact_appears_when_broker_adds_a_card_message() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    val contactName = "TestName"
    contactsIdlingResource.increment()
    MessageCard()
        .apply {
          name = contactName
          face = OWNTRACKS_ICON_BASE64
        }
        .sendFromBroker(broker)

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
      composeRule.waitUntilContactsShown(1)
      composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, contactName)
      composeRule.waitUntilContactShows(0, ContactsTestTags.LOCATION, R.string.na)
    }
    // With no location yet, there's no location time to show
    composeRule
        .onAllNodes(hasTestTag(ContactsTestTags.LOCATION_DATE), useUnmergedTree = true)
        .assertCountEquals(0)
  }

  @Test
  fun contact_appears_when_broker_adds_a_card_message_with_an_invalid_face_base64() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    val contactName = "TestName"
    contactsIdlingResource.increment()
    MessageCard()
        .apply {
          name = contactName
          face = "------------------------------"
        }
        .sendFromBroker(broker)

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
      composeRule.waitUntilContactsShown(1)
      composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, contactName)
      composeRule.waitUntilContactShows(0, ContactsTestTags.LOCATION, R.string.na)
    }
  }

  @OptIn(ExperimentalEncodingApi::class)
  @Test
  fun contact_appears_when_broker_adds_a_card_message_with_an_invalid_face_image() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    val contactName = "TestName"
    contactsIdlingResource.increment()
    MessageCard()
        .apply {
          name = contactName
          face = Base64.encode("not an image".toByteArray())
        }
        .sendFromBroker(broker)

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
      composeRule.waitUntilContactsShown(1)
      composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, contactName)
      composeRule.waitUntilContactShows(0, ContactsTestTags.LOCATION, R.string.na)
    }
  }

  @Test
  fun contact_appears_when_broker_adds_a_card_message_and_a_location_message() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }

    val contactName = "TestName"
    val messages =
        listOf(
            MessageCard().apply {
              name = contactName
              face = OWNTRACKS_ICON_BASE64
            },
            MessageLocation().apply {
              latitude = 52.123
              longitude = 0.56789
              timestamp = Instant.parse("2006-01-02T15:04:05Z").epochSecond
              trackerId = "testUser"
            },
        )
    repeat(messages.size) {
      contactsIdlingResource.increment()
    }
    messages.sendFromBroker(broker)

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
      composeRule.waitUntilContactsShown(1)
      composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, contactName)
      composeRule.waitUntilContactShows(0, ContactsTestTags.LOCATION, "52.1230, 0.5679")
      composeRule.waitUntilContactShows(
          0,
          ContactsTestTags.LOCATION_DATE,
          "1/2/06", // Default locale for emulator is en_US
      )
    }
  }

  @Test
  fun contact_appears_when_broker_adds_a_location_message() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    contactsIdlingResource.increment()

    val contactName = "aa"
    MessageLocation()
        .apply {
          latitude = 34.0
          longitude = 1.0
          timestamp = 1695137000
          trackerId = contactName
        }
        .sendFromBroker(broker)

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
      composeRule.waitUntilContactsShown(1)
      composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, contactName)
    }
  }

  @Test
  fun this_device_is_marked_in_the_contacts_list() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    repeat(2) { contactsIdlingResource.increment() }
    // Ours is newer, so it's listed first
    MessageLocation()
        .apply {
          latitude = 51.0
          longitude = 1.0
          timestamp = 1695137100
          trackerId = "me"
        }
        .sendFromBroker(broker, "owntracks/$mqttUsername/$deviceId")
    MessageLocation()
        .apply {
          latitude = 52.0
          longitude = 1.0
          timestamp = 1695137000
          trackerId = "ot"
        }
        .sendFromBroker(broker)

    contactsIdlingResource.use { composeRule.waitUntilContactsShown(2) }
    composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, "me")
    composeRule.waitUntilContactShows(
        0,
        ContactsTestTags.CURRENT_DEVICE,
        R.string.contactsListCurrentDevice,
    )
    composeRule.waitUntilContactShows(1, ContactsTestTags.NAME, "ot")
    composeRule
        .onAllNodes(
            hasTestTag(ContactsTestTags.CURRENT_DEVICE) and
                hasAnyAncestor(hasTestTag(ContactsTestTags.ROW_PREFIX + 1)),
            useUnmergedTree = true,
        )
        .assertCountEquals(0)
  }

  @Test
  fun tapping_this_device_lets_us_publish_a_new_name() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    contactsIdlingResource.increment()
    MessageLocation()
        .apply {
          latitude = 51.0
          longitude = 1.0
          timestamp = 1695137100
          trackerId = "me"
        }
        .sendFromBroker(broker, "owntracks/$mqttUsername/$deviceId")
    contactsIdlingResource.use { composeRule.waitUntilContactsShown(1) }

    composeRule.onNodeWithTag(ContactsTestTags.ROW_PREFIX + 0).performClick()
    composeRule.onNodeWithTag(ContactCardTestTags.NAME).performTextReplacement("Jane")
    composeRule
        .onNodeWithText(getInstrumentation().targetContext.getString(R.string.contactCardPublish))
        .performClick()

    // It's published, retained, as our card
    composeRule.waitUntil(TIMEOUT.inWholeMilliseconds) {
      synchronized(mqttPacketsReceived) {
        mqttPacketsReceived.filterIsInstance<MQTTPublish>().any {
          it.topicName == "owntracks/$mqttUsername/$deviceId/info" &&
              it.retain &&
              (Parser(null).fromJson(it.payload!!.toByteArray()) as? MessageCard)?.name == "Jane"
        }
      }
    }
    // And we're shown with it
    composeRule.waitUntilContactShows(0, ContactsTestTags.NAME, "Jane")
  }

  @Test
  fun multiple_contacts_displayed_in_time_stamp_order() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }

    val baseTimeStamp = Instant.ofEpochSecond(1695137000)

    data class TimeAndName(val instant: Instant, val trackerId: String, val topic: String)

    val random = Random(1)
    val timesAndNames =
        IntRange(0, random.nextInt(20))
            .map {
              TimeAndName(
                  baseTimeStamp.plusSeconds(random.nextLong(-3600, 3600)),
                  random.string(2),
                  random.string(5),
              )
            }
            .toList()

    val parser = Parser(null)
    timesAndNames
        .map {
          it to
              MessageLocation().apply {
                latitude = random.nextDouble(-90.0, 90.0)
                longitude = random.nextDouble(-180.0, 180.0)
                timestamp = it.instant.epochSecond
                trackerId = it.trackerId
              }
        }
        .map { it.first to it.second.toJsonBytes(parser) }
        .forEach {
          contactsIdlingResource.increment()
          Timber.v("publishing location message onto ${it.first.topic}")
          broker.publish(
              false,
              "owntracks/${it.first.topic}/somedevice",
              Qos.AT_LEAST_ONCE,
              MQTT5Properties(),
              it.second.toUByteArray(),
          )
        }

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
    }
    composeRule.waitUntilContactsShown(timesAndNames.size)
    timesAndNames
        .sortedBy { it.instant }
        .reversed()
        .forEachIndexed { index, s ->
          composeRule.waitUntilContactShows(index, ContactsTestTags.NAME, s.trackerId)
        }
  }

  @Test
  fun contact_removed_when_clear_message_is_sent() {
    setupTestActivity {
      configureMQTTConnectionToLocalWithGeneratedPassword(saveConfigurationIdlingResource)
    }
    contactsIdlingResource.increment()
    MessageLocation()
        .apply {
          latitude = 51.0
          longitude = 1.0
          timestamp = 1695137000
          trackerId = "aa"
        }
        .sendFromBroker(broker)

    contactsIdlingResource.use {
      composeRule.waitUntilTextNotShown(R.string.contactsListPlaceholder)
    }

    contactsIdlingResource.increment()
    MessageClear().sendFromBroker(broker)
    contactsIdlingResource.use {
      composeRule.waitUntilTextShown(R.string.contactsListPlaceholder)
    }
  }
}
