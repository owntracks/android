package org.owntracks.android.data.repos

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.owntracks.android.location.activity.MotionActivity
import timber.log.Timber

@Singleton
class MotionActivityRepo @Inject constructor() {
  /** The device user's current activity, or null if it isn't known. */
  val currentActivity: StateFlow<MotionActivity?>
    get() = mutableCurrentActivity

  private val mutableCurrentActivity = MutableStateFlow<MotionActivity?>(null)

  fun onActivityEntered(activity: MotionActivity) {
    Timber.d("Motion activity entered: $activity")
    mutableCurrentActivity.value = activity
  }

  /**
   * Leaving an activity only clears it if it's still the current one: the exit of the previous
   * activity can arrive after the entry of the next.
   */
  fun onActivityExited(activity: MotionActivity) {
    Timber.d("Motion activity exited: $activity")
    mutableCurrentActivity.compareAndSet(activity, null)
  }

  fun clear() {
    mutableCurrentActivity.value = null
  }
}
