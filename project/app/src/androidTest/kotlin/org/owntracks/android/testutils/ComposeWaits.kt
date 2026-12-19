package org.owntracks.android.testutils

import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import kotlin.time.Duration

/**
 * Waits until the Compose node tagged [tag] shows text containing [text]: the Compose counterpart
 * of [waitUntilViewContains], for values that pass through intermediate states before settling.
 */
fun ComposeTestRule.waitUntilTaggedTextContains(
    tag: String,
    text: String,
    timeout: Duration = TIMEOUT,
) {
  try {
    waitUntil(timeout.inWholeMilliseconds) {
      onAllNodes(hasTestTag(tag) and hasText(text, substring = true), useUnmergedTree = true)
          .fetchSemanticsNodes()
          .isNotEmpty()
    }
  } catch (e: Throwable) {
    val shown =
        onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().map {
          it.config.getOrNull(SemanticsProperties.Text)?.joinToString()
        }
    throw AssertionError(
        "Timed out after $timeout waiting for '$tag' to contain '$text'; it shows $shown",
        e,
    )
  }
}

fun ComposeTestRule.waitUntilTaggedTextContains(
    tag: String,
    @StringRes stringId: Int,
    timeout: Duration = TIMEOUT,
) =
    waitUntilTaggedTextContains(
        tag,
        getInstrumentation().targetContext.getString(stringId),
        timeout,
    )
