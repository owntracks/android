package org.owntracks.android.ui.status.logs

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.core.app.ShareCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlin.random.Random
import org.owntracks.android.BuildConfig
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme
import timber.log.Timber

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class LogViewerActivity : AppCompatActivity() {
  val viewModel: LogViewerViewModel by viewModels()

  private val shareIntentActivityLauncher =
      registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        LogViewerScreen(
            uiState = uiState,
            onNavigateUp = ::finish,
            onQueryChange = viewModel::setQuery,
            onLevelEnabledChange = viewModel::setLevelEnabled,
            onClearLog = viewModel::clearLog,
            onShare = ::shareLogs,
        )
      }
    }
  }

  private fun shareLogs() {
    val key = "${getRandomHexString()}/debug=${viewModel.isDebugEnabled()}/owntracks-debug.txt"
    val logExportUri = "content://${BuildConfig.APPLICATION_ID}.log/$key".toUri()
    val shareIntent =
        ShareCompat.IntentBuilder(this)
            .setType("text/plain")
            .setSubject(getString(R.string.exportLogFileSubject))
            .setChooserTitle(R.string.exportLogFilePrompt)
            .setStream(logExportUri)
            .createChooserIntent()
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) // Temporary. No need to revoke.
            .also { Timber.v("Created share intent of r$logExportUri") }
    grantUriPermission("android", logExportUri, Intent.FLAG_GRANT_READ_URI_PERMISSION).also {
      Timber.v("Granted READ_URI_PERMISSION permission to $logExportUri")
    }
    shareIntentActivityLauncher.launch(shareIntent)
  }

  private fun getRandomHexString(): String {
    return Random.nextInt(0X1000000).toString(16)
  }
}
