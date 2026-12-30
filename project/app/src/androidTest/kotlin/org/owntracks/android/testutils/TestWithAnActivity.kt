package org.owntracks.android.testutils

import android.app.Activity
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import androidx.test.espresso.Espresso
import androidx.test.espresso.IdlingResource
import androidx.test.espresso.intent.Intents
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import androidx.work.WorkManager
import com.adevinta.android.barista.rule.BaristaRule
import com.adevinta.android.barista.rule.cleardata.ClearDatabaseRule
import com.adevinta.android.barista.rule.cleardata.ClearFilesRule
import com.adevinta.android.barista.rule.cleardata.ClearPreferencesRule
import com.adevinta.android.barista.rule.flaky.FlakyTestRule
import dagger.hilt.android.testing.HiltAndroidRule
import java.lang.reflect.ParameterizedType
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import leakcanary.DetectLeaksAfterTestSuccess
import leakcanary.LeakCanary
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.owntracks.android.BaseApp
import org.owntracks.android.R
import org.owntracks.android.location.LocationProviderClient
import org.owntracks.android.model.messages.MessageBase
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.services.BackgroundService
import org.owntracks.android.test.IdlingResourceWithData
import org.owntracks.android.test.SimpleIdlingResource
import org.owntracks.android.test.ThresholdIdlingResourceInterface
import org.owntracks.android.testutils.rules.ScreenshotTakingOnTestEndRule
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.map.MapTestTags
import org.owntracks.android.ui.map.label
import org.owntracks.android.ui.map.optionTitle
import org.owntracks.android.ui.preferences.load.LoadActivity
import shark.AndroidReferenceMatchers
import timber.log.Timber

