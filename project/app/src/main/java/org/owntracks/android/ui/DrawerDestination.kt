package org.owntracks.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.owntracks.android.R

/**
 * The navigation drawer's items, in order.
 *
 * @property secondary whether it's in the second group, below the divider
 */
enum class DrawerDestination(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val secondary: Boolean,
) {
  MAP(R.string.title_activity_map, R.drawable.ic_baseline_layers_24, false),
  CONTACTS(
      R.string.title_activity_contacts,
      R.drawable.ic_baseline_supervisor_account_24,
      false,
  ),
  WAYPOINTS(
      R.string.title_activity_waypoints,
      R.drawable.ic_baseline_adjust_24,
      false,
  ),
  TOURS(R.string.title_activity_tours, R.drawable.baseline_share_location_24, false),
  STATUS(R.string.title_activity_status, R.drawable.ic_baseline_beenhere_24, true),
  PREFERENCES(
      R.string.title_activity_preferences,
      R.drawable.ic_baseline_settings_24,
      true,
  ),
  ABOUT(R.string.title_activity_about, R.drawable.ic_baseline_info_24, true),
  EXIT(R.string.title_exit, R.drawable.ic_baseline_power_settings_new_24, true),
}
