package org.owntracks.android.ui

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.NotificationManagerCompat
import androidx.preference.PreferenceManager
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.adevinta.android.barista.interaction.BaristaClickInteractions.clickBack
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
import org.owntracks.android.testutils.clickOnDialogOption
import org.owntracks.android.testutils.clickOnPreference
import org.owntracks.android.testutils.effectiveConfiguration
import org.owntracks.android.testutils.preference
import org.owntracks.android.testutils.waitUntilTaggedTextContains
import org.owntracks.android.testutils.writeToPreference
import org.owntracks.android.ui.preferences.PreferenceTestTags
import org.owntracks.android.ui.preferences.PreferencesActivity
import org.owntracks.android.ui.preferences.editor.EditorTestTags

@MediumTest
@HiltAndroidTest
class PreferencesActivityTests : TestWithAnActivity<PreferencesActivity>() {

  @Test
  fun initial_view_shows_top_level_menu() {
    listOf(
            R.string.preferencesTheme,
            R.string.preferencesServer,
            R.string.preferencesMap,
            R.string.preferencesReporting,
            R.string.preferencesNotification,
            R.string.preferencesRemoteControl,
            R.string.preferencesAdvanced,
            R.string.configurationManagement,
        )
        .forEach { composeRule.preference(it).assertIsDisplayed() }
  }

  @Test
  fun setting_simple_mqtt_config_settings_can_be_shown_in_editor() {
    composeRule.clickOnPreference(R.string.preferencesServer)
    composeRule.clickOnPreference(R.string.preferencesProfileId)
    composeRule.clickOnDialogOption(app.getString(R.string.mode_mqtt_private_label))

    composeRule.writeToPreference(R.string.preferencesHost, "mqtt.example.com")
    composeRule.writeToPreference(R.string.preferencesPort, "1234")
    composeRule.writeToPreference(
        R.string.preferencesClientId,
        "test-clientId",
    ) // This hyphen will get squelched

    composeRule.clickOnPreference(R.string.preferencesWebsocket)

    composeRule.writeToPreference(R.string.preferencesUsername, "testUsername")
    composeRule.writeToPreference(R.string.preferencesBrokerPassword, "testPassword")
    composeRule.writeToPreference(R.string.preferencesDeviceName, "testDeviceId")
    composeRule.writeToPreference(R.string.preferencesTrackerId, "t5")

    composeRule.clickOnPreference(R.string.preferencesCleanSessionEnabled)

    composeRule.writeToPreference(R.string.preferencesKeepalive, "1570")

    clickBack()
    composeRule.clickOnPreference(R.string.configurationManagement)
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
    // Which notifications to show can only be chosen while they're allowed
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      getInstrumentation()
          .uiAutomation
          .grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }
    composeRule.clickOnPreference(R.string.preferencesServer)
    composeRule.clickOnPreference(R.string.preferencesProfileId)
    composeRule.clickOnDialogOption(app.getString(R.string.mode_http_private_label))

    composeRule.writeToPreference(R.string.preferencesUrl, "https://www.example.com:8080/")

    composeRule.writeToPreference(R.string.preferencesUsername, "testUsername")
    composeRule.writeToPreference(R.string.preferencesBrokerPassword, "testPassword")
    composeRule.writeToPreference(R.string.preferencesDeviceName, "testDeviceId")
    composeRule.writeToPreference(R.string.preferencesTrackerId, "t1")
    clickBack()

    composeRule.clickOnPreference(R.string.preferencesReporting)
    composeRule.clickOnPreference(R.string.preferencesPubExtendedData)
    clickBack()

    composeRule.clickOnPreference(R.string.preferencesNotification)
    composeRule.clickOnPreference(R.string.preferencesNotificationEvents)

    clickBack()

    // This is an ugly hack, but there's some race conditions on underpowered hardware
    // causing the test to move on before the view has been fully built/rendered.

    composeRule.clickOnPreference(R.string.preferencesRemoteControl)
    composeRule.clickOnPreference(R.string.preferencesRemoteCommand)
    clickBack()

