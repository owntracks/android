package org.owntracks.android.ui.welcome

import android.app.Activity
import androidx.annotation.StringRes

/** Whether Google Play Services is usable, for the welcome flow's Play Services page. */
interface PlayServicesChecker {
  fun status(): PlayServicesStatus

  /** Shows Google's dialog that fixes Play Services. False when there is no dialog to show. */
  fun showResolution(activity: Activity): Boolean
}

/**
 * @property fixAvailable whether [PlayServicesChecker.showResolution] can fix it
 * @property message describes the status, or null when there is nothing to say
 */
data class PlayServicesStatus(
    val available: Boolean,
    val fixAvailable: Boolean = false,
    @StringRes val message: Int? = null,
)
