package org.owntracks.android.ui.map

import android.Manifest
import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.transition.TransitionManager
import android.transition.AutoTransition
import android.content.res.ColorStateList
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.SensorManager.SENSOR_DELAY_UI
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresPermission
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.LinearLayoutCompat
import androidx.appcompat.widget.TooltipCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.Insets
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.NestedScrollView
import androidx.databinding.BindingAdapter
import androidx.databinding.DataBindingUtil
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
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
import org.owntracks.android.BuildConfig
import org.owntracks.android.databinding.UiMapBinding
import org.owntracks.android.location.roundForDisplay
import org.owntracks.android.model.Contact
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.MonitoringMode
import androidx.recyclerview.widget.LinearLayoutManager
import org.owntracks.android.ui.contacts.AdapterClickListener
import org.owntracks.android.ui.contacts.ContactsAdapter
import org.owntracks.android.data.repos.ContactsRepoChange
import org.owntracks.android.services.ActivityDetector
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.services.SosReason
import org.owntracks.android.services.SosState
import org.owntracks.android.ui.sos.SosCountdownActivity
import org.owntracks.android.services.BackgroundService.Companion.BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG
import org.owntracks.android.support.ContactImageBindingAdapter
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.NotificationsStash
import org.owntracks.android.ui.mixins.AppBarInsetHandler
import org.owntracks.android.ui.mixins.BackgroundLocationPermissionRequester
import org.owntracks.android.ui.mixins.LocationPermissionRequester
import org.owntracks.android.ui.mixins.NotificationPermissionRequester
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.mixins.WorkManagerInitExceptionNotifier
import org.owntracks.android.ui.welcome.WelcomeActivity
import timber.log.Timber

private data class Edges(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
)

