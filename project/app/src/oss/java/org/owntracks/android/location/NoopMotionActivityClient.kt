package org.owntracks.android.location

import org.owntracks.android.location.activity.MotionActivityClient
import timber.log.Timber

/** There's no activity recognition without Google Play services, so no activity is ever sent. */
class NoopMotionActivityClient : MotionActivityClient {
  override fun start() {
    Timber.d("Motion activity recognition is not available in this flavor")
  }

  override fun stop() {}
}
