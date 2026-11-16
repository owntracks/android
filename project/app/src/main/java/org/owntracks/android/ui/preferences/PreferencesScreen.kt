package org.owntracks.android.ui.preferences

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.Preferences.Companion.EXPERIMENTAL_FEATURE_SHOW_EXPERIMENTAL_PREFERENCE_UI
import org.owntracks.android.preferences.types.AppTheme
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** The screens of the preferences: the top-level list, and the groups it leads to. */
enum class PreferenceScreen(@StringRes val title: Int, @DrawableRes val icon: Int) {
  ROOT(R.string.title_activity_preferences, R.drawable.ic_baseline_settings_24),
  CONNECTION(R.string.preferencesServer, R.drawable.ic_baseline_settings_ethernet_24),
  MAP(R.string.preferencesMap, R.drawable.ic_baseline_map_24),
  REPORTING(R.string.preferencesReporting, R.drawable.ic_baseline_send_24),
  NOTIFICATIONS(R.string.preferencesNotification, R.drawable.ic_baseline_notifications_24),
  REMOTE_CONTROL(R.string.preferencesRemoteControl, R.drawable.baseline_settings_remote_24),
  ADVANCED(R.string.preferencesAdvanced, R.drawable.ic_baseline_settings_suggest_24),
  EXPERIMENTAL(R.string.preferencesExperimental, R.drawable.science_24),
}

/**
 * What the preferences need from outside: the stored preferences, and things only an app can do.
 */
class PreferencesDependencies(
    val preferences: Preferences,
    val requirementsChecker: RequirementsChecker,
    /** Whether there's an endpoint to reconnect to. */
    val isEndpointReady: () -> Boolean,
    val reconnect: suspend () -> Result<Unit>,
    /** Whether the device can tell how it's moving. */
    val motionActivityRecognitionAvailable: Boolean,
)

