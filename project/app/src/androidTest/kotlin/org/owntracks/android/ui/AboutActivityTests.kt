package org.owntracks.android.ui

import android.app.Activity.RESULT_OK
import android.app.Instrumentation
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasData
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import dagger.hilt.android.testing.HiltAndroidTest
import org.hamcrest.Matchers.allOf
import org.junit.Test
import org.owntracks.android.BuildConfig
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.ui.preferences.about.AboutActivity
import org.owntracks.android.ui.preferences.about.AboutTestTags
import org.owntracks.android.ui.preferences.about.LIBRARIES

@SmallTest
@HiltAndroidTest
class AboutActivityTests : TestWithAnActivity<AboutActivity>() {
  private fun string(@StringRes id: Int) = getInstrumentation().targetContext.getString(id)

  /** Scrolls the About screen to [text], and taps it. */
  private fun tap(text: String) {
    composeRule.onNodeWithTag(AboutTestTags.LIST).performScrollToNode(hasText(text))
    composeRule.onNodeWithText(text).performClick()
  }

  /** Taps [link] and checks that it opens [url]. */
  private fun assertOpens(@StringRes link: Int, @StringRes url: Int) {
    val matcher = allOf(hasAction(Intent.ACTION_VIEW), hasData(string(url)))
    intending(matcher).respondWith(Instrumentation.ActivityResult(RESULT_OK, null))
    tap(string(link))
    intended(matcher)
  }

  @Test
  fun shows_the_version_and_commit() {
    composeRule
        .onNodeWithTag(AboutTestTags.VERSION)
        .assertTextContains(string(R.string.version), substring = true)
    composeRule
        .onNodeWithTag(AboutTestTags.COMMIT)
        .assertTextContains(BuildConfig.GIT_COMMIT, substring = true)
  }

  @Test
  fun changelog_link_opens_site() =
      assertOpens(R.string.preferencesChangelog, R.string.changelogUrl)

  @Test
  fun documentation_link_opens_site() =
      assertOpens(R.string.preferencesDocumentation, R.string.documentationUrl)

  @Test fun source_link_opens_site() = assertOpens(R.string.preferencesRepository, R.string.repoUrl)

  @Test
  fun translation_link_opens_site() =
      assertOpens(R.string.aboutTranslations, R.string.translationContributionUrl)

  @Test fun issue_link_opens_site() = assertOpens(R.string.aboutIssuesTitle, R.string.issueUrl)

  @Test
  fun every_library_in_the_build_is_listed_once_expanded() {
    val list = composeRule.onNodeWithTag(AboutTestTags.LIST)
    list.performScrollToNode(hasTestTag(AboutTestTags.ALL_LIBRARIES))
    // Collapsed, they aren't listed
    composeRule.onAllNodesWithText("okhttp").assertCountEquals(0)
    composeRule.onNodeWithTag(AboutTestTags.ALL_LIBRARIES).performClick()
    list.performScrollToNode(hasText("okhttp"))
    composeRule.onNodeWithText("okhttp").assertIsDisplayed()
  }

  @Test
  fun libraries_are_listed_and_link_to_their_sites() {
    val library = LIBRARIES.last()
    composeRule.onNodeWithTag(AboutTestTags.LIST).performScrollToNode(hasText(library.name))
    composeRule.onNodeWithText(library.name).assertIsDisplayed()
    val matcher = allOf(hasAction(Intent.ACTION_VIEW), hasData(library.url))
    intending(matcher).respondWith(Instrumentation.ActivityResult(RESULT_OK, null))
    tap(library.name)
    intended(matcher)
  }
}
