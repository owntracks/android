package org.owntracks.android.ui.tours

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.model.messages.Tour
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.theme.OwnTracksTheme
import timber.log.Timber

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class ToursActivity : AppCompatActivity() {
  @Inject lateinit var drawerProvider: DrawerProvider

  internal val viewModel: ToursViewModel by viewModels()
  private val snackbarHostState = SnackbarHostState()

  private val actions =
      object : TourActions {
        override fun onShare(tour: Tour) = share(tour)

        override fun onOpen(tour: Tour) = open(tour)

        override fun onCopyLink(tour: Tour) = copyLink(tour)

        override fun onDelete(tour: Tour) = viewModel.delete(tour)
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val tours by viewModel.tours.collectAsStateWithLifecycle()
        val waiting by viewModel.waiting.collectAsStateWithLifecycle()
        ToursScreen(
            tours = tours,
            waiting = waiting,
            snackbarHostState = snackbarHostState,
            onNavigate = drawerProvider::navigate,
            onRefresh = viewModel::refresh,
            onCreate = viewModel::create,
            actions = actions,
        )
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.events.collect(::onEvent) }
    }
  }

  override fun onStart() {
    super.onStart()
    // Each time, as the server's list may have changed since, from another device or its web UI
    viewModel.refresh()
  }

  private suspend fun onEvent(event: ToursEvent) {
    when (event) {
      is ToursEvent.Created -> {
        val result =
            snackbarHostState.showSnackbar(
                getString(R.string.toursCreated),
                actionLabel = getString(R.string.shareContact),
                duration = SnackbarDuration.Long,
            )
        if (result == SnackbarResult.ActionPerformed) share(event.tour)
      }
      is ToursEvent.CreationFailed ->
          snackbarHostState.showSnackbar(
              event.error?.let { getString(R.string.toursCreationFailed, it) }
                  ?: getString(R.string.toursCreationFailedNoReason),
              duration = SnackbarDuration.Long,
          )
      ToursEvent.NoReply -> {
        val result =
            snackbarHostState.showSnackbar(
                getString(R.string.toursNoReply),
                actionLabel = getString(R.string.toursRetry),
                duration = SnackbarDuration.Long,
            )
        if (result == SnackbarResult.ActionPerformed) viewModel.refresh()
      }
    }
  }

  internal fun share(tour: Tour) {
    val url = tour.url ?: return
    startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, url)
                .apply { if (tour.label.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, tour.label) },
            null,
        ),
    )
  }

  internal fun open(tour: Tour) {
    val url = tour.url ?: return
    try {
      startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
      Timber.w(e, "Nothing to open $url with")
    }
  }

  internal fun copyLink(tour: Tour) {
    val url = tour.url ?: return
    getSystemService<ClipboardManager>()
        ?.setPrimaryClip(ClipData.newRawUri(tour.label, url.toUri()))
    // Android 13 and later confirm a copy themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      lifecycleScope.launch { snackbarHostState.showSnackbar(getString(R.string.toursLinkCopied)) }
    }
  }
}