/**
 * The preferences: a top-level list leading to groups of preferences, each with its own screen,
 * going back up with back.
 *
 * @param start the screen to open first, above the top-level list
 * @param onOpenConfiguration called to open the configuration editor
 * @param onOpenStatus called to open the status screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreferencesScreen(
    dependencies: PreferencesDependencies,
    start: PreferenceScreen,
    onNavigate: (DrawerDestination) -> Unit,
    onOpenConfiguration: () -> Unit,
    onOpenStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val stack =
      rememberSaveable(
          saver =
              listSaver(
                  save = { stack -> stack.map { it.name } },
                  restore = { names ->
                    mutableStateListOf(*names.map(PreferenceScreen::valueOf).toTypedArray())
                  },
              ),
      ) {
        mutableStateListOf(PreferenceScreen.ROOT).apply {
          if (start != PreferenceScreen.ROOT) add(start)
        }
      }
  val goBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  var reconnectError by rememberSaveable { mutableStateOf<String?>(null) }
  val reconnecting = stringResource(R.string.reconnecting)
  val connected = stringResource(R.string.CONNECTED)
  val reconnect: () -> Unit = {
    // With nothing to reconnect to, there's nothing to do
    if (dependencies.isEndpointReady()) {
      scope.launch {
        val shown = launch { snackbarHostState.showSnackbar(reconnecting) }
        val result = dependencies.reconnect()
        shown.cancel()
        result
            .onSuccess { snackbarHostState.showSnackbar(connected) }
            .onFailure { reconnectError = result.toString() }
      }
    }
  }

  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.PREFERENCES,
      onNavigate = onNavigate,
  ) {
    // Each screen has its own top bar, so the whole screen follows a back gesture, the one under
    // it showing through. Each also keeps its scroll position and dialogs while another is over it.
    NavDisplay(
        backStack = stack,
        onBack = goBack,
        modifier = modifier,
        entryProvider = { screen ->
          NavEntry(screen) {
            PreferenceScaffold(
                screen = screen,
                isTopLevel = screen == PreferenceScreen.ROOT,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onBack = goBack,
                onReconnect = reconnect,
                onOpenStatus = onOpenStatus,
                snackbarHostState = snackbarHostState,
            ) { padding ->
              val screenModifier = Modifier.padding(padding)
              val preferences = dependencies.preferences
              when (screen) {
                PreferenceScreen.ROOT ->
                    RootPreferences(
                        preferences,
                        onOpen = { stack.add(it) },
                        onOpenConfiguration = onOpenConfiguration,
                        modifier = screenModifier,
                    )
                PreferenceScreen.CONNECTION -> ConnectionPreferences(preferences, screenModifier)
                PreferenceScreen.MAP -> MapPreferences(preferences, screenModifier)
                PreferenceScreen.REPORTING ->
                    ReportingPreferences(
                        preferences,
                        dependencies.motionActivityRecognitionAvailable,
                        screenModifier,
                    )
                PreferenceScreen.NOTIFICATIONS ->
                    NotificationPreferences(
                        preferences,
                        dependencies.requirementsChecker,
                        screenModifier,
                    )
                PreferenceScreen.REMOTE_CONTROL ->
                    RemoteControlPreferences(preferences, screenModifier)
                PreferenceScreen.ADVANCED ->
                    AdvancedPreferences(
                        preferences,
                        dependencies.requirementsChecker,
                        screenModifier,
                    )
                PreferenceScreen.EXPERIMENTAL ->
                    ExperimentalPreferences(preferences, screenModifier)
              }
            }
          }
        },
    )
  }

  reconnectError?.let { error ->
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = { reconnectError = null },
        icon = { Icon(painterResource(R.drawable.ic_baseline_sync_problem_24), null) },
        title = { Text(stringResource(R.string.ERROR)) },
        text = { Text(error) },
        confirmButton = {
          TextButton(
              onClick = {
                clipboard.setText(AnnotatedString(error))
                reconnectError = null
              },
          ) {
            Text(stringResource(R.string.copyText))
          }
        },
        dismissButton = {
          TextButton(onClick = { reconnectError = null }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }
}

/**
 * A preferences screen with its top bar: the drawer's button at the top level, and a back arrow
 * below it. The connection's also has buttons to reconnect and to show the status.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreferenceScaffold(
    screen: PreferenceScreen,
    isTopLevel: Boolean,
    onOpenDrawer: () -> Unit,
    onBack: () -> Unit,
    onReconnect: () -> Unit,
    onOpenStatus: () -> Unit,
    snackbarHostState: SnackbarHostState,
    content: @Composable (PaddingValues) -> Unit,
) {
  Scaffold(
      snackbarHost = { SnackbarHost(snackbarHostState) },
      topBar = {
        TopAppBar(
            title = { Text(stringResource(screen.title)) },
            navigationIcon = {
              if (isTopLevel) {
                IconButton(onClick = onOpenDrawer) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              } else {
                IconButton(onClick = onBack) {
                  Icon(
                      Icons.AutoMirrored.Filled.ArrowBack,
                      contentDescription =
                          stringResource(androidx.appcompat.R.string.abc_action_bar_up_description),
                  )
                }
              }
            },
            actions = {
              if (screen == PreferenceScreen.CONNECTION) {
                IconButton(onClick = onReconnect) {
                  Icon(
                      painterResource(R.drawable.ic_baseline_autorenew_24),
                      contentDescription = stringResource(R.string.reconnect),
                  )
                }
                IconButton(onClick = onOpenStatus) {
                  Icon(
                      painterResource(R.drawable.ic_outline_info_24),
                      contentDescription = stringResource(R.string.title_activity_status),
                  )
                }
              }
            },
            colors = ownTracksTopAppBarColors(),
        )
      },
      content = content,
  )
}

/** The top-level list: the theme, and the groups of preferences. */
@Composable
private fun RootPreferences(
    preferences: Preferences,
    onOpen: (PreferenceScreen) -> Unit,
    onOpenConfiguration: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val mode by rememberPreference(preferences, Preferences::mode)
  val experimentalFeatures by rememberPreference(preferences, Preferences::experimentalFeatures)
  PreferenceColumn(modifier) {
    ListPreference<AppTheme>(
        preferences,
        Preferences::theme,
        R.string.preferencesTheme,
        stringArrayResource(R.array.themeLabels).toList(),
        icon = painterResource(R.drawable.ic_baseline_palette_24),
    )
    PreferenceScreen.entries
        .filter { it != PreferenceScreen.ROOT }
        .filter {
          it != PreferenceScreen.EXPERIMENTAL ||
              EXPERIMENTAL_FEATURE_SHOW_EXPERIMENTAL_PREFERENCE_UI in experimentalFeatures
        }
        .forEach { screen ->
          Preference(
              title = stringResource(screen.title),
              summary =
                  if (screen == PreferenceScreen.CONNECTION) {
                    stringResource(
                        when (mode) {
                          ConnectionMode.MQTT -> R.string.mode_mqtt_private_label
                          ConnectionMode.HTTP -> R.string.mode_http_private_label
                        },
                    )
                  } else {
                    null
                  },
              icon = painterResource(screen.icon),
              onClick = { onOpen(screen) },
          )
        }
    Preference(
        title = stringResource(R.string.configurationManagement),
        icon = painterResource(R.drawable.ic_baseline_import_export_24),
        onClick = onOpenConfiguration,
    )
  }
}