@OptIn(ExperimentalTime::class)
abstract class TestWithAnActivity<T : Activity>(private val startActivity: Boolean = true) :
    TestWithCoverageEnabled() {
  @Suppress("UNCHECKED_CAST")
  private val activityClass: Class<T> =
      (javaClass.genericSuperclass as ParameterizedType).actualTypeArguments[0] as Class<T>
  val baristaRule = BaristaRule.create(activityClass)
  private val flakyRule = FlakyTestRule().allowFlakyAttemptsByDefault(1)
  private val clearPreferencesRule: ClearPreferencesRule = ClearPreferencesRule()
  private val clearDatabaseRule: ClearDatabaseRule = ClearDatabaseRule()
  private val clearFilesRule: ClearFilesRule = ClearFilesRule()

  private val screenshotRule = ScreenshotTakingOnTestEndRule()

  @get:Rule(order = 0) @Suppress("LeakingThis") open var hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1) val leakRule = DetectLeaksAfterTestSuccess()

  /** For Compose screens, and the navigation drawer, which is Compose on every screen. */
  @get:Rule(order = 2) val composeRule = createEmptyComposeRule()

  init {
    activeComposeRule = composeRule
  }

  @Inject
  @Named("mockLocationIdlingResource")
  lateinit var mockLocationIdlingResource: SimpleIdlingResource

  @Inject
  @Named("saveConfigurationIdlingResource")
  lateinit var saveConfigurationIdlingResource: SimpleIdlingResource

  @Inject lateinit var mockLocationProviderClient: LocationProviderClient

  init {
    LeakCanary.config =
        LeakCanary.config.copy(
            referenceMatchers =
                AndroidReferenceMatchers.appDefaults +
                    AndroidReferenceMatchers.instanceFieldLeak(
                        className = "android.permission.PermissionUsageHelper",
                        fieldName = "mContext",
                        description = "Android API31 leaks contexts",
                    ) +
                    AndroidReferenceMatchers.instanceFieldLeak(
                        className = "android.permission.PermissionUsageHelper",
                        fieldName = "mPackageManager",
                        description = "Android API31 leaks contexts",
                    ) +
                    AndroidReferenceMatchers.instanceFieldLeak(
                        className = "android.permission.PermissionUsageHelper",
                        fieldName = "mUserContexts",
                        description = "Android API31 leaks contexts",
                    ) +
                    AndroidReferenceMatchers.instanceFieldLeak(
                        className = "android.app.AppOpsManager",
                        fieldName = "mContext",
                        description = "Android API31 leaks contexts",
                    ) +
                    AndroidReferenceMatchers.instanceFieldLeak(
                        className = "android.app.ApplicationPackageManager",
                        fieldName = "mContext",
                        description = "Android API31 leaks contexts",
                    ) +
                    AndroidReferenceMatchers.instanceFieldLeak(
                        className = "android.app.ApplicationPackageManager",
                        fieldName = "mPermissionManager",
                        description = "Android API31 leaks contexts",
                    ),
        )
  }

  @get:Rule
  val ruleChain: RuleChain =
      RuleChain.outerRule(flakyRule)
          .around(baristaRule.activityTestRule)
          .around(clearPreferencesRule)
          .around(clearDatabaseRule)
          .around(clearFilesRule)
          .around(screenshotRule)

  @After
  fun releaseIntents() {
    Intents.release()
  }

  @Before
  fun setUp() {

    hiltRule.inject()
    // clearPackageData is off, so work enqueued by a previous test (MQTT reconnects, the connection
    // watchdog, location pings) survives into this one's process and would otherwise fire mid-test.
    WorkManager.getInstance(InstrumentationRegistry.getInstrumentation().targetContext)
        .cancelAllWork()
        .result
        .get()
    Intents.init()
    if (startActivity) {
      launchActivity()
    }
  }

  fun launchActivity() {
    baristaRule.launchActivity()
  }

  fun launchActivity(intent: Intent) {
    baristaRule.launchActivity(intent)
  }

  val app: BaseApp
    get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BaseApp

  @Inject
  @Named("outgoingQueueIdlingResource")
  lateinit var outgoingQueueIdlingResource: ThresholdIdlingResourceInterface

  @Inject
  @Named("contactsClearedIdlingResource")
  lateinit var contactsClearedIdlingResource: SimpleIdlingResource

  @Inject
  @Named("mqttConnectionIdlingResource")
  lateinit var mqttConnectionIdlingResource: SimpleIdlingResource

  @Inject
  @Named("messageReceivedIdlingResource")
  lateinit var messageReceivedIdlingResource: IdlingResourceWithData<MessageBase>

  private fun waitForMQTTToCompleteAndContactsToBeCleared() {
    Timber.v("Waiting for MQTT connection to be established")
    mqttConnectionIdlingResource.use { Espresso.onIdle() }
    Timber.v("Waiting for MQTT outgoing queue to be empty")
    outgoingQueueIdlingResource.use { Espresso.onIdle() }
    Timber.v("Waiting for MQTT messages that were sent to all be received")
    messageReceivedIdlingResource.use { Espresso.onIdle() }
    contactsClearedIdlingResource.setIdleState(false)
    ContextCompat.startForegroundService(
        app,
        Intent(app, BackgroundService::class.java).apply {
          action = "org.owntracks.android.CLEAR_CONTACTS"
        },
    )
    Timber.v("Waiting for contacts to be cleared")
    contactsClearedIdlingResource.use { Espresso.onIdle() }
    Timber.v("Test setup complete")
  }

  internal fun setupTestActivity(configureConnection: () -> Unit) {
    PreferenceManager.getDefaultSharedPreferences(app)
        .edit()
        .putInt(Preferences::monitoring.name, MonitoringMode.Quiet.value)
        .putString(Preferences::reverseGeocodeProvider.name, "None")
        .apply()
    setNotFirstStartPreferences()
    launchActivity()

    if (activityClass == MapActivity::class.java) {
      grantMapActivityPermissions()
    }

    configureConnection()

    waitUntilActivityVisible()
    waitForMQTTToCompleteAndContactsToBeCleared()
  }

  fun waitUntilActivityVisible() {
    waitUntilActivityVisible(activityClass)
  }

  fun waitUntilActivityVisible(clazz: Class<out Activity>) {
    val startTime = Clock.System.now()
    Timber.d("Waiting for ${activityClass.simpleName} to be visible")
    while (!clazz.isInstance(getCurrentActivity())) {
      Thread.sleep(CONDITION_CHECK_INTERVAL)
      if (Clock.System.now().minus(startTime) >= TIMEOUT) {
        throw AssertionError(
            "Activity ${activityClass.simpleName} not visible after $TIMEOUT milliseconds",
        )
      }
    }
    Timber.d("${activityClass.simpleName} is now visible")
  }

  /** Opens the navigation drawer, from the screen's top bar. */
  fun openNavigationDrawer() {
    composeRule
        .onNodeWithContentDescription(
            getInstrumentation().targetContext.getString(R.string.navigation_drawer_open),
        )
        .performClick()
  }

  /** The map's control tagged [tag], once it's on the screen. */
  fun mapNode(tag: String): SemanticsNodeInteraction {
    composeRule.waitUntil(10.seconds.inWholeMilliseconds) {
      runCatching { composeRule.onNodeWithTag(tag).assertIsDisplayed() }.isSuccess
    }
    return composeRule.onNodeWithTag(tag)
  }

  /** Chooses [mode] from the map's monitoring mode sheet. */
  fun selectMonitoringMode(mode: MonitoringMode) {
    mapNode(MapTestTags.MONITORING_MODE).performClick()
    val option = hasText(app.getString(mode.optionTitle)) and hasClickAction()
    composeRule.waitUntil(5.seconds.inWholeMilliseconds) {
      composeRule.onAllNodes(option).fetchSemanticsNodes().size == 1
    }
    composeRule.onNode(option).performClick()
    composeRule.waitUntil(5.seconds.inWholeMilliseconds) {
      composeRule.onAllNodes(option).fetchSemanticsNodes().isEmpty()
    }
  }

  /** That the map's monitoring mode button shows [mode]. */
  fun assertMonitoringMode(mode: MonitoringMode) {
    composeRule.waitUntil(5.seconds.inWholeMilliseconds) {
      runCatching {
        mapNode(MapTestTags.MONITORING_MODE)
            .assertContentDescriptionEquals(app.getString(mode.label))
      }
          .isSuccess
    }
  }

  fun clickOnMyLocation() {
    mapNode(MapTestTags.MY_LOCATION).performClick()
  }

  /** Clicks the navigation drawer item titled [title]; the drawer must be open. */
  fun clickOnDrawerItem(@StringRes title: Int) {
    drawerItem(title).performClick()
    composeRule.waitForIdle()
  }

  /**
   * The navigation drawer item titled [title], told apart from a screen title or a preference of
   * the same name by being a tab.
   */
  fun drawerItem(@StringRes title: Int) =
      composeRule.onNode(
          hasText(getInstrumentation().targetContext.getString(title)) and
              SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
      )

  fun navigateViaDrawer(@StringRes title: Int) {
    openNavigationDrawer()
    clickOnDrawerItem(title)
  }

  fun reportLocationFromMap(
      locationIdlingResource: IdlingResource?,
      mockLocationFunction: () -> Unit = {},
  ) {
    if (getCurrentActivity() !is MapActivity && getCurrentActivity() !is LoadActivity) {
      navigateViaDrawer(R.string.title_activity_map)
    }
    waitUntilActivityVisible()
    selectMonitoringMode(MonitoringMode.Move)
    mockLocationFunction()

    locationIdlingResource.use(5.seconds) {
      clickOnMyLocation()
      val report = mapNode(MapTestTags.REPORT)
      composeRule.waitUntil(5.seconds.inWholeMilliseconds) {
        runCatching { report.assertIsEnabled() }.isSuccess
      }
      report.performClick()
    }
  }
}
