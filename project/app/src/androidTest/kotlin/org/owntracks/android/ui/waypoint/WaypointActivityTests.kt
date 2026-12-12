package org.owntracks.android.ui.waypoint

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.filters.SmallTest
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.WaypointEditor

@SmallTest
@HiltAndroidTest
class WaypointActivityTests : TestWithAnActivity<WaypointActivity>(true) {
  @get:Rule(order = 0) override var hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

  private val editor by lazy { WaypointEditor(composeRule) }

  @Test
  fun saveButtonIsDisabledWhileCoordinateIsInvalidAndRecoversWhenItIsFixed() {
    editor.fill("test waypoint", "1.2.3", "1.234", "100")
    editor.assertSaveEnabled(false)
    editor.assertError(R.string.invalidLatitudeError)
    editor.setLatitude("51.5")
    editor.assertSaveEnabled(true)
  }
}