@AndroidEntryPoint
class MapActivity :
    AppCompatActivity(),
    View.OnClickListener,
    View.OnLongClickListener,
    WorkManagerInitExceptionNotifier by WorkManagerInitExceptionNotifier.Impl(),
    ServiceStarter by ServiceStarter.Impl(),
    AppBarInsetHandler by AppBarInsetHandler.Impl() {
  private var bottom: Int = 0
  private val viewModel: MapViewModel by viewModels()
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
  // Step detector for walking/driving detection (Trailkeep). Optional: without it, speed only.
  private val activityRecognitionRequester =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) activityDetector.start()
      }
  private var service: BackgroundService? = null
  private var bottomSheetBehavior: BottomSheetBehavior<LinearLayoutCompat>? = null
  // One sheet, two modes: People (no one selected, list of everyone) and Person (details).
  // Switching mode swaps content and collapsed height; the sheet itself never leaves the screen.
  private var peopleMode = true
  private lateinit var peopleAdapter: ContactsAdapter
  private lateinit var groupSwitcher: GroupSwitcher
  private val qrScanner = QrScanner(this, { preferences }) { groupSwitcher.refresh() }
  private var systemBarInsets: Insets = Insets.NONE
  private var mapViewportPadding: Insets = Insets.NONE
  private var bottomSheetBasePeekHeight: Int = 0
  private var bottomSheetBasePadding = Edges()
  private var mapFragmentBaseMargins = Edges()
  private var fabMapLayersBaseMargins = Edges()
  private var fabMyLocationBaseMargins = Edges()
  private var menu: Menu? = null
  private var sensorManager: SensorManager? = null
  private var orientationSensor: Sensor? = null
  private lateinit var binding: UiMapBinding

  private lateinit var backPressedCallback: OnBackPressedCallback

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

  @Inject lateinit var activityDetector: ActivityDetector

  @Inject lateinit var drawerProvider: DrawerProvider

  @Inject lateinit var sosState: SosState

  @Inject lateinit var crashMonitor: org.owntracks.android.services.CrashMonitor

  @Inject lateinit var sosSiren: org.owntracks.android.services.SosSiren

  private var sosBannerHeight = 0

  private var tour: TourOverlay? = null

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

    binding =
        DataBindingUtil.setContentView<UiMapBinding>(this, R.layout.ui_map).apply {
          vm = viewModel
          lifecycleOwner = this@MapActivity
          appbar.toolbar.run {
            setSupportActionBar(this)
            drawerProvider.attach(this, drawerLayout, navigationView)
          }

          supportActionBar?.setDisplayShowTitleEnabled(false)

          bottomSheetBehavior =
              BottomSheetBehavior.from(bottomSheetLayout).apply {
                addBottomSheetCallback(
                    object : BottomSheetBehavior.BottomSheetCallback() {
                      override fun onStateChanged(bottomSheet: View, newState: Int) {
                        updateMapLayoutForInsets(newState)
                        updateBackPressedEnabled()
                      }

                      override fun onSlide(bottomSheet: View, slideOffset: Float) {
                        // No-op
                      }
                    },
                )
              }
          peopleAdapter =
              ContactsAdapter(
                  object : AdapterClickListener<Contact> {
                    override fun onClick(item: Contact, view: View, longClick: Boolean) {
                      viewModel.setLiveContact(item.id)
                    }
                  },
                  viewModel.scope,
              )
          everyoneButton.setOnClickListener { showEveryone() }
          sosButton.setOnClickListener { SosCountdownActivity.start(this@MapActivity) }
          SosCountdownActivity.publishShortcut(this@MapActivity)
          sosImSafeButton.setOnClickListener { sosState.end() }
          sosSirenButton.setOnClickListener { sosSiren.toggleSiren() }
          // The controls below the banner move with its height (it wraps on narrow screens)
          sosBanner.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (sosBanner.height != sosBannerHeight) {
              sosBannerHeight = sosBanner.height
              sosBanner.post { updateMapLayoutForInsets() }
            }
          }
          groupSwitcher =
              GroupSwitcher(this@MapActivity, preferences, groupButton, peopleInviteButton, qrScanner::scan) {
                viewModel.setVisibleUsernames(it)
                refreshPeopleList()
              }
          peopleInviteButton.setOnClickListener { groupSwitcher.invite() }
          peopleList.layoutManager = LinearLayoutManager(this@MapActivity)
          peopleList.adapter = peopleAdapter
          contactPeek.contactRow.setOnClickListener(this@MapActivity)
          contactPeek.contactRow.setOnLongClickListener(this@MapActivity)
          contactClearButton.setOnClickListener { viewModel.onClearContactClicked() }
          requestLocationReportButton.setOnClickListener {
            viewModel.sendLocationRequestToCurrentContact()
          }

          contactShareButton.setOnClickListener {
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
                          } ?: R.string.na,
                      )
                    },
                    "Share Location",
                ),
            )
          }

          contactOpenInAnotherAppButton.setOnClickListener { openContactCoordsInApp() }

          fabMyLocation.apply {
            TooltipCompat.setTooltipText(this, getString(R.string.currentLocationButtonLabel))

            setOnClickListener {
              if (
                  checkAndRequestLocationPermissions(true) == CheckPermissionsResult.HAS_PERMISSIONS
              ) {
                checkAndRequestLocationServicesEnabled(true)
              }
              if (viewModel.myLocationStatus.value != MyLocationStatus.DISABLED) {
                viewModel.onMyLocationClicked()
              }
            }
          }

          fabMapLayers.apply {
            TooltipCompat.setTooltipText(this, getString(R.string.mapLayerDialogTitle))
            setOnClickListener {
              MapLayerBottomSheetDialog().show(supportFragmentManager, "layerBottomSheetDialog")
            }
          }

          val labels =
              listOf(
                      R.id.contactDetailsAccuracy,
                      R.id.contactDetailsAltitude,
                      R.id.contactDetailsBattery,
                      R.id.contactDetailsBearing,
                      R.id.contactDetailsSpeed,
                      R.id.contactDetailsDistance,
                  )
                  .map { bottomSheetLayout.findViewById<View>(it) }
                  .map { it.findViewById<AutoResizingTextViewWithListener>(R.id.label) }

          object : AutoResizingTextViewWithListener.OnTextSizeChangedListener {
                @SuppressLint("RestrictedApi")
                override fun onTextSizeChanged(view: View, newSize: Float) {
                  labels
                      .filter { it != view }
                      .filter { it.textSize > newSize || it.configurationChangedFlag }
                      .forEach {
                        it.setAutoSizeTextTypeUniformWithPresetSizes(
                            intArrayOf(newSize.toInt()),
                            TypedValue.COMPLEX_UNIT_PX,
                        )
                        it.configurationChangedFlag = false
                      }
                }
              }
              .also { listener -> labels.forEach { it.withListener(listener) } }

          applyAppBarEdgeToEdgeInsets(drawerLayout, appbar.root, navigationView)

          ViewCompat.setOnApplyWindowInsetsListener(mapCoordinatorLayout) { _, windowInsets ->
            systemBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            updateMapLayoutForInsets()
            windowInsets
          }
        }
    captureMapBaseSpacing()

    backPressedCallback =
        onBackPressedDispatcher.addCallback(this, false) {
          when {
            bottomSheetBehavior?.state == BottomSheetBehavior.STATE_EXPANDED ->
                bottomSheetBehavior?.state = BottomSheetBehavior.STATE_COLLAPSED
            !peopleMode -> {
              viewModel.onMapClick() // back from a person to everyone...
              showEveryone() // ...and ease out so everyone is in view
            }
            else -> finish()
          }
        }
    setBottomSheetHidden()

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        launch {
          sosSiren.sounding.collect {
            binding.sosSirenButton.setText(if (it) R.string.sosStopAlarm else R.string.sosSoundAlarm)
          }
        }
        sosState.active.collect { reason ->
          binding.sosBannerText.setText(
              if (reason == null || reason == SosReason.MANUAL) R.string.sosBanner else R.string.sosBannerBeacon,
          )
          binding.sosBanner.isVisible = reason != null
          binding.sosButton.isVisible = reason == null
          updateMapLayoutForInsets()
        }
      }
    }

    viewModel.apply {
      lifecycleScope.launch {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
          launch {
            locationRequestContactCommandFlow.collect { contact ->
              Snackbar.make(
                      binding.root,
                      getString(R.string.requestLocationSent, contact.displayName),
                      Snackbar.LENGTH_SHORT,
                  )
                  .show()
            }
          }
        }
      }
      lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
          currentContact.collect { contact: Contact? ->
            contact?.let {
              binding.contactPeek.run {
                image.setImageResource(0) // Remove old image before async loading the new one
                lifecycleScope.launch {
                  contactImageBindingAdapter.run { image.setImageBitmap(getBitmapFromCache(it)) }
                }
              }
            }
          }
        }
      }
      lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
          refreshPeopleList()
          contactUpdatedEvent.collect {
            when (it) {
              is ContactsRepoChange.ContactAdded ->
                  if (isVisible(it.contact)) peopleAdapter.addContact(it.contact)
              is ContactsRepoChange.ContactRemoved -> peopleAdapter.removeContact(it.contact)
              is ContactsRepoChange.ContactLocationUpdated ->
                  if (isVisible(it.contact)) peopleAdapter.updateContact(it.contact)
              is ContactsRepoChange.ContactCardUpdated ->
                  if (isVisible(it.contact)) peopleAdapter.updateContact(it.contact)
              is ContactsRepoChange.AllCleared -> peopleAdapter.clearAll()
            }
            updatePeopleEmpty()
          }
        }
      }
      lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
          bottomSheetHidden.collect { hidden ->
            if (hidden) {
              setBottomSheetHidden()
            } else {
              setBottomSheetCollapsed()
            }
          }
        }
      }
      lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
          currentLocation.collect { location ->
            if (location == null) {
              disableLocationMenus()
            } else {
              enableLocationMenus()
              binding.vm?.run { updateActiveContactDistanceAndBearing(location) }
            }
          }
        }
      }
      lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
          currentMonitoringMode.collect { updateMonitoringModeMenu() }
        }
      }
    }

    startService(this)
    handleIntentExtras(intent) // e.g. a friend's SOS notification opened the app

    // We've been started in the foreground, so cancel the background restriction notification
    NotificationManagerCompat.from(this).cancel(BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG, 0)

    notifyOnWorkManagerInitFailure(this)
  }

  private fun openContactCoordsInApp() {
    viewModel.currentContact.value?.latLng?.apply {
      try {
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
        val intent =
            Intent(
                Intent.ACTION_VIEW,
                builder.build(),
            )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
      } catch (_: ActivityNotFoundException) {
        Snackbar.make(
                binding.mapCoordinatorLayout,
                getString(R.string.noNavigationApp),
                Snackbar.LENGTH_SHORT,
            )
            .show()
      }
    }
        ?: run {
          Snackbar.make(
                  binding.mapCoordinatorLayout,
                  getString(R.string.contactLocationUnknown),
                  Snackbar.LENGTH_SHORT,
              )
              .show()
        }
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
  private fun checkAndRequestLocationServicesEnabled(explicitUserAction: Boolean): Boolean {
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
    Snackbar.make(
            binding.mapCoordinatorLayout,
            getString(R.string.locationPermissionNotGrantedNotification),
            Snackbar.LENGTH_LONG,
        )
        .setAction(getString(R.string.fixProblemLabel)) {
          startActivity(
              Intent(ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = "package:$packageName".toUri()
              },
          )
        }
        .show()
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
  private fun checkAndRequestLocationPermissions(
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
    if (supportFragmentManager.findFragmentByTag("map") == null) {
      val mapFragment =
          supportFragmentManager.fragmentFactory.instantiate(
              this.classLoader,
              MapFragment::class.java.name,
          )
      supportFragmentManager.commit(true) { replace(R.id.mapFragment, mapFragment, "map") }
    }
    sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
    sensorManager?.let {
      orientationSensor = it.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
      orientationSensor?.run { Timber.d("Got a rotation vector sensor") }
    }
    super.onResume()
    groupSwitcher.refresh() // also hides groups/invites when the server isn't a Trailkeep server
    updateMonitoringModeMenu()
    viewModel.updateMyLocationStatus()
    drawerProvider.updateHighlight()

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
    // Last in the chain. Ask once; after a "no", rationale becomes true and we stop asking. A
    // permanent "no" makes launch() return at once without a dialog, so no early return here.
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) !=
                PackageManager.PERMISSION_GRANTED &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACTIVITY_RECOGNITION)
    ) {
      activityRecognitionRequester.launch(Manifest.permission.ACTIVITY_RECOGNITION)
    }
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

  override fun onCreateOptionsMenu(menu: Menu): Boolean {
    val inflater = menuInflater
    inflater.inflate(R.menu.activity_map, menu)
    if (BuildConfig.DEBUG) menu.add(Menu.NONE, MENU_CRASH_TEST, 200, R.string.crashTestMenu)
    menu.findItem(R.id.menu_fall_everywhere)?.isChecked = crashMonitor.everywhere
    this.menu = menu
    updateMonitoringModeMenu()
    viewModel.updateMyLocationStatus()
    return true
  }

  private fun updateMonitoringModeMenu() {
    menu?.findItem(R.id.menu_monitoring)?.run {
      setIcon(
          when (preferences.monitoring) {
            MonitoringMode.Paused -> R.drawable.ic_baseline_stop_36
            MonitoringMode.Manual -> R.drawable.ic_baseline_settings_24
            MonitoringMode.SignificantChanges -> R.drawable.ic_baseline_play_arrow_36
            MonitoringMode.Every15Minutes -> R.drawable.ic_baseline_battery_std_24
            MonitoringMode.Auto -> R.drawable.ic_step_forward_2
          },
      )
      setTitle(preferences.monitoring.labelRes)
    }
    // Every mode but Manual sends by itself, so "send now" only earns a toolbar spot in Manual
    menu
        ?.findItem(R.id.menu_report)
        ?.setShowAsAction(
            if (preferences.monitoring == MonitoringMode.Manual) MenuItem.SHOW_AS_ACTION_IF_ROOM
            else MenuItem.SHOW_AS_ACTION_NEVER,
        )
  }

  override fun onOptionsItemSelected(item: MenuItem): Boolean {
    return when (item.itemId) {
      R.id.menu_report -> {
        viewModel.sendLocation()
        true
      }
      android.R.id.home -> {
        finish()
        true
      }
      R.id.menu_scan_qr -> {
        qrScanner.scan()
        true
      }
      R.id.menu_monitoring -> {
        MonitoringModeBottomSheetDialog().show(supportFragmentManager, "modeBottomSheetDialog")
        true
      }
      R.id.menu_fall_everywhere -> {
        crashMonitor.everywhere = !item.isChecked
        item.isChecked = crashMonitor.everywhere
        service?.reevaluateTracking() // re-arms (or disarms) detection now
        if (crashMonitor.everywhere) {
          MaterialAlertDialogBuilder(this)
              .setTitle(R.string.fallEverywhere)
              .setMessage(R.string.safetyWarning)
              .setPositiveButton(R.string.invite_done, null)
              .show()
        }
        true
      }
      R.id.menu_sos_help -> {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.sosHelpTitle)
            .setMessage(R.string.sosHelpBody)
            .setPositiveButton(R.string.invite_done, null)
            .show()
        true
      }
      MENU_CRASH_TEST -> {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.crashTestMenu)
            .setMessage(R.string.crashTestHowTo)
            .setPositiveButton(R.string.crashTestStart) { _, _ -> crashMonitor.startTest() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        true
      }
      R.id.menu_tour -> {
        binding.root.post { startTour() } // after the overflow popup has gone
        true
      }
      else -> false
    }
  }

  private fun disableLocationMenus() {
    // fabMyLocation is left enabled - its icon already reflects MyLocationStatus.DISABLED via
    // the locationIcon binding, and disabling it here made it render fully invisible rather
    // than just dimmed, hiding the button entirely whenever there's no location fix yet.
    menu?.run { findItem(R.id.menu_report).setEnabled(false).icon?.alpha = 128 }
  }

  private fun enableLocationMenus() {
    menu?.run { findItem(R.id.menu_report).setEnabled(true).icon?.alpha = 255 }
  }

  override fun onLongClick(view: View): Boolean {
    viewModel.onBottomSheetLongClick()
    return true
  }

  @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
  override fun onAttachFragment(fragment: Fragment) {
    super.onAttachFragment(fragment)
    if (fragment is MapFragment<*>) {
      fragment.setMapViewportPadding(mapViewportPadding)
    }
  }

  private fun captureMapBaseSpacing() {
    bottomSheetBasePadding = binding.bottomSheetLayout.paddingEdges()
    mapFragmentBaseMargins = binding.mapFragment.marginEdges()
    fabMapLayersBaseMargins = binding.fabMapLayersContainer.marginEdges()
    fabMyLocationBaseMargins = binding.fabMyLocationContainer.marginEdges()
    bottomSheetBasePeekHeight = bottomSheetBehavior?.peekHeight ?: 0
  }

  private fun updateMapLayoutForInsets(
      bottomSheetState: Int = bottomSheetBehavior?.state ?: BottomSheetBehavior.STATE_HIDDEN,
  ) {
    val fabMargin = resources.getDimensionPixelSize(R.dimen.fab_margin)

    binding.mapFragment.updateLayoutParams<ViewGroup.MarginLayoutParams> {
      topMargin = mapFragmentBaseMargins.top + systemBarInsets.top
      leftMargin = mapFragmentBaseMargins.left
      rightMargin = mapFragmentBaseMargins.right
      bottomMargin = mapFragmentBaseMargins.bottom
    }

    bottomSheetBehavior?.peekHeight =
        (if (peopleMode) resources.getDimensionPixelSize(R.dimen.people_sheet_peek)
        else bottomSheetBasePeekHeight + resources.getDimensionPixelSize(R.dimen.sheet_grabber_space)) +
            systemBarInsets.bottom
    binding.peopleList.updatePadding(bottom = systemBarInsets.bottom)
    binding.peopleEmpty.updatePadding(bottom = (24 * resources.displayMetrics.density).toInt() + systemBarInsets.bottom)
    updatePersistentBottomSheetPadding(bottomSheetState)

    // The wrapper carries fab_shadow_room padding on every side, so its margins are inset by
    // that much to leave the FAB itself sitting where fabMargin says it should.
    val shadowRoom = resources.getDimensionPixelSize(R.dimen.fab_shadow_room)

    val mapTop = mapFragmentBaseMargins.top + systemBarInsets.top
    binding.sosBanner.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = mapTop }
    binding.sosBanner.updatePadding(
        left = (16 * resources.displayMetrics.density).toInt() + systemBarInsets.left,
        right = (12 * resources.displayMetrics.density).toInt() + systemBarInsets.right,
    )
    val controlsTop =
        mapTop + (if (binding.sosBanner.isVisible) sosBannerHeight else 0) + fabMargin
    binding.fabMapLayersContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
      marginEnd = fabMapLayersBaseMargins.right + systemBarInsets.right + fabMargin - shadowRoom
      topMargin = controlsTop - shadowRoom
    }

    binding.mapTopBar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
      topMargin = controlsTop
    }

    updateFabMyLocationPosition(bottomSheetState, fabMargin)
    updateMapPaddingForBottomSheet(bottomSheetState)
  }

  private fun showEveryone() {
    (supportFragmentManager.findFragmentById(R.id.mapFragment) as? MapFragment<*>)?.showAll(
        viewModel.allContacts.values.mapNotNull { it.latLng },
    )
  }

  /** People ⇄ Person: animate the content swap and the change of collapsed height together. */
  private fun animateModeChange(toPeopleMode: Boolean) {
    if (toPeopleMode == peopleMode) return
    TransitionManager.beginDelayedTransition(
        binding.bottomSheetLayout,
        AutoTransition().setDuration(220),
    )
    val peek =
        (if (toPeopleMode) resources.getDimensionPixelSize(R.dimen.people_sheet_peek)
        else bottomSheetBasePeekHeight + resources.getDimensionPixelSize(R.dimen.sheet_grabber_space)) +
            systemBarInsets.bottom
    bottomSheetBehavior?.setPeekHeight(peek, true)
  }

  private fun updatePersistentBottomSheetPadding(bottomSheetState: Int) {
    val topPadding =
        when (bottomSheetState) {
          BottomSheetBehavior.STATE_EXPANDED,
          BottomSheetBehavior.STATE_SETTLING -> bottomSheetBasePadding.top + systemBarInsets.top
          else -> bottomSheetBasePadding.top
        }
    binding.bottomSheetLayout.updatePadding(
        left = bottomSheetBasePadding.left + systemBarInsets.left,
        top = topPadding,
        right = bottomSheetBasePadding.right + systemBarInsets.right,
        bottom = bottomSheetBasePadding.bottom + systemBarInsets.bottom,
    )
  }

  private fun updateMapPaddingForBottomSheet(bottomSheetState: Int) {
    val bottomSheetPadding =
        when (bottomSheetState) {
          BottomSheetBehavior.STATE_EXPANDED,
          BottomSheetBehavior.STATE_SETTLING -> binding.bottomSheetLayout.height
          BottomSheetBehavior.STATE_COLLAPSED -> bottomSheetBehavior?.peekHeight ?: 0
          else -> 0
        }
    mapViewportPadding =
        Insets.of(
            systemBarInsets.left,
            0,
            systemBarInsets.right,
            bottomSheetPadding.takeIf { it > 0 } ?: systemBarInsets.bottom,
        )
    (supportFragmentManager.findFragmentById(R.id.mapFragment) as? MapFragment<*>)
        ?.setMapViewportPadding(mapViewportPadding)
  }

  /** People list = everyone the group switcher lets through. */
  private fun refreshPeopleList() {
    peopleAdapter.setContactList(viewModel.allContacts.values.filter(viewModel::isVisible))
    updatePeopleEmpty()
  }

  private fun updatePeopleEmpty() {
    val empty = peopleAdapter.itemCount == 0
    binding.peopleEmpty.visibility = if (empty) View.VISIBLE else View.GONE
    binding.peopleList.visibility = if (empty) View.GONE else View.VISIBLE
  }

  private fun updateBackPressedEnabled() {
    if (!::backPressedCallback.isInitialized) return
    backPressedCallback.isEnabled =
        !peopleMode || bottomSheetBehavior?.state == BottomSheetBehavior.STATE_EXPANDED
  }

  private fun setBottomSheetExpanded() {
    animateModeChange(false)
    peopleMode = false
    bottomSheetBehavior!!.state = BottomSheetBehavior.STATE_EXPANDED
    updateMapLayoutForInsets(BottomSheetBehavior.STATE_EXPANDED)
    orientationSensor?.let {
      sensorManager?.registerListener(viewModel.orientationSensorEventListener, it, SENSOR_DELAY_UI)
    }
    backPressedCallback.isEnabled = true
  }

  // BOTTOM SHEET CALLBACKS
  override fun onClick(view: View) {
    setBottomSheetExpanded()
  }

  private fun setBottomSheetCollapsed() {
    animateModeChange(false)
    peopleMode = false
    updateMapLayoutForInsets(BottomSheetBehavior.STATE_COLLAPSED) // sets the person-mode peek
    bottomSheetBehavior!!.state = BottomSheetBehavior.STATE_COLLAPSED
    sensorManager?.unregisterListener(viewModel.orientationSensorEventListener)
    backPressedCallback.isEnabled = true
  }

  private fun setBottomSheetHidden() {
    val wasPeopleMode = peopleMode
    animateModeChange(true)
    peopleMode = true
    if (!wasPeopleMode || bottomSheetBehavior!!.state == BottomSheetBehavior.STATE_HIDDEN) {
      bottomSheetBehavior!!.state = BottomSheetBehavior.STATE_COLLAPSED
    }
    updateMapLayoutForInsets(bottomSheetBehavior!!.state)
    menu?.run { close() }
    sensorManager?.unregisterListener(viewModel.orientationSensorEventListener)
    updateBackPressedEnabled()
  }

  private fun updateFabMyLocationPosition(bottomSheetState: Int, fabMargin: Int) {
    val shadowRoom = resources.getDimensionPixelSize(R.dimen.fab_shadow_room)
    val computedBottomMargin =
        fabMyLocationBaseMargins.bottom + fabMargin - shadowRoom +
            when (bottomSheetState) {
              BottomSheetBehavior.STATE_COLLAPSED -> {
                bottomSheetBehavior?.peekHeight ?: 0
              }
              else -> systemBarInsets.bottom
            }
    binding.fabMyLocationContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
      marginEnd = fabMyLocationBaseMargins.right + systemBarInsets.right + fabMargin - shadowRoom
      bottomMargin = computedBottomMargin
    }
    // SOS mirrors it on the left; it has no shadow-room wrapper, so add that back
    binding.sosButton.updateLayoutParams<ViewGroup.MarginLayoutParams> {
      marginStart = systemBarInsets.left + fabMargin
      bottomMargin = computedBottomMargin + shadowRoom
    }
  }

  // Window focus means nothing sits on top: no permission dialog, no SOS countdown, no onboarding
  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (
        hasFocus &&
            ::binding.isInitialized &&
            sosState.active.value == null &&
            !getSharedPreferences(UI_PREFS, MODE_PRIVATE).getBoolean(KEY_TOUR_SEEN, false)
    ) {
      binding.root.post { if (hasWindowFocus()) startTour() } // after the first layout
    }
  }

  private fun startTour() {
    if (tour != null || isFinishing) return
    getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putBoolean(KEY_TOUR_SEEN, true).apply()
    binding.drawerLayout.closeDrawers()
    if (bottomSheetBehavior?.state == BottomSheetBehavior.STATE_EXPANDED) {
      bottomSheetBehavior?.state = BottomSheetBehavior.STATE_COLLAPSED
    }
    val back = onBackPressedDispatcher.addCallback(this) { tour?.finish() }
    binding.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    val toolbar = binding.appbar.toolbar
    val steps =
        listOf(
            TourOverlay.Step({ binding.bottomSheetLayout }, R.string.tour_people_title, R.string.tour_people_body),
            TourOverlay.Step({ binding.groupButton }, R.string.tour_groups_title, R.string.tour_groups_body),
            TourOverlay.Step({ binding.everyoneButton }, R.string.tour_everyone_title, R.string.tour_everyone_body),
            TourOverlay.Step({ binding.peopleInviteButton }, R.string.tour_invite_title, R.string.tour_invite_body),
            TourOverlay.Step({ binding.sosButton }, R.string.tour_sos_title, R.string.tour_sos_body),
            // The action view only exists while the item sits in the toolbar; else point at the toolbar
            TourOverlay.Step({ toolbar.findViewById(R.id.menu_monitoring) ?: toolbar }, R.string.tour_mode_title, R.string.tour_mode_body),
            TourOverlay.Step({ binding.fabMyLocation }, R.string.tour_location_title, R.string.tour_location_body),
        )
    tour =
        TourOverlay(this, steps) {
              back.remove()
              binding.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
              tour = null
            }
            .also { it.show(findViewById(android.R.id.content)) }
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
    private const val MENU_CRASH_TEST = 0x7e57
    const val BUNDLE_KEY_CONTACT_ID = "BUNDLE_KEY_CONTACT_ID"
    const val IMPLICIT_LOCATION_PERMISSION_REQUEST = 1
    const val EXPLICIT_LOCATION_PERMISSION_REQUEST = 2
    private const val UI_PREFS = "trailkeep_ui"
    private const val KEY_TOUR_SEEN = "tour_seen"

    @JvmStatic
    @BindingAdapter("locationIcon")
    fun FloatingActionButton.setIcon(status: MyLocationStatus) {
      val tint =
          when (status) {
            MyLocationStatus.FOLLOWING ->
                resources.getColor(R.color.fabMyLocationForegroundActiveTint, null)
            else -> resources.getColor(R.color.fabMyLocationForegroundInActiveTint, null)
          }
      when (status) {
        MyLocationStatus.DISABLED -> setImageResource(R.drawable.ic_baseline_location_disabled_24)
        MyLocationStatus.AVAILABLE -> setImageResource(R.drawable.ic_baseline_location_searching_24)
        MyLocationStatus.FOLLOWING -> setImageResource(R.drawable.ic_baseline_my_location_24)
      }
      ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(tint))
    }
  }
}

private fun View.paddingEdges() = Edges(paddingLeft, paddingTop, paddingRight, paddingBottom)

private fun View.marginEdges(): Edges =
    (layoutParams as ViewGroup.MarginLayoutParams).run {
      Edges(leftMargin, topMargin, rightMargin, bottomMargin)
    }

internal fun BottomSheetDialogFragment.insetAwareMapBottomSheetContent(content: View): View {
  val scrollView =
      NestedScrollView(content.context).apply {
        clipToPadding = false
        isFillViewport = false
        addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
      }
  val basePadding = scrollView.paddingEdges()
  ViewCompat.setOnApplyWindowInsetsListener(scrollView) { view, windowInsets ->
    val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
    view.updatePadding(
        left = basePadding.left + insets.left,
        top = basePadding.top,
        right = basePadding.right + insets.right,
        bottom = basePadding.bottom + insets.bottom,
    )
    windowInsets
  }
  return scrollView
}
