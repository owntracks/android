package org.owntracks.android.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Process
import android.view.View
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import javax.inject.Inject
import org.owntracks.android.R
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.services.worker.Scheduler
import org.owntracks.android.ui.contacts.ContactsActivity
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.preferences.PreferencesActivity
import org.owntracks.android.ui.preferences.about.AboutActivity
import org.owntracks.android.ui.status.StatusActivity
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.waypoints.WaypointsActivity

@ActivityScoped
class DrawerProvider
@Inject
constructor(@ActivityContext activity: Context?, private val scheduler: Scheduler) {
  private val activity: AppCompatActivity = activity as AppCompatActivity

  /**
   * Sets up the navigation drawer on a View screen: [drawerSheet], the `DrawerLayout`'s drawer
   * child, shows the Compose [AppDrawerSheet], and [toolbar] gets the toggle that opens it.
   */
  fun attach(toolbar: Toolbar, drawerLayout: DrawerLayout, drawerSheet: ComposeView) {
    val toggle =
        ActionBarDrawerToggle(
            activity,
            drawerLayout,
            toolbar,
            R.string.navigation_drawer_open,
            R.string.navigation_drawer_close,
        )
    drawerLayout.addDrawerListener(toggle)
    toggle.syncState()

    drawerSheet.apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
      setContent {
        OwnTracksTheme {
          AppDrawerSheet(
              current = currentDestination(),
              onNavigate = { closeThenNavigate(drawerLayout, it) },
          )
        }
      }
    }
  }

  private var pendingDestination: DrawerDestination? = null

  /**
   * Closes the drawer and only then goes to [destination]: if this screen were hidden with the
   * drawer part-closed, that's how it would look coming back to it.
   */
  private fun closeThenNavigate(drawerLayout: DrawerLayout, destination: DrawerDestination) {
    // Already closing for an earlier tap
    if (pendingDestination != null) return
    pendingDestination = destination
    drawerLayout.addDrawerListener(
        object : DrawerLayout.SimpleDrawerListener() {
          override fun onDrawerClosed(drawerView: View) {
            drawerLayout.removeDrawerListener(this)
            pendingDestination = null
            navigate(destination)
          }
        },
    )
    drawerLayout.closeDrawer(GravityCompat.START)
  }

  /** The drawer item for this screen. */
  private fun currentDestination(): DrawerDestination? =
      when (activity) {
        is MapActivity -> DrawerDestination.MAP
        is ContactsActivity -> DrawerDestination.CONTACTS
        is WaypointsActivity -> DrawerDestination.WAYPOINTS
        is StatusActivity -> DrawerDestination.STATUS
        is AboutActivity -> DrawerDestination.ABOUT
        is PreferencesActivity -> DrawerDestination.PREFERENCES
        else -> null
      }

  /** Goes to [destination], from the drawer on either a View or a Compose screen. */
  fun navigate(destination: DrawerDestination) {
    when (destination) {
      DrawerDestination.MAP -> navigateToActivity(MapActivity::class.java)
      DrawerDestination.CONTACTS -> navigateToActivity(ContactsActivity::class.java)
      DrawerDestination.WAYPOINTS -> navigateToActivity(WaypointsActivity::class.java)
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
