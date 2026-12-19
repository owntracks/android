package org.owntracks.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import org.owntracks.android.R

/**
 * The navigation drawer's items, in order. The View drawer is built from `menu/drawer_navigation`
 * and the Compose one ([AppNavigationDrawer]) from this, so keep the two in step.
 *
 * @property menuItemId the matching item in `menu/drawer_navigation`
 * @property secondary whether it's in the menu's second group, below the divider
 */
enum class DrawerDestination(
    @param:IdRes val menuItemId: Int,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val secondary: Boolean,
) {
  MAP(R.id.nav_map, R.string.title_activity_map, R.drawable.ic_baseline_layers_24, false),
  CONTACTS(
      R.id.nav_contacts,
      R.string.title_activity_contacts,
      R.drawable.ic_baseline_supervisor_account_24,
      false,
  ),
  WAYPOINTS(
      R.id.nav_waypoints,
      R.string.title_activity_waypoints,
      R.drawable.ic_baseline_adjust_24,
      false,
  ),
  STATUS(R.id.nav_status, R.string.title_activity_status, R.drawable.ic_baseline_beenhere_24, true),
  PREFERENCES(
      R.id.nav_preferences,
      R.string.title_activity_preferences,
      R.drawable.ic_baseline_settings_24,
      true,
  ),
  ABOUT(R.id.nav_about, R.string.title_activity_about, R.drawable.ic_baseline_info_24, true),
  EXIT(R.id.nav_exit, R.string.title_exit, R.drawable.ic_baseline_power_settings_new_24, true),
}
