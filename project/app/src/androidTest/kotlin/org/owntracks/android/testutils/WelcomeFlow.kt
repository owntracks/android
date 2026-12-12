package org.owntracks.android.testutils

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.adevinta.android.barista.interaction.PermissionGranter.allowPermissionsIfNeeded
import org.owntracks.android.ui.welcome.WelcomeTestTags

/** Drives the welcome flow through its Compose semantics. */
class WelcomeFlow(private val composeRule: ComposeTestRule) {
  private fun string(@StringRes id: Int) =
      InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

  fun assertHeading(@StringRes heading: Int) {
    composeRule.onNode(hasText(string(heading)) and isHeading()).assertIsDisplayed()
  }

  fun assertShown(@StringRes text: Int) {
    composeRule.onNodeWithText(string(text)).assertIsDisplayed()
  }

  fun assertNotShown(@StringRes text: Int) {
    composeRule.onAllNodesWithText(string(text)).assertCountEquals(0)
  }

  fun assertNextShown() {
    composeRule.onNodeWithTag(WelcomeTestTags.NEXT).assertIsDisplayed()
  }

  fun assertDoneShown() {
    composeRule.onNodeWithTag(WelcomeTestTags.DONE).assertIsDisplayed()
  }

  private fun nextShown() =
      composeRule.onAllNodesWithTag(WelcomeTestTags.NEXT).fetchSemanticsNodes().isNotEmpty()

  fun clickNext() {
    composeRule.onNodeWithTag(WelcomeTestTags.NEXT).performClick()
    composeRule.waitForIdle()
  }

  fun clickDone() {
    composeRule.onNodeWithTag(WelcomeTestTags.DONE).performClick()
    composeRule.waitForIdle()
  }

  fun click(@StringRes text: Int) {
    composeRule.onNodeWithText(string(text)).performClick()
    composeRule.waitForIdle()
  }

  fun assertTagNotShown(testTag: String) {
    composeRule.onAllNodesWithTag(testTag).assertCountEquals(0)
  }

  fun clickTag(testTag: String) {
    composeRule.onNodeWithTag(testTag).performClick()
    composeRule.waitForIdle()
  }

  /** Unless the permission page already offers Next, asks for [permission] and grants it. */
  private fun grantPermissionIfNeeded(requestButtonTag: String, permission: String) {
    composeRule.waitForIdle()
    if (nextShown()) return
    clickTag(requestButtonTag)
    allowPermissionsIfNeeded(permission)
    composeRule.waitUntil(TIMEOUT.inWholeMilliseconds) { nextShown() }
  }

  fun grantLocationPermissionIfNeeded() =
      grantPermissionIfNeeded(
          WelcomeTestTags.LOCATION_PERMISSION_REQUEST,
          android.Manifest.permission.ACCESS_FINE_LOCATION,
      )

  fun grantNotificationPermissionIfNeeded() =
      grantPermissionIfNeeded(
          WelcomeTestTags.NOTIFICATION_PERMISSION_REQUEST,
          android.Manifest.permission.POST_NOTIFICATIONS,
      )
}
