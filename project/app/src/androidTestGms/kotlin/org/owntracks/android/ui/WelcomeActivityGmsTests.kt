package org.owntracks.android.ui

import android.os.Build
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.owntracks.android.R
import org.owntracks.android.testutils.TestWithAnActivity
import org.owntracks.android.testutils.WelcomeFlow
import org.owntracks.android.ui.welcome.WelcomeActivity

@MediumTest
@HiltAndroidTest
class WelcomeActivityGmsTests : TestWithAnActivity<WelcomeActivity>() {
  @get:Rule(order = 0) override var hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

  private val welcome by lazy { WelcomeFlow(composeRule) }

  @Test
  @SdkSuppress(minSdkVersion = 24, maxSdkVersion = 33)
  fun welcome_activity_displays_correct_fragments() {
    // On AOSP images without GMS, the Play Services page blocks navigation and the finish page is
    // unreachable. Skip rather than fail on such devices.
    Assume.assumeTrue(
        "Google Play Services not available",
        GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(
                InstrumentationRegistry.getInstrumentation().targetContext,
            ) == ConnectionResult.SUCCESS,
    )

    welcome.assertHeading(R.string.welcome_heading)
    welcome.clickNext()

    welcome.assertHeading(R.string.welcome_connection_setup_title)
    welcome.assertShown(R.string.welcome_connection_setup_description)
    welcome.clickNext()

    welcome.assertShown(R.string.welcome_location_permission_description)
    welcome.grantLocationPermissionIfNeeded()
    welcome.clickNext()

    // The notification permission page is only shown on Android 13+
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      welcome.assertShown(R.string.welcome_notification_permission_description)
      welcome.grantNotificationPermissionIfNeeded()
      welcome.clickNext()
    }

    welcome.assertHeading(R.string.done_heading)
    welcome.assertShown(R.string.enjoy_description)
    welcome.assertShown(R.string.welcome_finish_open_preferences_button_label)
    welcome.assertDoneShown()
  }
}
