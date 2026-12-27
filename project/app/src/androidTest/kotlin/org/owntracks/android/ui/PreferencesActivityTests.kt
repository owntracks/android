package org.owntracks.android.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationManagerCompat
import androidx.preference.PreferenceManager
import androidx.test.filters.MediumTest
import com.adevinta.android.barista.assertion.BaristaVisibilityAssertions.assertContains
import com.adevinta.android.barista.assertion.BaristaVisibilityAssertions.assertDisplayed
import com.adevinta.android.barista.interaction.BaristaClickInteractions.clickBack
import com.adevinta.android.barista.interaction.BaristaClickInteractions.clickOn
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.preferences.DefaultsProviderImpl
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.SharedPreferencesStore
import org.owntracks.android.preferences.types.ReverseGeocodeProvider
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.clickOnPreference
import org.owntracks.android.testutils.effectiveConfiguration
import org.owntracks.android.testutils.scrollToPreferenceWithText
import org.owntracks.android.testutils.waitUntilTaggedTextContains
import org.owntracks.android.testutils.writeToPreference
import org.owntracks.android.ui.preferences.PreferencesActivity
import org.owntracks.android.ui.preferences.editor.EditorTestTags

@MediumTest
@HiltAndroidTest
class PreferencesActivityTests : TestWithAnActivity<PreferencesActivity>() {

  @Test
  fun initial_view_shows_top_level_menu() {
    assertDisplayed(R.string.preferencesServer)
    assertDisplayed(R.string.preferencesReporting)
    assertDisplayed(R.string.preferencesNotification)
    assertDisplayed(R.string.preferencesAdvanced)
    assertDisplayed(R.string.configurationManagement)
  }

