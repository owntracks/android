package org.owntracks.android.preferences

import android.os.Build
import android.os.Build.VERSION.SDK_INT
import androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_AUTO_BATTERY
import androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.reflect.KMutableProperty
import kotlin.reflect.KProperty
import kotlin.reflect.full.companionObject
import kotlin.reflect.full.companionObjectInstance
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.isSubtypeOf
import kotlin.reflect.jvm.jvmErasure
import kotlin.reflect.typeOf
import org.owntracks.android.BuildConfig
import org.owntracks.android.location.LocatorPriority
import org.owntracks.android.model.messages.MessageConfiguration
import org.owntracks.android.preferences.types.AppTheme
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.FromConfiguration
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.preferences.types.MqttProtocolLevel
import org.owntracks.android.preferences.types.MqttQos
import org.owntracks.android.preferences.types.ReverseGeocodeProvider
import org.owntracks.android.preferences.types.StringMaxTwoAlphaNumericChars
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.ui.map.MapLayerStyle
import timber.log.Timber

@Singleton
class Preferences
@Inject
constructor(
    private val preferencesStore: PreferencesStore,
    @param:Named("importConfigurationIdlingResource")
    private val importConfigurationIdlingResource: SimpleIdlingResource,
) {
  val allConfigKeys =
      Preferences::class.declaredMemberProperties.filter { property ->
        property.annotations.any { annotation -> annotation is Preference }
      }

  private val importableConfigKeys = allConfigKeys.filter { property ->
    property.annotations.any { annotation -> annotation is Preference && annotation.importable }
  }

  /** Names of preferences that exist but are never changed by [importConfiguration]. */
  val nonImportableConfigKeyNames: Set<String> =
      (allConfigKeys - importableConfigKeys.toSet()).map { it.name }.toSet()

  private val mqttExportedConfigKeys = allConfigKeys.filter { property ->
    property.annotations.any { annotation -> annotation is Preference && annotation.exportModeMqtt }
  }
  private val httpExportedConfigKeys = allConfigKeys.filter { property ->
    property.annotations.any { annotation -> annotation is Preference && annotation.exportModeHttp }
  }

  private val placeholder = Any()
  private val listeners = HashMap<OnPreferenceChangeListener, Any>()

  private val remappedPreferenceKeys = mapOf("pubExtendedData" to Preferences::extendedData)

  /*
  To initialize the defaults for each property, we can simply get the property. This should set
  the value in the underlying backing store to be the default, as only the backing store knows
  which properties have not already been set
   */
  private fun initializeDefaults() {
    Timber.d("Initializing defaults for unset preferences")
    allConfigKeys.forEach { it.get(this) }
  }

  /**
   * Imports a value for a key String. Untyped, so basically accepts anything for any key string
   *
   * @param key key to set preference for
   * @param value value to try and set
   */
  fun importKeyValue(key: String, value: Any) {
    importPreference(
        allConfigKeys.filterIsInstance<KMutableProperty<*>>().first { it.name == key },
        value,
    )
  }

  /**
   * We're going to loop through every existing preference, filtered by those that are actually set
   * on the given [MessageConfiguration]. For each of those, we're going to either just set the
   * preference, or if it's an Enum, convert from the value in the [MessageConfiguration] to the
   * actual Enum type.
   *
   * @param configuration the [MessageConfiguration] to import
   */
  fun importConfiguration(configuration: MessageConfiguration) {
    PreferencesStore.Transaction(this, preferencesStore).use {
      importableConfigKeys
          .filterIsInstance<KMutableProperty<*>>()
          .filter { configuration.containsKey(it.name) }
          .forEach {
            val configValue = configuration[it.name]
            if (configValue == null) {
              resetPreference(it.name)
            } else {
              Timber.d("Importing configuration key ${it.name} -> $configValue")
              try {
                // We need to convert the imported config value into an enum if the type of the
                // preference is
                // actually an enum
                importPreference(it, configValue)
              } catch (_: java.lang.IllegalArgumentException) {
                Timber.w(
                    "Trying to import wrong type of preference for ${it.name}. " +
                        "Expected ${it.getter.returnType} but given ${configValue.javaClass}. Ignoring.",
                )
              }
            }
          }

      remappedPreferenceKeys
          .filter { configuration.containsKey(it.key) && !configuration.containsKey(it.value.name) }
          .forEach { (key, property) ->
            val configValue = configuration[key]
            if (configValue == null) {
              resetPreference(key)
            } else {
              Timber.d("Importing configuration key $key -> $configValue")
              try {
                importPreference(property, configValue)
              } catch (_: java.lang.IllegalArgumentException) {
                Timber.w(
                    "Trying to import wrong type of preference for $key. " +
                        "Expected ${property.getter.returnType} but given ${configValue.javaClass}. Ignoring.",
                )
              }
            }
          }
    }
    importConfigurationIdlingResource.setIdleState(true)
  }

  /**
   * Resolves an untyped incoming config value to the proper Kotlin type for the given preference
   * property, without actually setting it. Returns null if the value cannot be resolved (e.g., no
   * [FromConfiguration] method found for an enum type).
   */
  private fun resolvePreferenceValue(it: KMutableProperty<*>, value: Any): Any? {
    if (
        it.returnType.isSubtypeOf(typeOf<Enum<*>>()) ||
            it.returnType.isSubtypeOf(typeOf<Enum<*>?>())
    ) {
      // Find the companion object method annotated with FromConfiguration with a single parameter
      // that's the same type as the configuration value
      val conversionMethod =
          it.returnType.jvmErasure.companionObject?.members?.firstOrNull { method ->
            method.annotations.any { it is FromConfiguration } &&
                method.parameters.size == 2 &&
                method.parameters.any { it.type.jvmErasure == value.javaClass.kotlin }
          } ?: return null
      return conversionMethod.call(it.returnType.jvmErasure.companionObjectInstance, value)
    } else if (
        it.returnType.isSubtypeOf(typeOf<StringMaxTwoAlphaNumericChars>()) && value is String
    ) {
      return StringMaxTwoAlphaNumericChars(value)
    } else if (value is String) {
      return when {
        it.returnType.isSubtypeOf(typeOf<Set<*>>()) ->
            value.split(",").map { it.trim() }.filter { it.isNotBlank() }.toSortedSet()
        it.returnType.isSubtypeOf(typeOf<Boolean>()) -> value.lowercase().toBoolean()
        it.returnType.isSubtypeOf(typeOf<Float>()) -> value.toFloat()
        it.returnType.isSubtypeOf(typeOf<Int>()) -> value.toInt()
        it.returnType.isSubtypeOf(typeOf<Long>()) -> value.toLong()
        else -> value
      }
    } else {
      return value
    }
  }

  /**
   * Imports an untyped value to a known preference type
   *
   * @param it the preference to set
   * @param value untyped value to try and set
   */
  private fun importPreference(it: KMutableProperty<*>, value: Any) {
    val resolved = resolvePreferenceValue(it, value)
    if (resolved != null) {
      it.setter.call(this, resolved)
    } else {
      Timber.i("Unknown preference key ${it.name}")
    }
  }

  /**
   * Returns (currentValueString, resolvedIncomingValueString) for the named importable preference,
   * so callers can compare them without false positives from mismatched type representations (e.g.
   * enum `"One"` vs raw JSON integer `1`). Returns null if [key] is not a known importable
   * preference.
   */
  fun resolvedPreferencePair(key: String, incomingValue: Any?): Pair<String?, String?>? {
    val property =
        importableConfigKeys.filterIsInstance<KMutableProperty<*>>().firstOrNull { it.name == key }
            ?: return null
    val currentStr = property.getter.call(this)?.toString()
    val resolvedStr =
        if (incomingValue != null) {
          try {
            resolvePreferenceValue(property, incomingValue)?.toString()
          } catch (_: Exception) {
            incomingValue.toString()
          }
        } else null
    return Pair(currentStr, resolvedStr)
  }

  fun getPreferenceByName(name: String): Any? {
    return allConfigKeys.first { it.name == name }.get(this)
  }

  private fun resetPreference(name: String) {
    preferencesStore.remove(name)
  }

  /* Persisted preferences */
  @Preference var autostartOnBoot: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var cleanSession: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var clientId: String by preferencesStore

  @Preference var connectionTimeoutSeconds: Int by preferencesStore

  @Preference var debugLog: Boolean by preferencesStore

  @Preference var deviceId: String by preferencesStore

  // Number of seconds that must have elapsed since the last GPS location before we accept a network
  // location
  @Preference var discardNetworkLocationThresholdSeconds: Int by preferencesStore

  @Preference(exportModeMqtt = false) var dontReuseHttpClient: Boolean by preferencesStore

  @Preference var enableMapRotation: Boolean by preferencesStore

  @Preference var encryptionKey: String by preferencesStore

  @Preference var experimentalFeatures: Set<String> by preferencesStore

  @Preference var fusedRegionDetection: Boolean by preferencesStore

  // Days to keep the locations received from contacts for. 0 keeps none.
  @Preference var historyRetentionDays: Int by preferencesStore

  @Preference(exportModeHttp = false) var host: String by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false, importable = false)
  var allowIntentControl: Boolean by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false, importable = false)
  var intentAuthKey: String by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false, importable = false)
  var allowConfigurationByURIAndConfigFile: Boolean by preferencesStore

  @Preference var ignoreInaccurateLocations: Int by preferencesStore

  @Preference var ignoreStaleLocations: Float by preferencesStore

  @Preference(exportModeHttp = false) var info: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var keepalive: Int by preferencesStore

  @Preference var locatorDisplacement: Int by preferencesStore

  @Preference var locatorInterval: Int by preferencesStore

  @Preference var locatorPriority: LocatorPriority? by preferencesStore

  @Preference var useGNSSInSignificantMonitoringMode: Boolean by preferencesStore

  @Preference var mapLayerStyle: MapLayerStyle by preferencesStore

  // Maximum plausible ground speed in km/h between consecutive published fixes. 0 disables the
  // implausible-speed (teleport) filter.
  @Preference var maxImplausibleSpeedKmh: Int by preferencesStore

  @Preference var mode: ConnectionMode by preferencesStore

  @Preference var monitoring: MonitoringMode by preferencesStore

  @Preference var moveModeLocatorInterval: Int by preferencesStore

  @Preference(exportModeHttp = false) var mqttProtocolLevel: MqttProtocolLevel by preferencesStore

  @Preference var notificationEvents: Boolean by preferencesStore

  @Preference var notificationGeocoderErrors: Boolean by preferencesStore

  @Preference var notificationHigherPriority: Boolean by preferencesStore

  @Preference var notificationLocation: Boolean by preferencesStore

  @Preference var opencageApiKey: String by preferencesStore

  @Preference var osmTileScaleFactor: Float by preferencesStore

  @Preference var password: String by preferencesStore

  @Preference var pegLocatorFastestIntervalToInterval: Boolean by preferencesStore

  @Preference var ping: Int by preferencesStore

  @Preference(exportModeHttp = false) var port: Int by preferencesStore

  @Preference var extendedData: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var pubQos: MqttQos by preferencesStore

  @Preference(exportModeHttp = false) var pubRetain: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var pubTopicBase: String by preferencesStore

  @Preference var publishLocationOnConnect: Boolean by preferencesStore

  @Preference var cmd: Boolean by preferencesStore

  // Base URL of the Recorder to read history from. May contain credentials.
  @Preference var recorderUrl: String by preferencesStore

  // Seconds a software-detected region transition candidate must persist before being committed.
  // 0 commits on the first qualifying fix. See LocationProcessor.
  @Preference var regionTransitionDwellSeconds: Int by preferencesStore

  @Preference var remoteConfiguration: Boolean by preferencesStore

  @Preference var reverseGeocodeProvider: ReverseGeocodeProvider by preferencesStore

  @Preference var showRegionsOnMap: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var sub: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var subQos: MqttQos by preferencesStore

  @Preference(exportModeHttp = false) var subTopic: String by preferencesStore

  @Preference var theme: AppTheme by preferencesStore

  @Preference(exportModeHttp = false) var tls: Boolean by preferencesStore

  @Preference(exportModeHttp = false) var tlsClientCrt: String by preferencesStore

  @Preference var tid: StringMaxTwoAlphaNumericChars by preferencesStore

  @Preference(exportModeMqtt = false) var url: String by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false)
  var userDeclinedEnableLocationPermissions: Boolean by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false)
  var userDeclinedEnableBackgroundLocationPermissions: Boolean by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false)
  var userDeclinedEnableLocationServices: Boolean by preferencesStore

  @Preference(exportModeMqtt = false, exportModeHttp = false)
  var userDeclinedEnableNotificationPermissions: Boolean by preferencesStore

  @Preference var username: String by preferencesStore

  @Preference(exportModeHttp = false) var ws: Boolean by preferencesStore

  // Preferences we store but don't export / import
  var firstStart: Boolean by preferencesStore
  var setupCompleted: Boolean by preferencesStore

  // Needs to be after all the preferences are declared, otherwise the delegates are null.
  init {
    initializeDefaults()
  }

  /* Derived / non-stored preferences */
  val pubQosEvents: MqttQos
    get() {
      return pubQos
    }

  val pubQosLocations: MqttQos
    get() {
      return pubQos
    }

  val pubQosWaypoints = MqttQos.Zero

  val pubQosStatus = MqttQos.Zero

  val pubRetainLocations: Boolean
    get() {
      return pubRetain
    }

  val pubRetainWaypoints: Boolean = false
  val pubRetainStatus: Boolean = false
  val pubRetainEvents: Boolean = false
  val pubTopicBaseWithUserDetails: String
    get() {
      return pubTopicBase.replace("%u", username.ifBlank { "user" }).replace("%d", deviceId)
    }

  val eventTopicSuffix = "/event"
  val commandTopicSuffix = "/cmd"
  val infoTopicSuffix = "/info"
  val statusTopicSuffix = "/status"
  private val waypointsTopicSuffix = "/waypoints"
  private val waypointTopicSuffix = "/waypoint"

  val receivedCommandsTopic: String
    get() {
      return pubTopicBaseWithUserDetails + commandTopicSuffix
    }

  val pubTopicEvents: String
    get() {
      return pubTopicBaseWithUserDetails + eventTopicSuffix
    }

  val pubTopicLocations: String
    get() {
      return pubTopicBaseWithUserDetails
    }

  // When publishing all waypoints
  val pubTopicWaypoints: String
    get() {
      return pubTopicBaseWithUserDetails + waypointsTopicSuffix
    }

  // For single waypoints on create / update
  val pubTopicWaypoint: String
    get() {
      return pubTopicBaseWithUserDetails + waypointTopicSuffix
    }

  // For status command
  val pubTopicStatus: String
    get() {
      return pubTopicBaseWithUserDetails + statusTopicSuffix
    }

  fun setMonitoringNext() {
    monitoring = monitoring.next()
  }

  // SharedPreferencesImpl stores its listeners as a list of WeakReferences. So we shouldn't use a
  // lambda as a listener, as that'll just get GC'd and then mysteriously disappear
  // https://stackoverflow.com/a/3104265/352740
  fun registerOnPreferenceChangedListener(listener: OnPreferenceChangeListener) {
    synchronized(listeners) { listeners[listener] = placeholder }
  }

  fun unregisterOnPreferenceChangedListener(listener: OnPreferenceChangeListener) {
    synchronized(listeners) { listeners.remove(listener) }
  }

  fun exportToMessage(): MessageConfiguration {
    return MessageConfiguration()
        .apply { set("_build", BuildConfig.VERSION_CODE) }
        .apply {
          when (mode) {
            ConnectionMode.MQTT -> mqttExportedConfigKeys
            ConnectionMode.HTTP -> httpExportedConfigKeys
          }.forEach { property -> property.get(this@Preferences)?.run { set(property.name, this) } }
        }
  }

  fun notifyChanged(properties: Set<KProperty<*>>) {
    val propertyNames = properties.map { it.name }.toSet()
    synchronized(listeners) {
      listeners
          .toMap() // TODO migrate the notifications to async, so we can get rid of this clone
          .forEach { it.key.onPreferenceChanged(propertyNames) }
    }
  }

  companion object {
    const val EXPERIMENTAL_FEATURE_SHOW_EXPERIMENTAL_PREFERENCE_UI = "showExperimentalPreferenceUI"
    const val EXPERIMENTAL_FEATURE_LOCATION_PING_USES_HIGH_ACCURACY_LOCATION_REQUEST =
        "locationPingUsesHighAccuracyLocationRequest"
    const val EXPERIMENTAL_FEATURE_REQUEST_LOCATION_ON_SIGNIFICANT_MOTION =
        "requestLocationOnSignificantMotion"

    internal val EXPERIMENTAL_FEATURES =
        setOf(
            EXPERIMENTAL_FEATURE_SHOW_EXPERIMENTAL_PREFERENCE_UI,
            EXPERIMENTAL_FEATURE_LOCATION_PING_USES_HIGH_ACCURACY_LOCATION_REQUEST,
            EXPERIMENTAL_FEATURE_REQUEST_LOCATION_ON_SIGNIFICANT_MOTION,
        )

    val SYSTEM_NIGHT_AUTO_MODE by lazy {
      if (SDK_INT > Build.VERSION_CODES.Q) {
        MODE_NIGHT_FOLLOW_SYSTEM
      } else {
        MODE_NIGHT_AUTO_BATTERY
      }
    }
    // These preferences changing should trigger wiping the contacts and messagequeue
    val PREFERENCES_THAT_WIPE_QUEUE_AND_CONTACTS =
        setOf(
            Preferences::mode.name,
            Preferences::url.name,
            Preferences::port.name,
            Preferences::host.name,
            Preferences::username.name,
            Preferences::clientId.name,
            Preferences::tlsClientCrt.name,
        )
  }

  @Target(AnnotationTarget.PROPERTY)
  @Retention(AnnotationRetention.RUNTIME)
  annotation class Preference(
      val exportModeMqtt: Boolean = true,
      val exportModeHttp: Boolean = true,
      val importable: Boolean = true,
  )

  interface OnPreferenceChangeListener {
    fun onPreferenceChanged(properties: Set<String>)
  }
}
