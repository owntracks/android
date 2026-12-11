package org.owntracks.android.ui.welcome

import android.app.Activity
import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.owntracks.android.R

class GmsPlayServicesChecker @Inject constructor(@ApplicationContext private val context: Context) :
    PlayServicesChecker {
  private val googleApi = GoogleApiAvailability.getInstance()

  override fun status(): PlayServicesStatus =
      when (val result = googleApi.isGooglePlayServicesAvailable(context)) {
        ConnectionResult.SUCCESS ->
            PlayServicesStatus(available = true, message = R.string.play_services_now_available)
        ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED,
        ConnectionResult.SERVICE_UPDATING ->
            PlayServicesStatus(
                available = false,
                fixAvailable = true,
                message = R.string.play_services_update_required,
            )
        else ->
            PlayServicesStatus(
                available = false,
                fixAvailable = googleApi.isUserResolvableError(result),
                message = R.string.play_services_not_available,
            )
      }

  // The result needs no handling here: the welcome screen checks again when it resumes.
  override fun showResolution(activity: Activity): Boolean =
      googleApi.showErrorDialogFragment(
          activity,
          googleApi.isGooglePlayServicesAvailable(activity),
          PLAY_SERVICES_RESOLUTION_REQUEST,
      )

  private companion object {
    const val PLAY_SERVICES_RESOLUTION_REQUEST = 1
  }
}
