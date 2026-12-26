package org.owntracks.android.testutils

import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import kotlin.time.Duration
import org.owntracks.android.ui.preferences.editor.EditorTestTags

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

/**
 * Waits until row [index] of the lazy list tagged [listTag] shows [text] in its node tagged
 * [textTag], scrolling the list to the row. Rows are tagged [rowTagPrefix] followed by their index.
 */
fun ComposeTestRule.waitUntilListRowShows(
    listTag: String,
    rowTagPrefix: String,
    index: Int,
    textTag: String,
    text: String,
    timeout: Duration = TIMEOUT,
) {
  val inRow = hasTestTag(textTag) and hasAnyAncestor(hasTestTag(rowTagPrefix + index))
  try {
    waitUntil(timeout.inWholeMilliseconds) {
      scrolledTo(listTag, index) &&
          onAllNodes(inRow and hasText(text), useUnmergedTree = true)
              .fetchSemanticsNodes()
              .isNotEmpty()
    }
  } catch (e: Throwable) {
    val shown =
        onAllNodes(inRow, useUnmergedTree = true).fetchSemanticsNodes().map {
          it.config.getOrNull(SemanticsProperties.Text)?.joinToString()
        }
    throw AssertionError(
        "Timed out after $timeout waiting for row $index of '$listTag' to show '$text' as " +
            "'$textTag'; it shows $shown",
        e,
    )
  }
}

/**
 * Waits until the lazy list tagged [listTag] has exactly [size] rows, rows being tagged
 * [rowTagPrefix] followed by their index. An empty list is one that isn't shown at all.
 */
fun ComposeTestRule.waitUntilListSize(
    listTag: String,
    rowTagPrefix: String,
    size: Int,
    timeout: Duration = TIMEOUT,
) {
  fun exists(matcher: SemanticsMatcher) =
      onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
  try {
    waitUntil(timeout.inWholeMilliseconds) {
      if (size == 0) {
        !exists(hasTestTag(listTag))
      } else {
        // With the last row scrolled into view, a row after it would be composed too
        scrolledTo(listTag, size - 1) &&
            exists(hasTestTag(rowTagPrefix + (size - 1))) &&
            !exists(hasTestTag(rowTagPrefix + size))
      }
    }
  } catch (e: Throwable) {
    throw AssertionError("Timed out after $timeout waiting for '$listTag' to have $size rows", e)
  }
}

private fun ComposeTestRule.scrolledTo(listTag: String, index: Int): Boolean =
    try {
      onNode(hasTestTag(listTag)).performScrollToIndex(index)
      true
    } catch (_: Throwable) {
      false
    }

/** Waits until text [stringId] is shown, such as a list's placeholder. */
fun ComposeTestRule.waitUntilTextShown(@StringRes stringId: Int, timeout: Duration = TIMEOUT) {
  val text = getInstrumentation().targetContext.getString(stringId)
  try {
    waitUntil(timeout.inWholeMilliseconds) {
      onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }
  } catch (e: Throwable) {
    throw AssertionError("Timed out after $timeout waiting for '$text' to be shown", e)
  }
}

/** Waits until text [stringId] isn't shown, such as a list's placeholder once it has rows. */
fun ComposeTestRule.waitUntilTextNotShown(@StringRes stringId: Int, timeout: Duration = TIMEOUT) {
  val text = getInstrumentation().targetContext.getString(stringId)
  try {
    waitUntil(timeout.inWholeMilliseconds) {
      onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty()
    }
  } catch (e: Throwable) {
    throw AssertionError("Timed out after $timeout waiting for '$text' to go", e)
  }
}

/** The configuration the configuration editor shows, once it's loaded. */
fun ComposeTestRule.effectiveConfiguration(): String {
  waitUntilTaggedTextContains(EditorTestTags.EFFECTIVE_CONFIGURATION, "\"_type\"")
  return onNode(hasTestTag(EditorTestTags.EFFECTIVE_CONFIGURATION), useUnmergedTree = true)
      .fetchSemanticsNode()
      .config[SemanticsProperties.Text]
      .joinToString()
}
