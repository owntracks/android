package org.owntracks.android.ui.preferences.about

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.getSystemService
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.owntracks.android.BuildConfig.GIT_COMMIT
import org.owntracks.android.BuildConfig.TRANSLATION_COUNT
import org.owntracks.android.R
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.theme.OwnTracksTheme
import timber.log.Timber

// An AppCompatActivity rather than a ComponentActivity, so AppCompatDelegate applies the app's
// light/dark preference to the configuration that OwnTracksTheme reads.
@AndroidEntryPoint
class AboutActivity : AppCompatActivity() {
  @Inject lateinit var drawerProvider: DrawerProvider

  /** The libraries the app is built with, from the build's AboutLibraries definitions. */
  private var libraries by mutableStateOf(emptyList<Library>())

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    val packageInfo =
        try {
          packageManager.getPackageInfoCompat(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
          Timber.w(e, "Couldn't get our own package info")
          null
        }
    val info =
        AboutInfo(
            versionName = packageInfo?.versionName,
            versionCode = packageInfo?.let(PackageInfoCompat::getLongVersionCode),
            flavor = getString(R.string.aboutFlavorName),
            commit = GIT_COMMIT,
            translationCount = TRANSLATION_COUNT,
        )
    lifecycleScope.launch {
      libraries =
          withContext(Dispatchers.IO) {
            try {
              parseLibraries(
                  resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use {
                    it.readText()
                  },
              )
            } catch (e: IOException) {
              Timber.w(e, "Couldn't read the list of libraries")
              emptyList()
            } catch (e: SerializationException) {
              Timber.w(e, "Couldn't read the list of libraries")
              emptyList()
            }
          }
    }
    setContent {
      OwnTracksTheme {
        AboutScreen(
            info = info,
            libraries = libraries,
            onNavigate = drawerProvider::navigate,
            onOpenUrl = ::openUrl,
            onCopyCommit = ::copyCommit,
        )
      }
    }
  }

  private fun openUrl(url: String) {
    try {
      startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (e: ActivityNotFoundException) {
      Timber.w(e, "Nothing to open $url with")
    }
  }

  private fun copyCommit() {
    getSystemService<ClipboardManager>()
        ?.setPrimaryClip(ClipData.newPlainText("commit", GIT_COMMIT))
    // Android 13 and later confirm a copy themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      Toast.makeText(this, R.string.aboutCommitCopied, Toast.LENGTH_SHORT).show()
    }
  }

  // https://stackoverflow.com/a/74741495
  private fun PackageManager.getPackageInfoCompat(packageName: String): PackageInfo =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
      } else {
        @Suppress("DEPRECATION") getPackageInfo(packageName, 0)
      }
}