  @Test
  fun setting_simple_mqtt_config_settings_can_be_shown_in_editor() {
    clickOn(R.string.preferencesServer)
    clickOn(R.string.mode_heading)
    clickOn(R.string.mode_mqtt_private_label)

    writeToPreference(R.string.preferencesHost, "mqtt.example.com")
    writeToPreference(R.string.preferencesPort, "1234")
    writeToPreference(
        R.string.preferencesClientId,
        "test-clientId",
    ) // This hyphen will get squelched

    clickOnPreference(R.string.preferencesWebsocket)

    writeToPreference(R.string.preferencesUsername, "testUsername")
    writeToPreference(R.string.preferencesBrokerPassword, "testPassword")
    writeToPreference(R.string.preferencesDeviceName, "testDeviceId")
    writeToPreference(R.string.preferencesTrackerId, "t5")

    clickOnPreference(R.string.preferencesCleanSessionEnabled)

    writeToPreference(R.string.preferencesKeepalive, "1570")

    clickBack()
    clickOn(R.string.configurationManagement)
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"_type\": \"configuration\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"waypoints\": []",
    )

    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"host\": \"mqtt.example.com\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"port\": 1234",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"clientId\": \"testclientId\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"username\": \"testUsername\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"password\": \"testPassword\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"deviceId\": \"testDeviceId\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"tid\": \"t5\"",
    )

    composeRule.waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, "\"pubQos\": 1")
    composeRule.waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, "\"subQos\": 2")
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"info\": true",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"tlsClientCrt\": \"\"",
    )
    composeRule.waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, "\"tls\": true")
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"mqttProtocolLevel\": 3",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"subTopic\": \"owntracks/+/+\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"pubTopicBase\": \"owntracks/%u/%d\"",
    )
    composeRule.waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, "\"ws\": true")

    val configuration = composeRule.effectiveConfiguration()
    assertFalse(configuration.contains("\"url\""))
    assertFalse(configuration.contains("\"preferenceKeyDontReuseHttpClient\""))
  }

  @Test
  fun setting_simple_http_config_settings_can_be_shown_in_editor() {
    PreferenceManager.getDefaultSharedPreferences(app)
        .edit()
        .putBoolean(Preferences::notificationEvents.name, false)
        .apply()
    clickOn(R.string.preferencesServer)
    clickOn(R.string.mode_heading)
    clickOn(R.string.mode_http_private_label)

    writeToPreference(R.string.preferencesUrl, "https://www.example.com:8080/")

    writeToPreference(R.string.preferencesUsername, "testUsername")
    writeToPreference(R.string.preferencesBrokerPassword, "testPassword")
    writeToPreference(R.string.preferencesDeviceName, "testDeviceId")
    writeToPreference(R.string.preferencesTrackerId, "t1")
    clickBack()

    clickOn(R.string.preferencesReporting)
    composeRule.onNodeWithText(app.getString(R.string.preferencesPubExtendedData)).performClick()
    clickBack()

    clickOn(R.string.preferencesNotification)
    clickOn(R.string.preferencesNotificationEvents)

    clickBack()

    // This is an ugly hack, but there's some race conditions on underpowered hardware
    // causing the test to move on before the view has been fully built/rendered.

    clickOn(R.string.preferencesRemoteControl)
    clickOn(R.string.preferencesRemoteCommand)
    clickBack()

    clickOn(R.string.preferencesAdvanced)
    writeToPreference(R.string.preferencesIgnoreInaccurateLocations, "950")
    writeToPreference(R.string.preferencesLocatorInterval, "123")
    writeToPreference(R.string.preferencesLocatorDisplacement, "567")
    writeToPreference(R.string.preferencesMoveModeLocatorInterval, "5")

    clickOnPreference(R.string.preferencesPegLocatorFastestIntervalToInterval)

    clickOnPreference(R.string.preferencesAutostart)

    clickOnPreference(R.string.preferencesReverseGeocodeProvider)

    clickOn("OpenCage")
    clickOn(android.R.id.button1)

    writeToPreference(R.string.preferencesOpencageGeocoderApiKey, "geocodeAPIKey")

    clickBack()

    clickOn(R.string.configurationManagement)
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"_type\": \"configuration\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"waypoints\": []",
    )

    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"url\": \"https://www.example.com:8080/\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"username\": \"testUsername\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"password\": \"testPassword\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"deviceId\": \"testDeviceId\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"tid\": \"t1\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"notificationEvents\": true",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"extendedData\": false",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"ignoreInaccurateLocations\": 950",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"locatorInterval\": 123",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"locatorDisplacement\": 567",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"moveModeLocatorInterval\": 5",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"autostartOnBoot\": false",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"reverseGeocodeProvider\": \"OpenCage\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"opencageApiKey\": \"geocodeAPIKey\"",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"connectionTimeoutSeconds\": 30",
    )
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        "\"pegLocatorFastestIntervalToInterval\": true",
    )

    // Make sure that the MQTT-specific settings aren't present
    val configuration = composeRule.effectiveConfiguration()
    assertFalse(configuration.contains("\"host\""))
    assertFalse(configuration.contains("\"port\""))
    assertFalse(configuration.contains("\"pubQos\""))
    assertFalse(configuration.contains("\"subQos\""))
    assertFalse(configuration.contains("\"info\""))
    assertFalse(configuration.contains("\"tls\""))
    assertFalse(configuration.contains("\"mqttProtocolLevel\""))
    assertFalse(configuration.contains("\"subTopic\""))
    assertFalse(configuration.contains("\"pubTopicBase\""))
    assertFalse(configuration.contains("\"clientId\""))
  }

  @Test
  fun map_preference_switches_change_their_preference() {
    clickOn(R.string.preferencesMap)
    assertDisplayed(R.string.preferencesMap)
    val rotation = composeRule.onNodeWithText(app.getString(R.string.preferencesEnableMapRotation))
    val wasOn =
        rotation.fetchSemanticsNode().config[SemanticsProperties.ToggleableState] ==
            ToggleableState.On
    rotation.performClick()
    if (wasOn) rotation.assertIsOff() else rotation.assertIsOn()
    assertEquals(
        !wasOn,
        PreferenceManager.getDefaultSharedPreferences(app)
            .getBoolean(Preferences::enableMapRotation.name, wasOn),
    )
  }

  @Test
  fun default_geocoder_is_selected() {
    clickOn(R.string.preferencesAdvanced)
    scrollToPreferenceWithText(R.string.preferencesReverseGeocodeProvider)
    val defaultGeocoder =
        baristaRule.activityTestRule.activity.applicationContext.let {
          DefaultsProviderImpl()
              .getDefaultValue<ReverseGeocodeProvider>(
                  Preferences(
                      SharedPreferencesStore(
                          it,
                          NotificationManagerCompat.from(app),
                          NotificationsStash(),
                      ),
                      SimpleIdlingResource("unused", true),
                  ),
                  Preferences::reverseGeocodeProvider,
              )
        }
    val expected =
        baristaRule.activityTestRule.activity.resources.run {
          getStringArray(R.array.geocoders)[
              getStringArray(R.array.geocoderValues).indexOfFirst { it == defaultGeocoder.name }]
        }
    assertContains(android.R.id.summary, expected)
  }
}
