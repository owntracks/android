package org.owntracks.android.testutils

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.time.Duration.Companion.seconds
import org.owntracks.android.R
import org.owntracks.android.ui.waypoint.WaypointTestTags

/** Long enough for a slow emulator to start the editor and load a waypoint from Room. */
private val EDITOR_TIMEOUT = 20.seconds

/** Drives the waypoint editor through its Compose semantics. */
class WaypointEditor(private val composeRule: ComposeTestRule) {
  private fun string(@StringRes id: Int) =
      InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

  /**
   * Whether the editor is showing. On a screen with no Compose hierarchy at all, the test rule
   * reports that by throwing.
   */
  private fun isOpen() =
      try {
        composeRule
            .onAllNodesWithTag(WaypointTestTags.DESCRIPTION)
            .fetchSemanticsNodes()
            .isNotEmpty()
      } catch (_: IllegalStateException) {
        false
      }

  /** Waits for the editor to open, as starting an activity is asynchronous. */
  fun waitUntilOpen() {
    composeRule.waitUntil(EDITOR_TIMEOUT.inWholeMilliseconds) { isOpen() }
  }

  /** Waits for the editor to close, which it does once a save or delete is stored. */
  fun waitUntilClosed() {
    composeRule.waitUntil(EDITOR_TIMEOUT.inWholeMilliseconds) { !isOpen() }
  }

  fun fill(description: String, latitude: String, longitude: String, radius: String) {
    waitUntilOpen()
    composeRule.onNodeWithTag(WaypointTestTags.DESCRIPTION).performTextReplacement(description)
    composeRule.onNodeWithTag(WaypointTestTags.LATITUDE).performTextReplacement(latitude)
    composeRule.onNodeWithTag(WaypointTestTags.LONGITUDE).performTextReplacement(longitude)
    composeRule.onNodeWithTag(WaypointTestTags.RADIUS).performTextReplacement(radius)
  }

  fun setLatitude(latitude: String) {
    composeRule.onNodeWithTag(WaypointTestTags.LATITUDE).performTextReplacement(latitude)
  }

  fun assertField(testTag: String, contains: String) {
    waitUntilOpen()
    // Wait out the load of an existing waypoint, which starts with empty fields.
    composeRule.waitUntil(EDITOR_TIMEOUT.inWholeMilliseconds) {
      composeRule
          .onAllNodes(hasTestTag(testTag) and hasText(contains, substring = true))
          .fetchSemanticsNodes()
          .isNotEmpty()
    }
  }

  fun assertError(@StringRes error: Int) {
    composeRule.onNodeWithText(string(error)).assertIsDisplayed()
  }

  fun assertSaveEnabled(enabled: Boolean) {
    composeRule.onNodeWithContentDescription(string(R.string.save)).run {
      if (enabled) assertIsEnabled() else assertIsNotEnabled()
    }
  }

  fun save() {
    composeRule.onNodeWithContentDescription(string(R.string.save)).performClick()
    waitUntilClosed()
  }

  fun delete() {
    composeRule.onNodeWithContentDescription(string(R.string.deleteWaypointTitle)).performClick()
    composeRule
        .onNodeWithText(string(R.string.deleteWaypointConfirmationButtonLabel))
        .performClick()
    waitUntilClosed()
  }
}

/** From the waypoints list, adds a waypoint through the editor. */
fun ComposeTestRule.addWaypoint(
    description: String,
    latitude: String,
    longitude: String,
    radius: String,
) {
  onNodeWithContentDescription(
          InstrumentationRegistry.getInstrumentation()
              .targetContext
              .getString(R.string.addWaypoint),
      )
      .performClick()
  WaypointEditor(this).run {
    fill(description, latitude, longitude, radius)
    save()
  }
}
