package org.owntracks.android.testutils

import androidx.annotation.StringRes
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import org.owntracks.android.ui.contacts.ContactsTestTags
import org.owntracks.android.ui.waypoints.WaypointsTestTags

/** Waits until the contacts list has [count] contacts. */
fun ComposeTestRule.waitUntilContactsShown(count: Int) =
    waitUntilListSize(ContactsTestTags.LIST, ContactsTestTags.ROW_PREFIX, count)

/** Waits until contact [index] shows [text] in its field tagged [tag], from [ContactsTestTags]. */
fun ComposeTestRule.waitUntilContactShows(index: Int, tag: String, text: String) =
    waitUntilListRowShows(ContactsTestTags.LIST, ContactsTestTags.ROW_PREFIX, index, tag, text)

fun ComposeTestRule.waitUntilContactShows(index: Int, tag: String, @StringRes text: Int) =
    waitUntilContactShows(index, tag, getInstrumentation().targetContext.getString(text))

/** Waits until the waypoints list has [count] waypoints. */
fun ComposeTestRule.waitUntilWaypointsShown(count: Int) =
    waitUntilListSize(WaypointsTestTags.LIST, WaypointsTestTags.ROW_PREFIX, count)

/** Waits until waypoint [index] is titled [title]. */
fun ComposeTestRule.waitUntilWaypointShows(index: Int, title: String) =
    waitUntilListRowShows(
        WaypointsTestTags.LIST,
        WaypointsTestTags.ROW_PREFIX,
        index,
        WaypointsTestTags.TITLE,
        title,
    )
