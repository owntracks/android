package org.owntracks.android.ui.preferences.editor

import android.content.Intent
import android.content.Intent.ACTION_CREATE_DOCUMENT
import android.content.Intent.EXTRA_TITLE
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.owntracks.android.R
import org.owntracks.android.di.CoroutineScopes
import org.owntracks.android.ui.preferences.load.LoadActivity
import org.owntracks.android.ui.theme.OwnTracksTheme
import timber.log.Timber

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class EditorActivity : AppCompatActivity() {
  private val viewModel: EditorViewModel by viewModels()

  @Inject @CoroutineScopes.IoDispatcher lateinit var ioDispatcher: CoroutineDispatcher

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val configuration by viewModel.effectiveConfiguration.collectAsStateWithLifecycle()
        val snackbarHostState = remember { SnackbarHostState() }
        val resources = LocalResources.current
        LaunchedEffect(Unit) {
          viewModel.messages.collect { snackbarHostState.showSnackbar(resources.getString(it)) }
        }
        EditorScreen(
            configuration = configuration,
            preferenceKeys = viewModel.preferenceKeys,
            snackbarHostState = snackbarHostState,
            onNavigateUp = ::finish,
            onExport = ::exportConfigurationToFile,
            onImportFile = ::showImportConfigurationFilePickerView,
            onSetValue = viewModel::setNewPreferenceValue,
        )
      }
    }
  }

  private fun showImportConfigurationFilePickerView() {
    val b = Bundle()
    b.putBoolean(LoadActivity.FLAG_IN_APP, true)
    startActivity(Intent(this, LoadActivity::class.java), b)
  }

  private val saveIntentActivityLauncher =
      registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { activityResult
        ->
        val uri = activityResult.data?.data
        if (activityResult.resultCode != RESULT_OK || uri == null) {
          Timber.e("Could not export config: result ${activityResult.resultCode}, uri $uri")
          viewModel.showMessage(R.string.preferencesExportError)
          return@registerForActivityResult
        }
        val exportedConfig = viewModel.effectiveConfiguration.value
        lifecycleScope.launch {
          val exported =
              withContext(ioDispatcher) {
                runCatching {
                  contentResolver.openOutputStream(uri)?.use {
                    it.write(exportedConfig.toByteArray())
                  } ?: error("Couldn't open $uri")
                }
                    .onFailure { Timber.e(it, "Could not export config") }
                    .isSuccess
              }
          viewModel.showMessage(
              if (exported) R.string.preferencesExportSuccess else R.string.preferencesExportError,
          )
        }
      }

  private fun exportConfigurationToFile() {
    val shareIntent =
        Intent(ACTION_CREATE_DOCUMENT).apply {
          type = "*/*"
          putExtra(EXTRA_TITLE, "config.otrc")
        }
    saveIntentActivityLauncher.launch(shareIntent)
  }
}
