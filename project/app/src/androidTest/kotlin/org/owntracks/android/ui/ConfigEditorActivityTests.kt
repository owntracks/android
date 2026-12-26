package org.owntracks.android.ui

import android.app.Instrumentation
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.anyIntent
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import dagger.hilt.android.testing.HiltAndroidTest
import org.hamcrest.Matchers.allOf
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.waitUntilTaggedTextContains
import org.owntracks.android.testutils.waitUntilTextShown
import org.owntracks.android.ui.preferences.editor.EditorActivity
import org.owntracks.android.ui.preferences.editor.EditorTestTags

@MediumTest
@HiltAndroidTest
class ConfigEditorActivityTests : TestWithAnActivity<EditorActivity>(startActivity = false) {
  private fun string(@StringRes id: Int) = getInstrumentation().targetContext.getString(id)

  private fun openMenuItem(@StringRes item: Int) {
    composeRule.onNodeWithContentDescription(string(R.string.logViewerMoreOptions)).performClick()
    composeRule.onNodeWithText(string(item)).performClick()
  }

  @Test
  fun configuration_management_can_edit_a_set_type() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule
        .onNodeWithTag(EditorTestTags.KEY)
        .performTextInput(Preferences::experimentalFeatures.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("this, that,    other")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"experimentalFeatures": [""",
    )
  }

  @Test
  fun configuration_management_can_edit_the_mode() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule.onNodeWithTag(EditorTestTags.KEY).performTextInput(Preferences::mode.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("0")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, """"mode": 0""")
  }

  @Test
  fun configuration_management_can_edit_the_mode_to_a_default() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule.onNodeWithTag(EditorTestTags.KEY).performTextInput(Preferences::mode.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("not a number")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, """"mode": 0""")
  }

  @Test
  fun configuration_management_can_edit_the_mqtt_protocol_level() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule
        .onNodeWithTag(EditorTestTags.KEY)
        .performTextInput(Preferences::mqttProtocolLevel.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("4")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"mqttProtocolLevel": 4""",
    )
  }

  @Test
  fun configuration_management_can_edit_the_mqtt_protocol_level_to_a_default() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule
        .onNodeWithTag(EditorTestTags.KEY)
        .performTextInput(Preferences::mqttProtocolLevel.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("not a number")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"mqttProtocolLevel": 3""",
    )
  }

  @Test
  fun configuration_management_can_edit_a_string_type() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule.onNodeWithTag(EditorTestTags.KEY).performTextInput(Preferences::host.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("example.com")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()

    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"host": "example.com"""",
    )
  }

  @Test
  fun configuration_management_can_edit_a_boolean_type() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule.onNodeWithTag(EditorTestTags.KEY).performTextInput(Preferences::cmd.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("false")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"cmd": false""",
    )
  }

  @Test
  fun configuration_management_can_edit_a_float_type() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule
        .onNodeWithTag(EditorTestTags.KEY)
        .performTextInput(Preferences::osmTileScaleFactor.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("0.5")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()

    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"osmTileScaleFactor": 0.5""",
    )
  }

  @Test
  fun configuration_management_shows_an_error_when_putting_a_non_float_into_a_float() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule
        .onNodeWithTag(EditorTestTags.KEY)
        .performTextInput(Preferences::osmTileScaleFactor.name)
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("not a float")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTextShown(R.string.preferencesEditorValueError)
  }

  @Test
  fun configuration_management_shows_an_error_when_setting_an_invalid_key() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule.onNodeWithTag(EditorTestTags.KEY).performTextInput("Not a valid key")
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("not a float")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTextShown(R.string.preferencesEditorKeyError)
  }

  @Test
  fun configuration_management_suggests_keys_that_start_with_what_is_typed() {
    launchActivity()
    openMenuItem(R.string.preferencesEditor)
    composeRule.onNodeWithTag(EditorTestTags.KEY).performTextInput("osmTile")
    composeRule.onNodeWithText(Preferences::osmTileScaleFactor.name).performClick()
    composeRule
        .onNodeWithTag(EditorTestTags.KEY)
        .assertTextEquals(
            string(R.string.preferencesEditorKey),
            Preferences::osmTileScaleFactor.name,
        )
    composeRule.onNodeWithTag(EditorTestTags.VALUE).performTextInput("0.75")
    composeRule.onNodeWithText(string(R.string.accept)).performClick()
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"osmTileScaleFactor": 0.75""",
    )
  }

  @Test
  fun editorActivityShowsDefaultConfig() {
    launchActivity()
    composeRule.waitUntilTaggedTextContains(
        EditorTestTags.EFFECTIVE_CONFIGURATION,
        """"_type": "configuration"""",
    )
  }

  @Test
  fun configuration_management_can_be_exported() {
    launchActivity()
    intending(anyIntent())
        .respondWith(Instrumentation.ActivityResult(0, Intent().apply { putExtra("foo", "bar") }))
    openMenuItem(R.string.exportConfiguration)
    intended(
        allOf(
            hasAction(Intent.ACTION_CREATE_DOCUMENT),
            hasExtra(Intent.EXTRA_TITLE, "config.otrc"),
        ),
    )
  }
}
