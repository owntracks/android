package org.owntracks.android.ui.preferences

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import javax.inject.Named
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.services.MessageProcessor
import org.owntracks.android.support.RequirementsChecker
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.mixins.WorkManagerInitExceptionNotifier
import org.owntracks.android.ui.preferences.editor.EditorActivity
import org.owntracks.android.ui.status.StatusActivity
import org.owntracks.android.ui.theme.OwnTracksTheme

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class PreferencesActivity :
    AppCompatActivity(),
    WorkManagerInitExceptionNotifier by WorkManagerInitExceptionNotifier.Impl(),
    ServiceStarter by ServiceStarter.Impl() {
  @Inject lateinit var drawerProvider: DrawerProvider

  @Inject lateinit var preferences: Preferences

  @Inject lateinit var requirementsChecker: RequirementsChecker

  @Inject lateinit var messageProcessor: MessageProcessor

  @Inject
  @Named("motionActivityRecognitionAvailable")
  @JvmField
  var motionActivityRecognitionAvailable: Boolean = false

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    val start =
        PreferenceScreen.entries.firstOrNull { it.name == intent.getStringExtra(START_SCREEN_KEY) }
            ?: PreferenceScreen.ROOT
    val dependencies =
        PreferencesDependencies(
            preferences = preferences,
            requirementsChecker = requirementsChecker,
            isEndpointReady = { messageProcessor.isEndpointReady },
            reconnect = { messageProcessor.reconnect() },
            motionActivityRecognitionAvailable = motionActivityRecognitionAvailable,
        )
    setContent {
      OwnTracksTheme {
        PreferencesScreen(
            dependencies = dependencies,
            start = start,
            onNavigate = drawerProvider::navigate,
            onOpenConfiguration = {
              startActivity(
                  Intent(this, EditorActivity::class.java)
                      .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
              )
            },
            onOpenStatus = { startActivity(Intent(this, StatusActivity::class.java)) },
        )
      }
    }

    // We may have come here straight from the WelcomeActivity, so start the service.
    startService(this)

    notifyOnWorkManagerInitFailure(this)
  }

  companion object {
    /** The name of the [PreferenceScreen] to open, above the top-level list. */
    const val START_SCREEN_KEY = "startScreen"
  }
}
