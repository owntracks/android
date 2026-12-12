package org.owntracks.android.ui

import android.content.Intent.ACTION_CHOOSER
import android.content.Intent.ACTION_SEND
import android.content.Intent.EXTRA_INTENT
import android.content.Intent.EXTRA_TITLE
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.matcher.BundleMatchers.hasEntry
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtras
import androidx.test.espresso.intent.matcher.IntentMatchers.hasFlag
import androidx.test.espresso.intent.matcher.IntentMatchers.hasType
import androidx.test.filters.MediumTest
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.`is`
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.ui.status.logs.LogViewerActivity

@MediumTest
@HiltAndroidTest
class LogViewerActivityTests : TestWithAnActivity<LogViewerActivity>() {
  @get:Rule(order = 0) override var hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

  private fun string(id: Int) = baristaRule.activityTestRule.activity.getString(id)

  @Test
  fun log_viewer_activity_shows_title() {
    composeRule.onNodeWithText(string(R.string.logViewerActivityTitle)).assertIsDisplayed()
  }

  @Test
  fun log_viewer_activity_export_fires_intent() {
    composeRule.onNodeWithText(string(R.string.shareLogs), useUnmergedTree = true).performClick()
    intended(
        allOf(
            hasAction(ACTION_CHOOSER),
            hasExtras(
                allOf(
                    hasEntry(
                        EXTRA_TITLE,
                        string(R.string.exportLogFilePrompt),
                    ),
                    hasEntry(
                        `is`(EXTRA_INTENT),
                        allOf(
                            hasAction(ACTION_SEND),
                            hasFlag(FLAG_GRANT_READ_URI_PERMISSION),
                            hasType("text/plain"),
                        ),
                    ),
                ),
            ),
        ),
    )
  }
}
