package org.owntracks.android.testutils

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import kotlin.time.Duration.Companion.seconds
import org.owntracks.android.ui.preferences.load.LoadTestTags

/**
 * The running test's Compose rule, for helpers outside the test class, such as those that set up a
 * connection by importing a configuration. [TestWithAnActivity] sets it.
 */
lateinit var activeComposeRule: ComposeTestRule

/** How long a configuration can take to load, which may mean fetching it from a server. */
private val IMPORT_TIMEOUT = 10.seconds

/** Waits until the configuration import screen has loaded its configuration and can apply it. */
fun ComposeTestRule.waitUntilImportCanBeApplied() =
    waitUntil(IMPORT_TIMEOUT.inWholeMilliseconds) {
      onAllNodes(hasTestTag(LoadTestTags.APPLY)).fetchSemanticsNodes().isNotEmpty()
    }

/** Waits until the configuration import screen can apply its configuration, and applies it. */
fun applyImportedConfiguration(composeRule: ComposeTestRule = activeComposeRule) {
  composeRule.waitUntilImportCanBeApplied()
  composeRule.onNode(hasTestTag(LoadTestTags.APPLY)).performClick()
}
