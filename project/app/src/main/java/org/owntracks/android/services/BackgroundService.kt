package org.owntracks.android.services

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
import android.graphics.Typeface
import android.location.Location
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.text.Spannable
import android.text.SpannableString
import android.text.style.StyleSpan
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.PermissionChecker.PERMISSION_GRANTED
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleCoroutineScope
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.stream.Collectors
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.owntracks.android.BaseApp.Companion.NOTIFICATION_CHANNEL_EVENTS
import org.owntracks.android.BaseApp.Companion.NOTIFICATION_GROUP_EVENTS
import org.owntracks.android.BaseApp.Companion.NOTIFICATION_ID_EVENT_GROUP
import org.owntracks.android.BaseApp.Companion.NOTIFICATION_ID_ONGOING
import org.owntracks.android.R
import org.owntracks.android.data.repos.ContactsRepo
import org.owntracks.android.data.repos.EndpointStateRepo
import org.owntracks.android.data.repos.LocationRepo
import org.owntracks.android.data.waypoints.WaypointsRepo
import org.owntracks.android.di.CoroutineScopes
import org.owntracks.android.geocoding.GeocoderProvider
import org.owntracks.android.location.LatLng
import org.owntracks.android.location.LocationAvailability
import org.owntracks.android.location.LocationCallback
import org.owntracks.android.location.LocationProviderClient
import org.owntracks.android.location.LocationRequest
import org.owntracks.android.location.LocationResult
import org.owntracks.android.location.geofencing.Geofence
import org.owntracks.android.location.geofencing.GeofencingClient
import org.owntracks.android.location.geofencing.GeofencingEvent
import org.owntracks.android.location.geofencing.GeofencingEvent.Companion.fromIntent
import org.owntracks.android.location.geofencing.GeofencingRequest
import org.owntracks.android.location.toLatLng
import org.owntracks.android.model.BatteryStatus
import org.owntracks.android.model.messages.MessageLocation
import org.owntracks.android.model.messages.MessageTransition
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.Preferences.Companion.PREFERENCES_THAT_WIPE_QUEUE_AND_CONTACTS
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.preferences.types.MonitoringMode.Companion.getByValue
import org.owntracks.android.services.worker.Scheduler
import org.owntracks.android.support.DateFormatter.formatDate
import org.owntracks.android.support.DeviceMetricsProvider
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.support.RunThingsOnOtherThreads
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.ui.map.MapActivity
import timber.log.Timber

@AndroidEntryPoint
class BackgroundService : LifecycleService(), Preferences.OnPreferenceChangeListener {
  private var lastLocation: Location? = null
  private val activeNotifications = mutableListOf<Spannable>()
  private var hasBeenStartedExplicitly = false

  @Inject lateinit var preferences: Preferences

  @Inject lateinit var scheduler: Scheduler

  @Inject lateinit var locationProcessor: LocationProcessor

  @Inject lateinit var activityDetector: ActivityDetector

  @Inject lateinit var sosState: SosState

  @Inject lateinit var crashMonitor: CrashMonitor

  @Inject lateinit var sosSiren: SosSiren

  @Inject lateinit var friendSosNotifier: FriendSosNotifier

  @Inject lateinit var geocoderProvider: GeocoderProvider

  @Inject lateinit var contactsRepo: ContactsRepo

  @Inject lateinit var locationRepo: LocationRepo

  @Inject lateinit var runThingsOnOtherThreads: RunThingsOnOtherThreads

  @Inject lateinit var waypointsRepo: WaypointsRepo

  @Inject lateinit var messageProcessor: MessageProcessor

  @Inject lateinit var endpointStateRepo: EndpointStateRepo

  @Inject lateinit var geofencingClient: GeofencingClient

  @Inject lateinit var locationProviderClient: LocationProviderClient

  @Inject lateinit var requirementsChecker: RequirementsChecker

  @Inject lateinit var deviceMetricsProvider: DeviceMetricsProvider

  @Inject
  @Named("contactsClearedIdlingResource")
  lateinit var contactsClearedIdlingResource: SimpleIdlingResource

  @Inject @CoroutineScopes.IoDispatcher lateinit var ioDispatcher: CoroutineDispatcher

  private val callbackForReportType =
      mutableMapOf<MessageLocation.ReportType, Lazy<LocationCallbackWithReportType>>().apply {
        MessageLocation.ReportType.entries.forEach {
          this[it] = lazy {
            LocationCallbackWithReportType(it, locationProcessor, lifecycleScope, ::onFix)
          }
        }
      }

