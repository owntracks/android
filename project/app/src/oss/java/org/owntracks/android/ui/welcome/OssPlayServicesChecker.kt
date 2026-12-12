package org.owntracks.android.ui.welcome

import android.app.Activity
import javax.inject.Inject

/** This build doesn't use Play Services, so it never needs fixing. */
class OssPlayServicesChecker @Inject constructor() : PlayServicesChecker {
  override fun status() = PlayServicesStatus(available = true)

  override fun showResolution(activity: Activity) = false
}
