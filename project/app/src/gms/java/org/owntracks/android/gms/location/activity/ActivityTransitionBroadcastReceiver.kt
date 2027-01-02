package org.owntracks.android.gms.location.activity

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.owntracks.android.data.repos.MotionActivityRepo
import timber.log.Timber

/** Receives activity transitions from Play services and records the current activity. */
@AndroidEntryPoint
class ActivityTransitionBroadcastReceiver : BroadcastReceiver() {
  @Inject lateinit var motionActivityRepo: MotionActivityRepo

  override fun onReceive(context: Context, intent: Intent) {
    val result = ActivityTransitionResult.extractResult(intent) ?: return
    result.transitionEvents
        .sortedBy { it.elapsedRealTimeNanos }
        .forEach { event ->
          val activity = motionActivityFor(event.activityType)
          Timber.v(
              "Activity transition: type=${event.activityType} transition=${event.transitionType} activity=$activity",
          )
          if (activity != null) {
            if (event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER) {
              motionActivityRepo.onActivityEntered(activity)
            } else {
              motionActivityRepo.onActivityExited(activity)
            }
          }
        }
  }
}
