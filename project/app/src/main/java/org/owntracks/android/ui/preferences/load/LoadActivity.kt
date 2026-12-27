package org.owntracks.android.ui.preferences.load

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme
import timber.log.Timber

@SuppressLint("GoogleAppIndexingApiWarning")
// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class LoadActivity : AppCompatActivity() {
  @get:VisibleForTesting val viewModel: LoadViewModel by viewModels()
  private var importJob: Job? = null
  private var canNavigateUp by mutableStateOf(false)
  private val snackbarHostState = SnackbarHostState()

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val status by viewModel.configurationImportStatus.collectAsStateWithLifecycle()
        val items by viewModel.configItems.collectAsStateWithLifecycle()
        val importError by viewModel.importError.collectAsStateWithLifecycle()
        LoadScreen(
            status = status,
            items = items,
            importError = importError,
            canNavigateUp = canNavigateUp,
            snackbarHostState = snackbarHostState,
            onNavigateUp = ::finish,
            onCancel = ::finish,
            onApply = viewModel::saveConfiguration,
        )
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.configurationImportStatus.collect {
          Timber.d("ImportStatus is $it")
          if (it == ImportStatus.SAVED) {
            finish()
          }
        }
      }
    }
    handleIntent(intent)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setHasBack(false)
    handleIntent(intent)
  }

  private fun setHasBack(hasBackArrow: Boolean) {
    canNavigateUp = hasBackArrow
  }

  private fun handleIntent(intent: Intent?) {
    if (intent == null) {
      Timber.e("no intent provided")
      return
    }

    setHasBack(intent.getBundleExtra("_args")?.getBoolean(FLAG_IN_APP, false) ?: false)

    val action = intent.action
    if (Intent.ACTION_VIEW == action) {
      val uri = intent.data
      if (uri != null) {
        Timber.v("uri: %s", uri)
        if (ContentResolver.SCHEME_CONTENT == uri.scheme) {
          // A file another app opened with us, so external configuration must be allowed. Files
          // picked from within the app are the user's own choice, and aren't gated.
          if (!viewModel.externalConfigurationAllowed()) return
          importJob?.cancel()
          importJob = lifecycleScope.launch {
            try {
              val content = withContext(Dispatchers.IO) { getContentFromURI(uri) }
              viewModel.extractPreferences(content)
            } catch (e: IOException) {
              viewModel.configurationImportFailed(e)
            } catch (e: SecurityException) {
              viewModel.configurationImportFailed(e)
            }
          }
        } else {
          viewModel.extractPreferencesFromUri(uri.toString())
        }
      } else {
        viewModel.configurationImportFailed(
            Exception(getString(R.string.preferencesImportNoURIGiven)),
        )
      }
    } else {
      val pickerIntent = Intent(Intent.ACTION_GET_CONTENT)
      pickerIntent.addCategory(Intent.CATEGORY_OPENABLE)
      pickerIntent.type = "*/*"
      try {
        filePickerResultLauncher.launch(
            Intent.createChooser(pickerIntent, getString(R.string.loadActivitySelectAFile)),
        )
      } catch (ex: ActivityNotFoundException) {
        lifecycleScope.launch {
          snackbarHostState.showSnackbar(getString(R.string.loadActivityNoFileExplorerFound))
        }
      }
    }
  }

  private val filePickerResultLauncher =
      registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
          val uri = it.data?.data
          importJob?.cancel()
          importJob = lifecycleScope.launch {
            val content =
                if (uri != null) {
                  try {
                    withContext(Dispatchers.IO) { getContentFromURI(uri) }
                  } catch (e: IOException) {
                    Timber.e(e, "Could not extract content from $uri")
                    ByteArray(0)
                  } catch (e: SecurityException) {
                    Timber.e(e, "Could not extract content from $uri")
                    ByteArray(0)
                  }
                } else {
                  ByteArray(0)
                }
            viewModel.extractPreferences(content)
          }
        } else {
          finish()
        }
      }

  @Throws(IOException::class)
  private fun getContentFromURI(uri: Uri): ByteArray =
      contentResolver.openInputStream(uri)?.use { it.readBytes() }
          ?: throw IOException("Could not open input stream for $uri")

  companion object {
    const val FLAG_IN_APP = "INAPP"
  }
}
