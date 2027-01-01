package org.owntracks.android.ui.preferences

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.security.KeyChain
import android.security.KeyChain.EXTRA_NAME
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.StringMaxTwoAlphaNumericChars
import timber.log.Timber

/** Where to connect to, and as whom: for MQTT or for HTTP, whichever [Preferences.mode] is. */
@Composable
fun ConnectionPreferences(preferences: Preferences, modifier: Modifier = Modifier) {
  val mode by rememberPreference(preferences, Preferences::mode)
  val mqtt = mode == ConnectionMode.MQTT
  PreferenceColumn(modifier) {
    ListPreference<ConnectionMode>(
        preferences,
        Preferences::mode,
        R.string.preferencesProfileId,
        stringArrayResource(R.array.connectionModes).toList(),
    )

    PreferenceCategory(R.string.preferencesCategoryConnectionEndpoint)
    if (mqtt) {
      val host by rememberPreference(preferences, Preferences::host)
      val clientId by rememberPreference(preferences, Preferences::clientId)
      val hostError = stringResource(R.string.preferencesHostValidationError)
      val clientIdError = stringResource(R.string.preferencesClientIdValidationError)
      TextPreference(
          title = stringResource(R.string.preferencesHost),
          value = host,
          onValueChange = { preferences.host = it },
          validate = { if (it.isBlank()) hostError else null },
          allowedChar = { it.isAsciiLetterOrDigit() || it == '-' || it == '.' },
          keyboardType = KeyboardType.Uri,
      )
      IntPreference(
          preferences,
          Preferences::port,
          R.string.preferencesPort,
          range = 1..65535,
          validationError = stringResource(R.string.preferencesPortValidationError),
      )
      TextPreference(
          title = stringResource(R.string.preferencesClientId),
          value = clientId,
          onValueChange = { preferences.clientId = it },
          validate = { if (it.isBlank()) clientIdError else null },
          allowedChar = Char::isAsciiLetterOrDigit,
          maxLength = 23,
      )
      SwitchPreference(preferences, Preferences::ws, R.string.preferencesWebsocket)
    } else {
      val url by rememberPreference(preferences, Preferences::url)
      val urlError = stringResource(R.string.preferencesUrlValidationError)
      TextPreference(
          title = stringResource(R.string.preferencesUrl),
          value = url,
          onValueChange = { preferences.url = it },
          validate = { if (it.toHttpUrlOrNull() == null) urlError else null },
          allowedChar = { !it.isWhitespace() },
          keyboardType = KeyboardType.Uri,
      )
    }

    PreferenceCategory(R.string.preferencesCategoryConnectionIdentification)
    val deviceId by rememberPreference(preferences, Preferences::deviceId)
    val tid by rememberPreference(preferences, Preferences::tid)
    val deviceIdError = stringResource(R.string.preferencesDeviceNameValidationError)
    val tidError = stringResource(R.string.preferencesTrackerIdValidationError)
    TextPreference(
        title = stringResource(R.string.preferencesDeviceName),
        value = deviceId,
        onValueChange = { preferences.deviceId = it },
        validate = { if (it.isBlank()) deviceIdError else null },
        allowedChar = Char::isAsciiLetterOrDigit,
    )
    TextPreference(
        title = stringResource(R.string.preferencesTrackerId),
        value = tid.value,
        onValueChange = { preferences.tid = StringMaxTwoAlphaNumericChars(it) },
        validate = { if (it.isBlank()) tidError else null },
        allowedChar = Char::isAsciiLetterOrDigit,
        maxLength = 2,
    )

    PreferenceCategory(R.string.preferencesCategoryConnectionCredentials)
    val username by rememberPreference(preferences, Preferences::username)
    val password by rememberPreference(preferences, Preferences::password)
    TextPreference(
        title = stringResource(R.string.preferencesUsername),
        value = username,
        onValueChange = { preferences.username = it },
    )
    TextPreference(
        title = stringResource(R.string.preferencesBrokerPassword),
        value = password,
        onValueChange = { preferences.password = it },
        secret = true,
    )

    if (mqtt) {
      PreferenceCategory(R.string.tls)
      SwitchPreference(preferences, Preferences::tls, R.string.tls)
      ClientCertificatePreference(preferences)
      val context = LocalContext.current
      val installCertificate =
          rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
      // Before Android 10, a certificate can only be installed from the security settings
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Preference(
            title = stringResource(R.string.preferencesClientCrtInstall),
            onClick = {
              installCertificate.launch(
                  KeyChain.createInstallIntent().putExtra(EXTRA_NAME, "owntracks-client-cert"),
              )
            },
        )
      }
      Preference(
          title = stringResource(R.string.preferencesCaCrtInstall),
          onClick = { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) },
      )

      PreferenceCategory(R.string.preferencesParameters)
      IntPreference(
          preferences,
          Preferences::keepalive,
          R.string.preferencesKeepalive,
          dialogMessage = R.string.preferencesKeepaliveDialogMessage,
          validationError = stringResource(R.string.preferencesKeepaliveValidationError, 0),
      )
      SwitchPreference(
          preferences,
          Preferences::cleanSession,
          R.string.preferencesCleanSessionEnabled,
      )
    }
  }
}

/**
 * The client certificate to connect with, chosen from those installed on the device. One that's
 * been chosen but has since been removed from the device is forgotten.
 */
@Composable
private fun ClientCertificatePreference(preferences: Preferences) {
  val activity = LocalActivity.current
  val context = LocalContext.current
  val alias by rememberPreference(preferences, Preferences::tlsClientCrt)
  var checked by remember { mutableStateOf(false) }
  var choosing by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    val removed =
        alias.isNotBlank() &&
            withContext(Dispatchers.IO) {
              runCatching { KeyChain.getCertificateChain(context, alias).isNullOrEmpty() }
                  .onFailure { Timber.w(it, "Couldn't look up the client certificate $alias") }
                  .getOrDefault(false)
            }
    if (removed) {
      Timber.w("Client cert for $alias no longer exists in device store.")
      preferences.tlsClientCrt = ""
    }
    checked = true
  }
  val choose = {
    activity?.let {
      KeyChain.choosePrivateKeyAlias(
          it,
          { chosen ->
            if (chosen != null) {
              ContextCompat.getMainExecutor(context).execute { preferences.tlsClientCrt = chosen }
            }
          },
          null,
          null,
          null,
          null,
      )
    }
  }
  Box {
    Preference(
        title = stringResource(R.string.preferencesClientCrt),
        summary = alias.ifBlank { stringResource(R.string.preferencesNotSet) },
        enabled = checked,
        onClick = { if (alias.isBlank()) choose() else choosing = true },
    )
    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
      DropdownMenuItem(
          text = { Text(stringResource(R.string.select)) },
          onClick = {
            choosing = false
            choose()
          },
      )
      DropdownMenuItem(
          text = { Text(stringResource(R.string.menuClear)) },
          onClick = {
            choosing = false
            preferences.tlsClientCrt = ""
          },
      )
    }
  }
}

private fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
