package org.owntracks.android.ui.map

import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.owntracks.android.R
import org.owntracks.android.net.trailkeep.TrailkeepApi
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode

/**
 * In-app QR reader, because some camera apps (GrapheneOS's) don't hand codes to other apps. Reads
 * a phone setup code (owntracks:///config?inline=...) or an invite link (<server>/join/<code>).
 * Construct it in onCreate: it registers an activity result.
 */
class QrScanner(
    private val activity: AppCompatActivity,
    private val preferences: () -> Preferences,
    private val onJoined: () -> Unit,
) {
  private val launcher =
      activity.registerForActivityResult(ScanContract()) { result -> result.contents?.let(::handle) }

  fun scan() =
      launcher.launch(
          ScanOptions()
              .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
              .setPrompt(activity.getString(R.string.qr_scan_prompt))
              .setBeepEnabled(false)
              .setOrientationLocked(false),
      )

  private fun handle(text: String) {
    val prefs = preferences()
    val code = TrailkeepApi.inviteCode(text)
    when {
      text.startsWith("owntracks:///config") && !prefs.allowConfigurationByURIAndConfigFile ->
          // Off by default so links from elsewhere can't reconfigure the app; scanning here is the
          // person's own action, so ask once instead of failing
          MaterialAlertDialogBuilder(activity)
              .setTitle(R.string.qr_allow_setup_title)
              .setMessage(R.string.qr_allow_setup_body)
              .setPositiveButton(R.string.qr_allow_setup_yes) { _, _ ->
                prefs.allowConfigurationByURIAndConfigFile = true
                importConfig(text)
              }
              .setNegativeButton(android.R.string.cancel, null)
              .show()
      text.startsWith("owntracks:///config") -> importConfig(text)
      code == null -> say(activity.getString(R.string.qr_unknown))
      prefs.mode == ConnectionMode.HTTP && TrailkeepApi.sameServer(text, prefs.url) -> join(prefs, code)
      // Not set up yet, or another server: the invite page there creates the account
      else ->
          MaterialAlertDialogBuilder(activity)
              .setTitle(R.string.qr_other_server_title)
              .setMessage(R.string.qr_other_server_body)
              .setPositiveButton(R.string.qr_open_invite) { _, _ ->
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text.trim())))
              }
              .setNegativeButton(android.R.string.cancel, null)
              .show()
    }
  }

  private fun importConfig(link: String) =
      activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(activity.packageName))

  private fun join(prefs: Preferences, code: String) {
    val api = TrailkeepApi(OkHttpClient(), prefs.url, prefs.username, prefs.password)
    activity.lifecycleScope.launch {
      withContext(Dispatchers.IO) { runCatching { api.joinInvite(code) } }
          .onSuccess {
            onJoined()
            say(activity.getString(R.string.qr_joined, it))
          }
          .onFailure {
            say(if (it is IOException && !it.message.isNullOrBlank()) it.message!! else activity.getString(R.string.invite_failed))
          }
    }
  }

  private fun say(message: String) {
    MaterialAlertDialogBuilder(activity).setMessage(message).setPositiveButton(R.string.invite_done, null).show()
  }
}