    composeRule.clickOnPreference(R.string.preferencesAdvanced)
    composeRule.writeToPreference(R.string.preferencesIgnoreInaccurateLocations, "950")
    composeRule.writeToPreference(R.string.preferencesLocatorInterval, "123")
    composeRule.writeToPreference(R.string.preferencesLocatorDisplacement, "567")
    composeRule.writeToPreference(R.string.preferencesMoveModeLocatorInterval, "5")

    composeRule.clickOnPreference(R.string.preferencesPegLocatorFastestIntervalToInterval)

    composeRule.clickOnPreference(R.string.preferencesAutostart)

    composeRule.clickOnPreference(R.string.preferencesReverseGeocodeProvider)

    composeRule.clickOnDialogOption("OpenCage")
    composeRule
        .onNodeWithText(app.getString(R.string.preferencesAdvancedOpencagePrivacyDialogAccept))
        .performClick()

    composeRule.writeToPreference(R.string.preferencesOpencageGeocoderApiKey, "geocodeAPIKey")

    clickBack()

    composeRule.clickOnPreference(R.string.configurationManagement)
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
    composeRule.clickOnPreference(R.string.preferencesMap)
    // The title: the drawer's "Map" is clickable
    composeRule
        .onNode(hasText(app.getString(R.string.preferencesMap)) and !hasClickAction())
        .assertIsDisplayed()
    val rotation = composeRule.preference(R.string.preferencesEnableMapRotation)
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
  fun a_value_that_cant_be_saved_is_refused_with_why() {
    composeRule.clickOnPreference(R.string.preferencesServer)
    composeRule.clickOnPreference(R.string.preferencesProfileId)
    composeRule.clickOnDialogOption(app.getString(R.string.mode_mqtt_private_label))
    val port =
        PreferenceManager.getDefaultSharedPreferences(app).getInt(Preferences::port.name, 8883)
    composeRule.clickOnPreference(R.string.preferencesPort)
    composeRule.onNodeWithTag(PreferenceTestTags.TEXT_FIELD).performTextReplacement("70000")
    composeRule.onNodeWithText(app.getString(android.R.string.ok)).performClick()
    composeRule
        .onNodeWithText(app.getString(R.string.preferencesPortValidationError))
        .assertIsDisplayed()
    composeRule.onNodeWithTag(PreferenceTestTags.TEXT_FIELD).performTextReplacement("1883")
    composeRule.onNodeWithText(app.getString(android.R.string.ok)).performClick()
    composeRule.onNodeWithTag(PreferenceTestTags.TEXT_FIELD).assertDoesNotExist()
    composeRule.preference(R.string.preferencesPort).assert(hasText("1883"))
    assertEquals(
        1883,
        PreferenceManager.getDefaultSharedPreferences(app).getInt(Preferences::port.name, port),
    )
  }

  @Test
  fun allowing_external_configuration_is_confirmed_first() {
    PreferenceManager.getDefaultSharedPreferences(app)
        .edit()
        .putBoolean(Preferences::allowConfigurationByURIAndConfigFile.name, false)
        .commit()
    composeRule.clickOnPreference(R.string.preferencesRemoteControl)
    val allow = composeRule.preference(R.string.preferencesAllowConfigurationByURIAndConfigFile)
    allow.performClick()
    composeRule.onNodeWithText(app.getString(R.string.cancel)).performClick()
    allow.assertIsOff()
    allow.performClick()
    composeRule.onNodeWithText(app.getString(R.string.enable)).performClick()
    allow.assertIsOn()
    assertEquals(
        true,
        PreferenceManager.getDefaultSharedPreferences(app)
            .getBoolean(Preferences::allowConfigurationByURIAndConfigFile.name, false),
    )
  }

  @Test
  fun default_geocoder_is_selected() {
    composeRule.clickOnPreference(R.string.preferencesAdvanced)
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
    composeRule.preference(R.string.preferencesReverseGeocodeProvider).assert(hasText(expected))
  }
}
