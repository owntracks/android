package org.owntracks.android.gms.location

import android.content.Context
import android.location.Location
import android.os.Looper
import androidx.annotation.RequiresPermission
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Granularity.GRANULARITY_PERMISSION_LEVEL
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Tasks
import java.util.WeakHashMap
import java.util.concurrent.ExecutionException
import kotlin.time.Duration.Companion.seconds
import org.owntracks.android.location.LocationCallback
import org.owntracks.android.location.LocationProviderClient
import org.owntracks.android.location.LocationRequest
import org.owntracks.android.location.LocationResult
import timber.log.Timber

/**
 * An implementation of [LocationProviderClient] that uses a [FusedLocationProviderClient] to
 * request location updates
 *
 * @property fusedLocationProviderClient instance of Google location client to use to request
 *   updates
 */
class GMSLocationProviderClient(
    private val fusedLocationProviderClient: FusedLocationProviderClient,
) : LocationProviderClient() {

  private val callbackMap =
      WeakHashMap<LocationCallback, com.google.android.gms.location.LocationCallback>()

  @RequiresPermission(
      anyOf =
          ["android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"],
  )
  override fun singleHighAccuracyLocation(clientCallBack: LocationCallback, looper: Looper) {
    fusedLocationProviderClient
        .getCurrentLocation(
            CurrentLocationRequest.Builder()
                .setMaxUpdateAgeMillis(5.seconds.inWholeMilliseconds)
                .setGranularity(GRANULARITY_PERMISSION_LEVEL)
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .build(),
            null,
        )
        .addOnSuccessListener { location: Location? ->
          // Turns out location can be null! Especially if there's no location available or if
          // locations are turned off on the device.
          if (location != null) {
            clientCallBack.onLocationResult(LocationResult(location))
          } else {
            Timber.w(
                "No location available for single high accuracy request. Device location disabled?",
            )
          }
        }
  }

  /**
   * Converts the generic callback into a GMS-specific callback before invoking the location client
   * to make location requests. Called by the superclass after removing location updates for this
   * specific callback to prevent duplicate location requests being active for the same callback
   *
   * @param locationRequest a [LocationRequest] describing how often locations should be produced
   * @param clientCallBack a [LocationCallback] instance that's invoked on new locations / location
   *   availability
   * @param looper a handler on which to run the location requester loop
   */
  @RequiresPermission(
      anyOf =
          ["android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"],
  )
  override fun actuallyRequestLocationUpdates(
      locationRequest: LocationRequest,
      clientCallBack: LocationCallback,
      looper: Looper,
  ) {
    Timber.d(
        "Requesting location updates priority=${locationRequest.priority}, " +
            "interval=${locationRequest.interval} clientCallback=${clientCallBack.hashCode()}",
    )
    val gmsCallBack = GMSLocationCallback(clientCallBack)
    callbackMap[clientCallBack] = gmsCallBack
    val gmsLocationRequest = locationRequest.toGMSLocationRequest()
    Timber.d("transformed location request is $gmsLocationRequest")
    fusedLocationProviderClient
        .requestLocationUpdates(gmsLocationRequest, gmsCallBack, looper)
        .addOnCompleteListener {
          Timber.d(
              "GMS Background location update request completed: " +
                  "Success=${it.isSuccessful} Cancelled=${it.isCanceled}",
          )
        }
  }

  override fun removeLocationUpdates(clientCallBack: LocationCallback) {
    callbackMap[clientCallBack]?.run {
      Timber.d("Removing location updates clientcallback=${clientCallBack.hashCode()}")
      fusedLocationProviderClient.removeLocationUpdates(this)
      callbackMap.remove(clientCallBack)
    }
  }

  override fun flushLocations() {
    fusedLocationProviderClient.flushLocations()
  }

  @RequiresPermission(
      anyOf =
          ["android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"],
  )
  override fun getLastLocation(): Location? {
    return try {
      Tasks.await(fusedLocationProviderClient.lastLocation)
    } catch (e: ExecutionException) {
      Timber.e(e, "Error fetching last location from GMS client")
      null
    } catch (e: InterruptedException) {
      Timber.e(e, "Error fetching last location from GMS client")
      null
    }
  }

  companion object {
    fun create(context: Context): GMSLocationProviderClient {
      return GMSLocationProviderClient(LocationServices.getFusedLocationProviderClient(context))
    }
  }
}