  private val ongoingNotification by lazy { OngoingNotification(this, preferences.monitoring) }
  private val notificationManagerCompat by lazy { NotificationManagerCompat.from(this) }
  private val activityManager by lazy {
    this.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
  }
  private val alarmManager by lazy { this.getSystemService(Context.ALARM_SERVICE) as AlarmManager }
  private val powerStateLogger by lazy { PowerStateLogger(this.applicationContext) }
  private val powerBroadcastReceiver =
      object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
          intent.action?.run(powerStateLogger::logPowerState)
        }
      }

  // Significant motion sensor for triggering location requests when device movement is detected
  private lateinit var significantMotionSensor: SignificantMotionSensor

  // All tracking-policy state is only touched on this handler's (background) thread, which is
  // also where location callbacks arrive.
  private val trackingHandler by lazy { Handler(runThingsOnOtherThreads.getBackgroundLooper()) }
  private val applyTrackingPolicyRunnable = Runnable { applyTrackingPolicy() }
  private var appliedDecision: TrackingDecision? = null
  private var lastHeartbeatAt = SystemClock.elapsedRealtime()

  @EntryPoint
  @InstallIn(SingletonComponent::class)
  internal interface ServiceEntrypoint {
    fun preferences(): Preferences

    fun endpointStateRepo(): EndpointStateRepo
  }

  override fun onCreate() {
    Timber.v("Backgroundservice onCreate")
    val entrypoint = EntryPoints.get(applicationContext, ServiceEntrypoint::class.java)
    preferences = entrypoint.preferences()
    endpointStateRepo = entrypoint.endpointStateRepo()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      Timber.i(
          "Permissions. ACCESS_BACKGROUND_LOCATION: ${ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PERMISSION_GRANTED}",
      )
    }
    Timber.i(
        "Permissions. ACCESS_COARSE_LOCATION: ${ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)==PERMISSION_GRANTED}",
    )
    Timber.i(
        "Permissions. ACCESS_FINE_LOCATION: ${ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)==PERMISSION_GRANTED}",
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      Timber.i(
          "Permissions. POST_NOTIFICATIONS: ${ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)==PERMISSION_GRANTED}",
      )
    }

    super.onCreate()

    preferences.registerOnPreferenceChangedListener(this)

    // Initialize significant motion sensor
    significantMotionSensor =
        SignificantMotionSensor(
            this,
            preferences,
            locationProviderClient,
            requirementsChecker,
            callbackForReportType[MessageLocation.ReportType.SIGNIFICANT_MOTION]!!.value,
            runThingsOnOtherThreads.getBackgroundLooper(),
        ) {
          activityDetector.markMoving()
          reevaluateTracking()
        }
    activityDetector.onSetOff = ::reevaluateTracking
    activityDetector.onStep = crashMonitor::onStep

    registerReceiver(
        powerBroadcastReceiver,
        IntentFilter().apply {
          addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
          addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addAction(PowerManager.ACTION_DEVICE_LIGHT_IDLE_MODE_CHANGED)
          }
          addAction(Intent.ACTION_SCREEN_ON)
          addAction(Intent.ACTION_SCREEN_OFF)
        },
    )
    powerStateLogger.logPowerState("serviceOnCreate")

    lifecycleScope.launch {
      // Every time a waypoint is inserted, updated or deleted, we need to update the geofences, and
      // maybe publish that waypoint
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        launch {
          waypointsRepo.migrationCompleteFlow.collect {
            if (it) {
              waypointsRepo.repoChangedEvent.collect { waypointOperation ->
                when (waypointOperation) {
                  is WaypointsRepo.WaypointOperation.Insert ->
                      locationProcessor.publishWaypointMessage(waypointOperation.waypoint)
                  is WaypointsRepo.WaypointOperation.Update ->
                      locationProcessor.publishWaypointMessage(waypointOperation.waypoint)
                  else -> {}
                }
                lifecycleScope.launch { setupGeofences() }
              }
            }
          }
        }
        launch { setupGeofences() }
        launch {
          locationRepo.currentPublishedLocation.collect { location ->
            location?.run {
              if (lastLocation == null || lastLocation!!.time < location.time) {
                lastLocation = location
                Timber.v("New published location: $location. Doing a geocode reverse")
                geocoderProvider.resolve(location.toLatLng(), this@BackgroundService)
              }
            }
          }
        }
        launch {
          endpointStateRepo.endpointState.collect {
            ongoingNotification.setEndpointState(
                it,
                if (preferences.mode == ConnectionMode.MQTT) preferences.host
                else preferences.url.toHttpUrlOrNull()?.host ?: "",
            )
          }
        }
        launch { sosState.active.collect(::onSosChanged) }
        launch { contactsRepo.repoChangedEvent.collect(friendSosNotifier::onChange) }
        endpointStateRepo.setServiceStartedNow()
      }
    }
  }

  override fun onDestroy() {
    Timber.v("Backgroundservice onDestroy")
    stopForeground(STOP_FOREGROUND_REMOVE)
    unregisterReceiver(powerBroadcastReceiver)
    significantMotionSensor.cancel()
    activityDetector.onSetOff = null
    activityDetector.onStep = null
    activityDetector.stop()
    crashMonitor.update(null)
    trackingHandler.removeCallbacks(applyTrackingPolicyRunnable)
    preferences.unregisterOnPreferenceChangedListener(this)
    messageProcessor.stopSendingMessages()
    super.onDestroy()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    Timber.v("Backgroundservice onStartCommand intent=$intent")
    super.onStartCommand(intent, flags, startId)
    handleIntent(intent)
    startForegroundService()
    return START_STICKY
  }

  /**
   * Asks to be started again shortly after the user swipes the app off the Recents screen.
   *
   * On AOSP this callback is informational: a started service with an ongoing notification survives
   * task removal, and nothing here is needed. It is for the manufacturers who treat a swipe as
   * something close to a force-stop, killing the process and dropping the [START_STICKY] restart
   * that would otherwise bring the service — and the MQTT connection with it — back. On those
   * devices this is the difference between reconnecting seconds later and staying disconnected
   * until the user next opens the app.
   *
   * Deliberately not conditional on any preference: the service was running when the task was
   * removed, and on a stock device it would still be running afterwards. This only restores that.
   *
   * The alarm is what makes it work at all — it lives in the system, so it survives the process
   * being killed a moment later, and [AlarmManager.setAndAllowWhileIdle] puts the app briefly on
   * the temporary power exemption list when it fires, which is what allows the resulting start to
   * promote itself to the foreground. Best-effort even so: a manufacturer that really does treat a
   * swipe as a force-stop cancels the app's alarms along with everything else, and nothing this
   * process can do before it dies will survive that.
   */
  override fun onTaskRemoved(rootIntent: Intent?) {
    Timber.i("Task removed, scheduling a service restart in $TASK_REMOVED_RESTART_DELAY")
    try {
      alarmManager.setAndAllowWhileIdle(
          AlarmManager.ELAPSED_REALTIME_WAKEUP,
          SystemClock.elapsedRealtime() + TASK_REMOVED_RESTART_DELAY.inWholeMilliseconds,
          restartAfterTaskRemovedIntent(),
      )
    } catch (e: Exception) {
      // Nothing here is worth taking the process down for on the way out.
      Timber.e(e, "Unable to schedule a service restart after task removal")
    }
    super.onTaskRemoved(rootIntent)
  }

  /**
   * A start request for this service, deliverable by the system on our behalf once this process is
   * gone.
   */
  private fun restartAfterTaskRemovedIntent(): PendingIntent =
      Intent(applicationContext, BackgroundService::class.java)
          .setAction(INTENT_ACTION_RESTART_AFTER_TASK_REMOVED)
          .let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
              PendingIntent.getForegroundService(
                  applicationContext,
                  0,
                  it,
                  UPDATE_CURRENT_INTENT_FLAGS,
              )
            } else {
              PendingIntent.getService(applicationContext, 0, it, UPDATE_CURRENT_INTENT_FLAGS)
            }
          }

  /**
   * We've been sent a start command with an intent, which usually means we've got to do something
   * depending on the action
   *
   * @param intent that was passed to the service start command
   */
  private fun handleIntent(intent: Intent?) {
    if (intent?.action != null) {
      Timber.v("intent received with action:${intent.action}")
      when (intent.action) {
        INTENT_ACTION_SEND_LOCATION_USER -> {
          lifecycleScope.launch {
            if (requirementsChecker.hasLocationPermissions()) {
              locationProviderClient.singleHighAccuracyLocation(
                  callbackForReportType[MessageLocation.ReportType.USER]!!.value,
                  runThingsOnOtherThreads.getBackgroundLooper(),
              )
            }
          }
          return
        }
        // This comes from the [GeofencingBroadcastReceiver]
        INTENT_ACTION_SEND_EVENT_CIRCULAR -> {
          val event = fromIntent(intent)
          if (!event.hasError() && !event.triggeringGeofences.isNullOrEmpty()) {
            lifecycleScope.launch { onGeofencingEvent(fromIntent(intent)) }
          }
          return
        }

        // Called when the events are cancelled
        INTENT_ACTION_CLEAR_NOTIFICATIONS -> {
          clearEventStackNotification()
          return
        }
        // Clears all contacts from the repo
        INTENT_ACTION_CLEAR_CONTACTS -> {
          lifecycleScope.launch {
            contactsRepo.clearAll()
            contactsClearedIdlingResource.setIdleState(true)
          }
          return
        }
        INTENT_ACTION_CHANGE_MONITORING -> {
          if (intent.hasExtra("monitoring")) {
            val newMode = getByValue(intent.getIntExtra("monitoring", preferences.monitoring.value))
            preferences.monitoring = newMode
          } else {
            // Step monitoring mode if no mode is specified
            preferences.setMonitoringNext()
          }
          hasBeenStartedExplicitly = true
          notificationManagerCompat.cancel(BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG, 0)
          return
        }
        // The restart we asked for in onTaskRemoved. Sets the service up from scratch, because the
        // usual reason for getting here is that the process was killed and this one is new. Doing
        // it again in the process that scheduled it — a device where the swipe did not kill
        // anything — is harmless: everything setupAndStartService does can be repeated.
        INTENT_ACTION_RESTART_AFTER_TASK_REMOVED -> {
          setupAndStartService()
          return
        }
        INTENT_ACTION_BOOT_COMPLETED,
        INTENT_ACTION_PACKAGE_REPLACED -> {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (
                !requirementsChecker.hasBackgroundLocationPermission() && !hasBeenStartedExplicitly
            ) {
              notifyUserOfBackgroundLocationRestriction()
            }
          }
          setupAndStartService()
          return
        }
        else -> {}
      }
    } else {
      Timber.d(
          "no intent or action provided, setting up location request and scheduling location ping.",
      )
      hasBeenStartedExplicitly = true
      setupAndStartService()
    }
  }

  private fun startForegroundService() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      try {
        startForeground(
            NOTIFICATION_ID_ONGOING,
            ongoingNotification.getNotification(),
            FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
      } catch (e: ForegroundServiceStartNotAllowedException) {
        Timber.e(
            e,
            "Foreground service start not allowed. backgroundRestricted=${activityManager.isBackgroundRestricted}",
        )
        return
      }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
          NOTIFICATION_ID_ONGOING,
          ongoingNotification.getNotification(),
          FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
      )
    } else {
      startForeground(NOTIFICATION_ID_ONGOING, ongoingNotification.getNotification())
    }
  }

  private fun setupAndStartService() {
    Timber.v("setupAndStartService")
    startForegroundService()
    // Measure for a few minutes after (re)start rather than assuming the user is asleep
    activityDetector.markMoving()
    setupLocationRequest()
    scheduler.scheduleLocationPing()
    significantMotionSensor.setup()
    setupActivityDetector()
    messageProcessor.initialize()
  }

  private fun notifyUserOfBackgroundLocationRestriction() {
    if (
        ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val activityLaunchIntent =
        Intent(applicationContext, MapActivity::class.java)
            .setAction("android.intent.action.MAIN")
            .addCategory("android.intent.category.LAUNCHER")
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val notificationText = getString(R.string.backgroundLocationRestrictionNotificationText)
    val notificationTitle = getString(R.string.backgroundLocationRestrictionNotificationTitle)
    val notification =
        NotificationCompat.Builder(
                applicationContext,
                GeocoderProvider.ERROR_NOTIFICATION_CHANNEL_ID,
            )
            .setContentTitle(notificationTitle)
            .setContentText(notificationText)
            .setAutoCancel(true)
            .setSmallIcon(R.drawable.ic_owntracks_80)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationText))
            .setContentIntent(
                PendingIntent.getActivity(
                    applicationContext,
                    0,
                    activityLaunchIntent,
                    UPDATE_CURRENT_INTENT_FLAGS,
                ),
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build()
    notificationManagerCompat.notify(
        BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG,
        0,
        notification,
    )
  }

  fun sendEventNotification(message: MessageTransition) {
    Timber.d("Sending event notification for $message")
    if (
        !preferences.notificationEvents ||
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val contact = contactsRepo.getById(message.getContactId())
    val timestampInMs = TimeUnit.SECONDS.toMillis(message.timestamp)
    val location = message.description ?: getString(R.string.aLocation)
    val title = contact?.displayName ?: message.topic
    val transitionText =
        getString(
            if (message.getTransition() == Geofence.GEOFENCE_TRANSITION_ENTER) {
              R.string.transitionEntering
            } else {
              R.string.transitionLeaving
            },
        )
    val eventText = "$transitionText $location"
    val whenStr = formatDate(timestampInMs)
    // Need to lock to prevent "clear()" being called while we're adding to it
    val summaryAndInbox =
        synchronized(activeNotifications) {
          activeNotifications.add(
              SpannableString("$whenStr $title $eventText").apply {
                setSpan(
                    StyleSpan(Typeface.BOLD),
                    0,
                    whenStr.length + 1,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
              },
          )
          Timber.v("groupedNotifications: ${activeNotifications.size}")
          val summary =
              resources.getQuantityString(
                  R.plurals.notificationEventsTitle,
                  activeNotifications.size,
                  activeNotifications.size,
              )
          val inbox = NotificationCompat.InboxStyle().setSummaryText(summary)
          activeNotifications.forEach { inbox.addLine(it) }
          Pair(summary, inbox)
        }
    val summary = summaryAndInbox.first
    val inbox = summaryAndInbox.second

    NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_EVENTS)
        .setContentTitle(getString(R.string.events))
        .setContentText(summary)
        .setGroup(NOTIFICATION_GROUP_EVENTS) // same as group of single notifications
        .setGroupSummary(true)
        .setColor(getColor(R.color.OTPrimaryBlue))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setSmallIcon(R.drawable.ic_owntracks_80)
        .setLocalOnly(true)
        .setDefaults(Notification.DEFAULT_ALL)
        .setNumber(activeNotifications.size)
        .setStyle(inbox)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                System.currentTimeMillis().toInt() / 1000,
                Intent(this, MapActivity::class.java),
                UPDATE_CURRENT_INTENT_FLAGS,
            ),
        )
        .setDeleteIntent(
            PendingIntent.getService(
                this,
                1,
                Intent(this, BackgroundService::class.java)
                    .setAction(INTENT_ACTION_CLEAR_NOTIFICATIONS),
                UPDATE_CURRENT_INTENT_FLAGS,
            ),
        )
        .build()
        .run {
          notificationManagerCompat
              .notify(NOTIFICATION_GROUP_EVENTS, NOTIFICATION_ID_EVENT_GROUP, this)
              .also { Timber.v("Event notification sent: $it") }
        }
  }

  fun clearEventStackNotification() {
    Timber.v("clearing notification stack")
    synchronized(activeNotifications) { activeNotifications.clear() }
  }

  private suspend fun onGeofencingEvent(event: GeofencingEvent) {
    if (event.hasError()) {
      Timber.e("geofencingEvent hasError: ${event.errorCode}")
      return
    }
    if (
        event.geofenceTransition == null ||
            event.triggeringGeofences == null ||
            event.triggeringLocation == null
    ) {
      Timber.e("geofencingEvent has no transition or trigger")
      return
    }
    val transition: Int = event.geofenceTransition
    event.triggeringGeofences.forEach { triggeringGeofence ->
      val requestId = triggeringGeofence.requestId
      if (requestId != null) {
        try {
          waypointsRepo.get(requestId.toLong())?.run {
            Timber.d("onWaypointTransition triggered by geofencing event")
            locationProcessor.onWaypointTransition(
                this,
                event.triggeringLocation,
                transition,
                MessageTransition.TRIGGER_CIRCULAR,
            )
          } ?: run { Timber.e("waypoint id $requestId not found for geofence event") }
        } catch (e: NumberFormatException) {
          Timber.e("$requestId from Geofencing event is not a valid request id")
        }
      }
    }
  }

  fun requestOnDemandLocationUpdate(reportType: MessageLocation.ReportType) {
    if (requirementsChecker.hasLocationPermissions()) {
      Timber.d("On demand location request")
      locationProviderClient.singleHighAccuracyLocation(
          callbackForReportType[reportType]!!.value,
          runThingsOnOtherThreads.getBackgroundLooper(),
      )
    } else {
      Timber.e("missing location permission")
    }
  }

  /** Forces the location request to be re-made from the current preferences. */
  private fun setupLocationRequest(): Result<Unit> {
    Timber.v("setupLocationRequest")
    if (!requirementsChecker.hasLocationPermissions()) {
      return Result.failure(Exception("Missing location permission"))
    }
    trackingHandler.post {
      appliedDecision = null
      applyTrackingPolicy()
    }
    return Result.success(Unit)
  }

  /** Safe from any thread; coalesces bursts of events into one evaluation. */
  fun reevaluateTracking() {
    trackingHandler.removeCallbacks(applyTrackingPolicyRunnable)
    trackingHandler.post(applyTrackingPolicyRunnable)
  }

  /** Every fix is evidence for the activity classifier, whatever asked for it. */
  private fun onFix(location: Location) {
    activityDetector.classify(location)
    crashMonitor.onFix(location)
    reevaluateTracking()
  }

  /**
   * SOS started (also on every service start while one is active): send the best fix there is now,
   * then the tracking override takes over. Ended: publish one location carrying `sos: false`.
   */
  private fun onSosChanged(reason: SosReason?) {
    sosSiren.onSosChanged(reason)
    reevaluateTracking()
    if (!requirementsChecker.hasLocationPermissions()) return
    if (reason != null) {
      listOfNotNull(
              locationProviderClient.getLastLocation(),
              locationRepo.currentPublishedLocation.value,
          )
          .maxByOrNull { it.time }
          ?.let { lifecycleScope.launch { locationProcessor.onLocationChanged(it, MessageLocation.ReportType.USER) } }
      requestOnDemandLocationUpdate(MessageLocation.ReportType.USER)
    } else if (sosState.pendingSafe) {
      lifecycleScope.launch {
        if (locationProcessor.publishLocationMessage(MessageLocation.ReportType.USER) == null) {
          requestOnDemandLocationUpdate(MessageLocation.ReportType.USER)
        }
      }
    }
  }

  /**
   * Called by the periodic ping worker. In Auto this is the heartbeat clock.
   *
   * @return true if handled here, false if the caller should send the usual ping
   */
  // shortcut: heartbeat granularity is the ping interval (15 min default) and WorkManager defers
  // it in Doze, so heartbeats land 60-75+ min apart; use an exact alarm if that's not enough.
  fun onLocationPing(): Boolean {
    if (preferences.monitoring != MonitoringMode.Auto) return false
    reevaluateTracking()
    return true
  }

  private fun setupActivityDetector() {
    if (preferences.monitoring == MonitoringMode.Paused) activityDetector.stop()
    else activityDetector.start()
  }

  private fun applyTrackingPolicy() {
    if (!requirementsChecker.hasLocationPermissions()) return
    val now = SystemClock.elapsedRealtime()
    val monitoring = preferences.monitoring
    val secondsStill = activityDetector.secondsStill()
    val sos = sosState.reason != null
    var decision =
        TrackingPolicy.decide(
            TrackingInputs(
                mode = monitoring,
                activity = activityDetector.activity,
                batteryPercent = deviceMetricsProvider.batteryLevel,
                charging =
                    deviceMetricsProvider.batteryStatus.let {
                      it == BatteryStatus.CHARGING || it == BatteryStatus.FULL
                    },
                secondsStill = secondsStill,
                secondsSinceHeartbeat = (now - lastHeartbeatAt) / 1000,
                knobs =
                    LocatorKnobs(
                        intervalSeconds = preferences.locatorInterval,
                        displacementMeters = preferences.locatorDisplacement,
                        priority = preferences.locatorPriority,
                        moveModeIntervalSeconds = preferences.moveModeLocatorInterval,
                        // QPR1 (where balanced-accuracy stopped using GNSS, per #2155) isn't
                        // separately detectable from the Android 16 GA release, so we gate on
                        // Android 16+ generally.
                        significantUsesGnss =
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                                preferences.useGNSSInSignificantMonitoringMode,
                    ),
                sos = sos,
            ),
        )
    if (decision is TrackingDecision.Heartbeat) {
      Timber.i("Auto heartbeat: one precise fix")
      lastHeartbeatAt = now
      requestOnDemandLocationUpdate(MessageLocation.ReportType.PING)
      locationProcessor.publishStatusMessage()
      decision = TrackingDecision.Sleep(decision.reportedMode)
    }
    if (decision is TrackingDecision.Track) lastHeartbeatAt = now // heartbeats are for sleep only
    locationProcessor.reportedMonitoringMode = decision.reportedMode
    // Crash detection: only while moving fast enough to crash or fall, never during an SOS
    val crashArmed =
        !sos &&
            monitoring != MonitoringMode.Paused &&
            decision is TrackingDecision.Track &&
            secondsStill < TrackingPolicy.SLEEP_AFTER_STILL_SECONDS &&
            activityDetector.activity in CRASH_DETECTION_ACTIVITIES
    // Falls at home too (walking, standing, sitting), unless switched off, in every mode but Paused
    val homeArmed = !sos && monitoring != MonitoringMode.Paused && crashMonitor.everywhere
    crashMonitor.update(
        when {
          crashArmed -> activityDetector.activity
          homeArmed -> activityDetector.activity.takeUnless { it in CRASH_DETECTION_ACTIVITIES } ?: MotionActivity.WALKING
          else -> null
        },
    )
    trackingHandler.removeCallbacks(applyTrackingPolicyRunnable)
    if (
        !sos &&
            (crashArmed || (monitoring == MonitoringMode.Auto && decision is TrackingDecision.Track))
    ) {
      // Wake up when the still timer would run out; fixes and steps re-evaluate sooner.
      // shortcut: Handler delays stop while the CPU is suspended, so going to sleep can lag until
      // the next fix or wake-up; move to an AlarmManager alarm if field logs show GPS left on.
      val secondsLeft = (TrackingPolicy.SLEEP_AFTER_STILL_SECONDS - secondsStill).coerceAtLeast(1)
      trackingHandler.postDelayed(applyTrackingPolicyRunnable, secondsLeft * 1000)
    }
    if (decision == appliedDecision) return
    Timber.i("Tracking decision changed from $appliedDecision to $decision")
    appliedDecision = decision
    val callback = callbackForReportType[MessageLocation.ReportType.DEFAULT]!!.value
    when (decision) {
      is TrackingDecision.Track -> {
        val interval = Duration.ofSeconds(decision.intervalSeconds)
        val request =
            LocationRequest(
                // During an SOS each fix is published, so no faster than the interval
                if (preferences.pegLocatorFastestIntervalToInterval || sos) interval
                else Duration.ofSeconds(1),
                decision.displacementMeters,
                null,
                null,
                decision.priority,
                interval,
                null,
            )
        Timber.d("location update request params: $request")
        locationProviderClient.flushLocations()
        locationProviderClient.requestLocationUpdates(
            request,
            callback,
            runThingsOnOtherThreads.getBackgroundLooper(),
        )
      }
      else -> locationProviderClient.removeLocationUpdates(callback)
    }
  }

  private suspend fun setupGeofences() {
    if (requirementsChecker.hasLocationPermissions()) {

      withContext(ioDispatcher) {
        val waypoints = waypointsRepo.getAll()
        Timber.i("Setting up geofences for ${waypoints.size} waypoints")
        val geofences =
            waypoints
                .map {
                  Geofence(
                      it.id.toString(),
                      Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT,
                      2.minutes.inWholeMilliseconds.toInt(),
                      it.geofenceLatitude,
                      it.geofenceLongitude,
                      it.geofenceRadius.toFloat(),
                      Geofence.NEVER_EXPIRE,
                      null,
                  )
                }
                .toList()
        geofencingClient.removeGeofences(this@BackgroundService)
        if (geofences.isNotEmpty()) {
          val request = GeofencingRequest(Geofence.GEOFENCE_TRANSITION_ENTER, geofences)
          geofencingClient.addGeofences(request, this@BackgroundService)
        }
      }
    } else {
      Timber.e("Missing location permission")
    }
  }

  fun onGeocodingProviderResult(latLng: LatLng, reverseGeocodedText: String) {
    if (latLng == lastLocation?.toLatLng()) {
      Timber.v("New reverse geocode for $latLng: $reverseGeocodedText")

      if (lastLocation != null && preferences.notificationLocation) {
            reverseGeocodedText.ifBlank { lastLocation!!.toLatLng().toDisplayString() }
          } else {
            getString(R.string.app_name)
          }
          .run(ongoingNotification::setTitle)
    } else {
      Timber.v(
          "Ignoring reverse geocode for $latLng: $reverseGeocodedText, because my lastPublished location is ${lastLocation?.toLatLng()}",
      )
    }
  }

  override fun onPreferenceChanged(properties: Set<String>) {
    val propertiesWeCareAbout =
        listOf(
            Preferences::locatorInterval.name,
            Preferences::locatorDisplacement.name,
            Preferences::moveModeLocatorInterval.name,
            Preferences::pegLocatorFastestIntervalToInterval.name,
            Preferences::notificationHigherPriority.name,
            Preferences::locatorPriority.name,
            Preferences::useGNSSInSignificantMonitoringMode.name,
        )
    if (
        propertiesWeCareAbout
            .stream()
            .filter { o: String -> properties.contains(o) }
            .collect(Collectors.toSet())
            .isNotEmpty()
    ) {
      Timber.d("locator preferences changed. Resetting location request.")
      setupLocationRequest()
    }
    if (properties.contains("monitoring")) {
      activityDetector.markMoving() // a new mode starts by measuring
      setupLocationRequest()
      significantMotionSensor.setup()
      setupActivityDetector()
      ongoingNotification.setMonitoringMode(preferences.monitoring)
    }
    if (properties.intersect(PREFERENCES_THAT_WIPE_QUEUE_AND_CONTACTS).isNotEmpty()) {
      lifecycleScope.launch { contactsRepo.clearAll() }
    }
    if (properties.contains(Preferences::experimentalFeatures.name)) {
      significantMotionSensor.setup() // arms or cancels as the feature and mode require
    }
  }

  fun reInitializeLocationRequests() {
    Timber.v("Reinitializing location requests")
    runThingsOnOtherThreads.postOnServiceHandlerDelayed(
        {
          if (setupLocationRequest().isSuccess) {
            Timber.d("Getting last location")
            locationProviderClient.getLastLocation()?.run {
              lifecycleScope.launch {
                locationProcessor.onLocationChanged(this@run, MessageLocation.ReportType.DEFAULT)
              }
            }
          }
        },
        0,
    )
  }

  private val localServiceBinder: IBinder = LocalBinder()

  inner class LocalBinder : Binder() {
    val service: BackgroundService
      get() = this@BackgroundService
  }

  override fun onBind(intent: Intent): IBinder {
    super.onBind(intent)
    Timber.d("Background service bound intent=$intent")
    return localServiceBinder
  }

  companion object {
    const val BACKGROUND_LOCATION_RESTRICTION_NOTIFICATION_TAG = "backgroundRestrictionNotification"

    // NEW ACTIONS ALSO HAVE TO BE ADDED TO THE SERVICE INTENT FILTER
    const val INTENT_ACTION_SEND_LOCATION_USER = "org.owntracks.android.SEND_LOCATION_USER"
    const val INTENT_ACTION_SEND_EVENT_CIRCULAR = "org.owntracks.android.SEND_EVENT_CIRCULAR"
    private const val INTENT_ACTION_CLEAR_NOTIFICATIONS =
        "org.owntracks.android.CLEAR_EVENT_NOTIFICATIONS"
    private const val INTENT_ACTION_CLEAR_CONTACTS = "org.owntracks.android.CLEAR_CONTACTS"
    const val INTENT_ACTION_CHANGE_MONITORING = "org.owntracks.android.CHANGE_MONITORING"
    private const val INTENT_ACTION_RESTART_AFTER_TASK_REMOVED =
        "org.owntracks.android.RESTART_AFTER_TASK_REMOVED"
    private const val INTENT_ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
    private const val INTENT_ACTION_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
    /**
     * Long enough that a manufacturer's task-removal cleanup has finished tearing the process down
     * before the restart lands, short enough that the connection is only briefly gone.
     */
    private val TASK_REMOVED_RESTART_DELAY = 5.seconds

    private val CRASH_DETECTION_ACTIVITIES =
        setOf(MotionActivity.VEHICLE, MotionActivity.CYCLING, MotionActivity.RUNNING)

    const val UPDATE_CURRENT_INTENT_FLAGS =
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
  }

  class LocationCallbackWithReportType(
      private val reportType: MessageLocation.ReportType,
      private val locationProcessor: LocationProcessor,
      private val lifecycleCoroutineScope: LifecycleCoroutineScope,
      private val onFix: (Location) -> Unit = {},
  ) : LocationCallback {

    override fun onLocationAvailability(locationAvailability: LocationAvailability) {
      Timber.v("Location availability $locationAvailability")
    }

    override fun onLocationResult(locationResult: LocationResult) {
      Timber.d("Location result received: $locationResult")
      onFix(locationResult.lastLocation)
      onLocationChanged(locationResult.lastLocation, reportType)
    }

    override fun onLocationError() {
      Timber.v("Callback fired with no location received")
    }

    private fun onLocationChanged(location: Location, reportType: MessageLocation.ReportType) {
      Timber.v("backgroundservice location update received: $location, report type $reportType")
      lifecycleCoroutineScope.launch { locationProcessor.onLocationChanged(location, reportType) }
    }

    override fun toString(): String {
      return "Backgroundservice callback[$reportType] "
    }
  }

  class PowerStateLogger(private val applicationContext: Context) {
    private val powerManager =
        applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager

    fun logPowerState(action: String) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Timber.d(
            "triggeringAction=$action " +
                "isPowerSaveMode=${powerManager.isPowerSaveMode} " +
                "locationPowerSaveMode=${powerManager.locationPowerSaveMode} " +
                "isDeviceIdleMode=${powerManager.isDeviceIdleMode} " +
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                  "isDeviceLightIdleMode=${powerManager.isDeviceLightIdleMode} "
                } else {
                  ""
                } +
                "isInteractive=${powerManager.isInteractive} isIgnoringBatteryOptimizations=${powerManager.isIgnoringBatteryOptimizations(applicationContext.packageName)}",
        )
      }
    }
  }
}
