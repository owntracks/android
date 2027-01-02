package org.owntracks.android.gms.location.activity

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityRecognitionClient
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import org.owntracks.android.location.activity.MotionActivity
import org.owntracks.android.location.activity.MotionActivityClient
import timber.log.Timber

/**
 * Subscribes to the Activity Transition API, which delivers its events to
 * [ActivityTransitionBroadcastReceiver].
 *
 * ON_FOOT isn't subscribed to: it's reported alongside WALKING or RUNNING, and would overwrite the
 * more specific of the two.
 */
class GMSMotionActivityClient(
    private val context: Context,
    private val activityRecognitionClient: ActivityRecognitionClient,
) : MotionActivityClient {
  override fun start() {
    // Below Android 10 the permission is granted at install time
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) !=
                PackageManager.PERMISSION_GRANTED
    ) {
      Timber.w("Missing activity recognition permission, not requesting activity transitions")
      return
    }
    val request =
        ActivityTransitionRequest(
            SUBSCRIBED_ACTIVITY_TYPES.flatMap { activityType ->
              listOf(
                      ActivityTransition.ACTIVITY_TRANSITION_ENTER,
                      ActivityTransition.ACTIVITY_TRANSITION_EXIT,
                  )
                  .map {
                    ActivityTransition.Builder()
                        .setActivityType(activityType)
                        .setActivityTransition(it)
                        .build()
                  }
            },
        )
    try {
      activityRecognitionClient
          .requestActivityTransitionUpdates(request, getPendingIntent())
          .addOnSuccessListener { Timber.i("Activity transition updates requested") }
          .addOnFailureListener { Timber.e(it, "Failed to request activity transition updates") }
    } catch (e: SecurityException) {
      Timber.e(e, "Not allowed to request activity transition updates")
    }
  }

  override fun stop() {
    try {
      activityRecognitionClient
          .removeActivityTransitionUpdates(getPendingIntent())
          .addOnSuccessListener { Timber.d("Activity transition updates removed") }
          .addOnFailureListener { Timber.e(it, "Failed to remove activity transition updates") }
    } catch (e: SecurityException) {
      // Without the permission nothing can have been requested, so there's nothing to remove
      Timber.d(e, "Not allowed to remove activity transition updates")
    }
  }

  // Must be mutable: Play services adds the transition result to it
  private fun getPendingIntent(): PendingIntent =
      PendingIntent.getBroadcast(
          context,
          0,
          Intent(context, ActivityTransitionBroadcastReceiver::class.java),
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
          } else {
            PendingIntent.FLAG_UPDATE_CURRENT
          },
      )

  companion object {
    private val SUBSCRIBED_ACTIVITY_TYPES =
        listOf(
            DetectedActivity.IN_VEHICLE,
            DetectedActivity.ON_BICYCLE,
            DetectedActivity.WALKING,
            DetectedActivity.RUNNING,
            DetectedActivity.STILL,
        )

    fun create(context: Context): MotionActivityClient =
        GMSMotionActivityClient(context, ActivityRecognition.getClient(context))
  }
}

/** Maps a Play services [DetectedActivity] type to what's sent, or null if nothing is sent. */
fun motionActivityFor(detectedActivityType: Int): MotionActivity? =
    when (detectedActivityType) {
      DetectedActivity.IN_VEHICLE -> MotionActivity.AUTOMOTIVE
      DetectedActivity.ON_BICYCLE -> MotionActivity.CYCLING
      DetectedActivity.WALKING,
      DetectedActivity.ON_FOOT -> MotionActivity.WALKING
      DetectedActivity.RUNNING -> MotionActivity.RUNNING
      DetectedActivity.STILL -> MotionActivity.STATIONARY
      else -> null // TILTING, UNKNOWN
    }
