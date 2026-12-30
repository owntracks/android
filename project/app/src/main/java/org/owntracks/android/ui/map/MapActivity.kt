package org.owntracks.android.ui.map

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.SensorManager.SENSOR_DELAY_UI
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresPermission
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.Insets
import androidx.core.net.toUri
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Named
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.location.roundForDisplay
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.services.BackgroundService.Companion.BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG
import org.owntracks.android.support.ContactImageBindingAdapter
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.NotificationsStash
import org.owntracks.android.ui.mixins.BackgroundLocationPermissionRequester
import org.owntracks.android.ui.mixins.LocationPermissionRequester
import org.owntracks.android.ui.mixins.NotificationPermissionRequester
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.mixins.WorkManagerInitExceptionNotifier
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.welcome.WelcomeActivity
import timber.log.Timber

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class MapActivity :
    AppCompatActivity(),
    WorkManagerInitExceptionNotifier by WorkManagerInitExceptionNotifier.Impl(),
    ServiceStarter by ServiceStarter.Impl() {
  internal val viewModel: MapViewModel by viewModels()
  private val notificationPermissionRequester =
      NotificationPermissionRequester(
          this,
          ::notificationPermissionGranted,
          ::notificationPermissionDenied,
      )
  private val locationPermissionRequester =
      LocationPermissionRequester(this, ::locationPermissionGranted, ::locationPermissionDenied)
  private val backgroundLocationPermissionRequester =
      BackgroundLocationPermissionRequester(
          this,
          ::backgroundLocationPermissionGranted,
          ::backgroundLocationPermissionDenied,
      )
  private var service: BackgroundService? = null
  private var sensorManager: SensorManager? = null
  private var orientationSensor: Sensor? = null
  private val snackbarHostState = SnackbarHostState()

  @Inject lateinit var notificationsStash: NotificationsStash

  @Inject lateinit var contactImageBindingAdapter: ContactImageBindingAdapter

  @Inject
  @Named("outgoingQueueIdlingResource")
  @get:VisibleForTesting
  lateinit var outgoingQueueIdlingResource: ThresholdIdlingResourceInterface

  @Inject
  @Named("publishResponseMessageIdlingResource")
  @get:VisibleForTesting
  lateinit var publishResponseMessageIdlingResource: SimpleIdlingResource

  @Inject
  @Named("importConfigurationIdlingResource")
  @get:VisibleForTesting
  lateinit var importConfigurationIdlingResource: SimpleIdlingResource

  @Inject lateinit var requirementsChecker: RequirementsChecker

  @Inject lateinit var preferences: Preferences

  @Inject lateinit var drawerProvider: DrawerProvider

  private val serviceConnection =
      object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
          Timber.d("MapActivity connected to service")
          this@MapActivity.service = (service as BackgroundService.LocalBinder).service
        }

        override fun onServiceDisconnected(name: ComponentName?) {
          Timber.d("Service disconnected from MapActivity")
          service = null
        }
      }

  private val actions =
      object : MapActions {
        override fun onReport() = viewModel.sendLocation()

        override fun onMyLocation() {
          if (checkAndRequestLocationPermissions(true) == CheckPermissionsResult.HAS_PERMISSIONS) {
            checkAndRequestLocationServicesEnabled(true)
          }
          if (viewModel.myLocationStatus.value != MyLocationStatus.DISABLED) {
            viewModel.onMyLocationClicked()
          }
        }

        override fun onMonitoringModeSelected(mode: MonitoringMode) =
            viewModel.setMonitoringMode(mode)

        override fun onMapLayerStyleSelected(style: MapLayerStyle) =
            viewModel.setMapLayerStyle(style)

        override fun onSheetDismissed() = viewModel.onBottomSheetDismissed()

        override fun onSheetExpanded(expanded: Boolean) {
          // The bearing to the contact follows the way the device faces while it's shown
          if (expanded) {
            orientationSensor?.let {
              sensorManager?.registerListener(
                  viewModel.orientationSensorEventListener,
                  it,
                  SENSOR_DELAY_UI,
              )
            }
          } else {
            sensorManager?.unregisterListener(viewModel.orientationSensorEventListener)
          }
        }

        override fun onFollowContact() = viewModel.onBottomSheetLongClick()

        override fun onRequestLocation() = viewModel.sendLocationRequestToCurrentContact()

        override fun onOpenInAnotherApp() = openContactCoordsInApp()

        override fun onShareContact() = shareContact()

        override fun onClearContact() = viewModel.onClearContactClicked()
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    EntryPointAccessors.fromActivity(this, MapActivityEntryPoint::class.java).let {
      supportFragmentManager.fragmentFactory = it.fragmentFactory
    }

    super.onCreate(savedInstanceState)

    if (!preferences.setupCompleted) {
      startActivity(Intent(this, WelcomeActivity::class.java))
      finish()
      return
    }

    setContent {
      OwnTracksTheme {
        val monitoringMode by viewModel.currentMonitoringMode.collectAsStateWithLifecycle()
        val currentLocation by viewModel.currentLocation.collectAsStateWithLifecycle()
        val myLocationStatus by viewModel.myLocationStatus.collectAsStateWithLifecycle()
        val mapLayerStyle by viewModel.mapLayerStyle.collectAsStateWithLifecycle()
        val contact by viewModel.currentContactDetails.collectAsStateWithLifecycle()
        val sheetHidden by viewModel.bottomSheetHidden.collectAsStateWithLifecycle()
        val distance by viewModel.contactDistance.collectAsStateWithLifecycle()
        val bearing by viewModel.contactBearing.collectAsStateWithLifecycle()
        val relativeBearing by viewModel.relativeContactBearing.collectAsStateWithLifecycle()
        MapScreen(
            state =
                MapUiState(
                    monitoringMode = monitoringMode,
                    canReport = currentLocation != null,
                    myLocationStatus = myLocationStatus,
                    mapLayerStyle = mapLayerStyle,
                    contact = contact,
                    contactRelation =
                        currentLocation?.let {
                          ContactRelation(distance, bearing, relativeBearing)
                        },
                    sheetHidden = sheetHidden,
                ),
            actions = actions,
            snackbarHostState = snackbarHostState,
            onNavigate = drawerProvider::navigate,
            loadContactImage = { details ->
              viewModel.currentContact.value
                  ?.takeIf { it.id == details.id }
                  ?.let { contactImageBindingAdapter.getBitmapFromCache(it).asImageBitmap() }
            },
        ) { viewportPadding ->
          val density = LocalDensity.current
          val layoutDirection = LocalLayoutDirection.current
          val padding =
              with(density) {
                Insets.of(
                    viewportPadding.calculateStartPadding(layoutDirection).roundToPx(),
                    viewportPadding.calculateTopPadding().roundToPx(),
                    viewportPadding.calculateEndPadding(layoutDirection).roundToPx(),
                    viewportPadding.calculateBottomPadding().roundToPx(),
                )
              }
          // A new map for a new provider: the factory gives the one the preferences say
          key(mapLayerStyle.name.startsWith("OpenStreetMap")) {
            AndroidFragment(MapFragment::class.java) { it.setMapViewportPadding(padding) }
          }
        }
      }
    }

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.RESUMED) {
        viewModel.locationRequestContactCommandFlow.collect { contact ->
          snackbarHostState.showSnackbar(
              getString(R.string.requestLocationSent, contact.displayName),
          )
        }
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.currentLocation.collect { location ->
          location?.let { viewModel.updateActiveContactDistanceAndBearing(it) }
        }
      }
    }

    startService(this)

    // We've been started in the foreground, so cancel the background restriction notification
    NotificationManagerCompat.from(this).cancel(BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG, 0)

    notifyOnWorkManagerInitFailure(this)
  }

  internal fun shareContact() {
    startActivity(
        Intent.createChooser(
            Intent().apply {
              action = Intent.ACTION_SEND
              type = "text/plain"
              putExtra(
                  Intent.EXTRA_TEXT,
                  viewModel.currentContact.value?.run {
                    getString(
                        R.string.shareContactBody,
                        this.displayName,
                        this.geocodedLocation,
                        this.latLng?.toDisplayString() ?: "",
                        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                            .withZone(ZoneId.systemDefault())
                            .format(Instant.ofEpochSecond(this.locationTimestamp)),
                    )
                  } ?: getString(R.string.na),
              )
            },
            "Share Location",
        ),
    )
  }

  internal fun openContactCoordsInApp() {
    val message =
        viewModel.currentContact.value?.latLng?.run {
          val builder =
              Uri.Builder()
                  .scheme("geo")
                  .authority("")
                  .appendPath(
                      "${latitude.value.roundForDisplay()},${longitude.value.roundForDisplay()}",
                  )
          viewModel.zoomLevel?.let { builder.appendQueryParameter("z", it.roundToInt().toString()) }
          builder.appendQueryParameter(
              "q",
              "${latitude.value.roundForDisplay()},${longitude.value.roundForDisplay()}",
          )
          try {
            startActivity(
                Intent(Intent.ACTION_VIEW, builder.build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            null
          } catch (_: ActivityNotFoundException) {
            R.string.noNavigationApp
          }
        } ?: R.string.contactLocationUnknown
    message?.let { lifecycleScope.launch { snackbarHostState.showSnackbar(getString(it)) } }
  }

  private val locationServicesLauncher =
      registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // We have to check permissions again here, because it may have been revoked in the
        // period between asking for location services and returning here.
        Timber.d("Location services callback, result=$it")
        if (checkAndRequestLocationPermissions(false) == CheckPermissionsResult.HAS_PERMISSIONS) {
          viewModel.requestLocationUpdatesForBlueDot()
        }
      }

  /**
   * Performs a check that the device has location services enabled. This can be called either
   * because the user has explicitly done something that requires the location services (clicked on
   * the MyLocation FAB), or because some other action has happened and we need to re-check that the
   * location service is enabled (e.g. onResume, or location has become unavailable).
   *
   * This check may trigger a request and prompt the user to enable location services. This prompt
   * should be raised either if it's an explicit request, or if the user hasn't previously declined
   * to enable location services.
   *
   * @param explicitUserAction Indicates whether or not the user has triggered something explicitly
   *   causing a location services check
   * @return indication as to whether location services are enabled. This will return false
   *   immediately if a prompt to enable to raised, even if the user says "yes" to the prompt.
   */
  internal fun checkAndRequestLocationServicesEnabled(explicitUserAction: Boolean): Boolean {
    Timber.d("Check and request location services")
    return if (!requirementsChecker.isLocationServiceEnabled()) {
      Timber.d("Location Services disabled")
      if ((explicitUserAction || !preferences.userDeclinedEnableLocationServices)) {
        Timber.d("Showing location services dialog")
        MaterialAlertDialogBuilder(this)
            .setCancelable(true)
            .setIcon(R.drawable.ic_baseline_location_disabled_24)
            .setTitle(getString(R.string.deviceLocationDisabledDialogTitle))
            .setMessage(getString(R.string.deviceLocationDisabledDialogMessage))
            .setPositiveButton(
                getString(R.string.deviceLocationDisabledDialogPositiveButtonLabel),
            ) { _, _ ->
              locationServicesLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
              preferences.userDeclinedEnableLocationServices = true
            }
            .show()
      } else {
        Timber.d(
            "Not requesting location services. " +
                "Explicit=false, previously declined=${preferences.userDeclinedEnableLocationServices}",
        )
      }
      false
    } else {
      Timber.d("Location services enabled")
      true
    }
  }

  /** User has granted notification permission. Notify everything that's in the NotificationStash */
  @RequiresPermission(POST_NOTIFICATIONS)
  private fun notificationPermissionGranted() {
    Timber.d("Notification permission granted. Showing all notifications in stash")
    notificationsStash.showAll(NotificationManagerCompat.from(this))
  }

  /**
   * User has declined notification permissions. Log this in the preferences so we don't keep asking
   * them
   */
  private fun notificationPermissionDenied() {
    Timber.d("Notification permission denied")
    preferences.userDeclinedEnableNotificationPermissions = true
  }

  /**
   * User has granted permission. If It's location, ask the viewmodel to start requesting locations,
   * set the [MapViewModel.ViewMode] to [MapViewModel.ViewMode.Device] and tell the service to
   * reinitialize locations.
   */
  private fun locationPermissionGranted(code: Int) {
    Timber.d("Location Permission granted")
    if (code == EXPLICIT_LOCATION_PERMISSION_REQUEST) {
      Timber.d("Location Permission was explicitly asked for, check location services")
      checkAndRequestLocationServicesEnabled(true)
    }
    viewModel.requestLocationUpdatesForBlueDot()
    viewModel.onMyLocationClicked()
    viewModel.updateMyLocationStatus()
    service?.reInitializeLocationRequests()
  }

  /**
   * User has declined to enable location permissions. [Snackbar] the user with the option of trying
   * again (in case they didn't mean to).
   */
  private fun locationPermissionDenied(@Suppress("UNUSED_PARAMETER") code: Int) {
    Timber.d("Location Permission denied. Showing snackbar")
    preferences.userDeclinedEnableLocationPermissions = true
    lifecycleScope.launch {
      val result =
          snackbarHostState.showSnackbar(
              getString(R.string.locationPermissionNotGrantedNotification),
              actionLabel = getString(R.string.fixProblemLabel),
              duration = SnackbarDuration.Long,
          )
      if (result == SnackbarResult.ActionPerformed) {
        startActivity(
            Intent(ACTION_APPLICATION_DETAILS_SETTINGS).apply {
              data = "package:$packageName".toUri()
            },
        )
      }
    }
  }

  /**
   * User has declined to enable background location permissions. Log this in the preferences so we
   * don't keep asking
   */
  private fun backgroundLocationPermissionGranted() {
    Timber.d("Background location permission granted")
    preferences.userDeclinedEnableBackgroundLocationPermissions = false
  }

  /**
   * User has declined to enable background location permissions. Log this in the preferences so we
   * don't keep asking.
   *
   * This may have been called by the user calling cancel on the material dialog in the onResume
   * flow so we need to check for location services next
   */
  private fun backgroundLocationPermissionDenied() {
    Timber.d("Background location permission denied")
    preferences.userDeclinedEnableBackgroundLocationPermissions = true
    if (checkAndRequestLocationServicesEnabled(false)) {
      viewModel.requestLocationUpdatesForBlueDot()
    }
  }

  enum class CheckPermissionsResult {
    HAS_PERMISSIONS,
    NO_PERMISSIONS_LAUNCHED_REQUEST,
    NO_PERMISSIONS_NOT_LAUNCHED_REQUEST,
  }

  private fun checkAndRequestNotificationPermissions(): CheckPermissionsResult {
    Timber.d("Checking and requesting notification permissions")
    return if (!notificationPermissionRequester.hasPermission()) {
      Timber.d("No notification permission")
      if (!preferences.userDeclinedEnableNotificationPermissions) {
        Timber.d("Requesting notification permissions")
        notificationPermissionRequester.requestNotificationPermission()
        CheckPermissionsResult.NO_PERMISSIONS_LAUNCHED_REQUEST
      } else {
        Timber.d(
            "Not request location permissions. " +
                "previouslyDeclined=${preferences.userDeclinedEnableNotificationPermissions}",
        )
        CheckPermissionsResult.NO_PERMISSIONS_NOT_LAUNCHED_REQUEST
      }
    } else {
      CheckPermissionsResult.HAS_PERMISSIONS
    }
  }

  /**
   * Performs a check that the user has granted location permissions. This can be called either
   * because the user has explicitly done something that requires location permissions (clicked on
   * the MyLocation FAB), or because some other action has happened and we need to re-check location
   * permissions (e.g. user has enabled location services).
   *
   * This check may trigger a request and prompt the user to grant location permissions. This prompt
   * should be raised either if it's an explicit request for something that needs permissions, or if
   * the user hasn't previously denied location permission.
   *
   * @param explicitUserAction Indicates whether or not the user has triggered something explicitly
   *   causing a permissions check
   * @return indication as to whether location permissions have been granted. This will return false
   *   immediately if a prompt to enable to raised, even if the user says "yes" to the prompt.
   */
  internal fun checkAndRequestLocationPermissions(
      explicitUserAction: Boolean,
  ): CheckPermissionsResult {
    Timber.d("Checking and requesting location permissions")
    return if (!requirementsChecker.hasLocationPermissions()) {
      Timber.d("No location permission")
      // We don't have location permission
      if ((explicitUserAction || !preferences.userDeclinedEnableLocationPermissions)) {
        Timber.d("Requesting location permissions, explicit=$explicitUserAction")
        locationPermissionRequester.requestLocationPermissions(
            if (explicitUserAction) {
              EXPLICIT_LOCATION_PERMISSION_REQUEST
            } else {
              IMPLICIT_LOCATION_PERMISSION_REQUEST
            },
            this,
        ) {
          shouldShowRequestPermissionRationale(it)
        }
        CheckPermissionsResult.NO_PERMISSIONS_LAUNCHED_REQUEST
      } else {
        Timber.d(
            "Not request location permissions. " +
                "Explicit action=false, previouslyDeclined=${preferences.userDeclinedEnableLocationPermissions}",
        )
        CheckPermissionsResult.NO_PERMISSIONS_NOT_LAUNCHED_REQUEST
      }
    } else {
      CheckPermissionsResult.HAS_PERMISSIONS
    }
  }

  private fun checkAndRequestBackgroundLocationPermissions(): CheckPermissionsResult {
    Timber.d("Checking and requesting background location permissions")
    return if (!requirementsChecker.hasBackgroundLocationPermission()) {
      Timber.d("No background location permission")
      if (
          !preferences.userDeclinedEnableBackgroundLocationPermissions &&
              Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
      ) {
        Timber.d("Requesting background location permissions")
        backgroundLocationPermissionRequester.requestLocationPermissions(this) { true }
        CheckPermissionsResult.NO_PERMISSIONS_LAUNCHED_REQUEST
      } else {
        Timber.d("Not requesting background location permission")
        CheckPermissionsResult.NO_PERMISSIONS_NOT_LAUNCHED_REQUEST
      }
    } else {
      preferences.userDeclinedEnableBackgroundLocationPermissions = true
      CheckPermissionsResult.HAS_PERMISSIONS
    }
  }

  override fun onResume() {
    sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
    sensorManager?.let {
      orientationSensor = it.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
      orientationSensor?.run { Timber.d("Got a rotation vector sensor") }
    }
    super.onResume()
    viewModel.updateMyLocationStatus()

    if (
        checkAndRequestNotificationPermissions() ==
            CheckPermissionsResult.NO_PERMISSIONS_LAUNCHED_REQUEST
    ) {
      Timber.d("Launched notification permission request")
      return
    }
    if (
        checkAndRequestLocationPermissions(false) ==
            CheckPermissionsResult.NO_PERMISSIONS_LAUNCHED_REQUEST
    ) {
      Timber.d("Launched location permission request")
      return
    }
    if (
        checkAndRequestBackgroundLocationPermissions() ==
            CheckPermissionsResult.NO_PERMISSIONS_LAUNCHED_REQUEST
    ) {
      Timber.d("Launched background location permission request")
      return
    }
    if (checkAndRequestLocationServicesEnabled(false)) {
      viewModel.requestLocationUpdatesForBlueDot()
    }
  }

  override fun onPause() {
    sensorManager?.unregisterListener(viewModel.orientationSensorEventListener)
    super.onPause()
  }

  private fun handleIntentExtras(intent: Intent) {
    Timber.v("handleIntentExtras")
    val b = if (intent.hasExtra("_args")) intent.getBundleExtra("_args") else Bundle()
    if (b != null) {
      Timber.v("intent has extras from drawerProvider")
      val contactId = b.getString(BUNDLE_KEY_CONTACT_ID)
      if (contactId != null) {
        viewModel.setLiveContact(contactId)
      }
    }
  }

  public override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    service?.clearEventStackNotification()
    handleIntentExtras(intent)
  }

  override fun onStart() {
    super.onStart()
    bindService(
        Intent(this, BackgroundService::class.java),
        serviceConnection,
        Context.BIND_AUTO_CREATE,
    )
  }

  override fun onStop() {
    super.onStop()
    unbindService(serviceConnection)
  }

  companion object {
    const val BUNDLE_KEY_CONTACT_ID = "BUNDLE_KEY_CONTACT_ID"
    const val IMPLICIT_LOCATION_PERMISSION_REQUEST = 1
    const val EXPLICIT_LOCATION_PERMISSION_REQUEST = 2
  }
}
