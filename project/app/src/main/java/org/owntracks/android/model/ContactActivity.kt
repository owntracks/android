package org.owntracks.android.model

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import org.owntracks.android.R
import org.owntracks.android.location.activity.MotionActivity

/** How a contact is moving, as shown to the user. */
enum class ContactActivity(
    private val motionActivity: MotionActivity,
    @param:StringRes private val labelRes: Int,
    @param:DrawableRes private val iconRes: Int,
) {
  // Any vehicle: a car, bus or train can't be told apart, so this never says "driving"
  IN_VEHICLE(
      MotionActivity.AUTOMOTIVE,
      R.string.contactActivityInVehicle,
      R.drawable.ic_baseline_commute_24,
  ),
  CYCLING(
      MotionActivity.CYCLING,
      R.string.contactActivityCycling,
      R.drawable.ic_baseline_directions_bike_24,
  ),
  RUNNING(
      MotionActivity.RUNNING,
      R.string.contactActivityRunning,
      R.drawable.ic_baseline_directions_run_24,
  ),
  WALKING(
      MotionActivity.WALKING,
      R.string.contactActivityWalking,
      R.drawable.ic_baseline_directions_walk_24,
  ),
  NOT_MOVING(
      MotionActivity.STATIONARY,
      R.string.contactActivityNotMoving,
      R.drawable.ic_baseline_man_24,
  );

  fun label(context: Context): String = context.getString(labelRes)

  fun icon(context: Context): Drawable? = AppCompatResources.getDrawable(context, iconRes)

  companion object {
    /** Older fixes say nothing reliable about how someone is moving now. */
    const val MAX_AGE_SECONDS = 10 * 60L

    /**
     * The activity to show for a location message's `motionactivities`, or null if there's none or
     * it's not one we know. Only the first value is used: OwnTracks iOS may send several, most
     * likely first.
     */
    fun from(motionActivities: List<String>?): ContactActivity? =
        motionActivities?.firstOrNull()?.let { value ->
          entries.firstOrNull { it.motionActivity.value == value }
        }

    fun isStale(locationTimestampSeconds: Long, nowSeconds: Long): Boolean =
        nowSeconds - locationTimestampSeconds > MAX_AGE_SECONDS
  }
}
