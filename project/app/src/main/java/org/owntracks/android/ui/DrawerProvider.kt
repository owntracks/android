package org.owntracks.android.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import javax.inject.Inject
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.services.worker.Scheduler
import org.owntracks.android.ui.contacts.ContactsActivity
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.preferences.PreferencesActivity
import org.owntracks.android.ui.preferences.about.AboutActivity
import org.owntracks.android.ui.status.StatusActivity
import org.owntracks.android.ui.tours.ToursActivity
import org.owntracks.android.ui.waypoints.WaypointsActivity

@ActivityScoped
class DrawerProvider
@Inject
constructor(@ActivityContext activity: Context?, private val scheduler: Scheduler) {
  private val activity: AppCompatActivity = activity as AppCompatActivity

  /** Goes to [destination], chosen from the drawer. */
  fun navigate(destination: DrawerDestination) {
    when (destination) {
      DrawerDestination.MAP -> navigateToActivity(MapActivity::class.java)
      DrawerDestination.CONTACTS -> navigateToActivity(ContactsActivity::class.java)
      DrawerDestination.WAYPOINTS -> navigateToActivity(WaypointsActivity::class.java)
      DrawerDestination.TOURS -> navigateToActivity(ToursActivity::class.java)
      DrawerDestination.STATUS -> navigateToActivity(StatusActivity::class.java)
      DrawerDestination.PREFERENCES -> navigateToActivity(PreferencesActivity::class.java)
      DrawerDestination.ABOUT -> navigateToActivity(AboutActivity::class.java)
      DrawerDestination.EXIT -> exitApp()
    }
  }

  private fun navigateToActivity(activityClass: Class<out Activity?>) {
    if (activity.javaClass != activityClass) {
      val intent = Intent(activity, activityClass)
      activity.startActivity(intent)
    }
  }

  private fun exitApp() {
    activity.stopService(Intent(activity, BackgroundService::class.java))
    activity.finishAffinity()
    scheduler.cancelAllTasks()
    Process.killProcess(Process.myPid())
  }
}
