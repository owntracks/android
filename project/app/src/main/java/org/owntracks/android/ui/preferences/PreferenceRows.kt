package org.owntracks.android.ui.preferences

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.fragment.app.Fragment
import javax.inject.Inject
import kotlin.reflect.KMutableProperty1
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.ui.theme.OwnTracksTheme

/**
 * A preferences screen in Compose, hosted by [PreferencesActivity] while the rest of the
 * preferences are still fragments.
 */
abstract class ComposePreferenceFragment(@StringRes private val titleRes: Int) : Fragment() {
  @Inject lateinit var preferences: Preferences

  /** The title the host shows for this screen. */
  val title: CharSequence
    get() = getString(titleRes)

  override fun onCreateView(
      inflater: LayoutInflater,
      container: ViewGroup?,
      savedInstanceState: Bundle?,
  ): View =
      ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { OwnTracksTheme { ScreenContent() } }
      }

  @Composable protected abstract fun ScreenContent()
}

/** The rows of a preferences screen, scrolling, clear of the navigation bar. */
@Composable
fun PreferenceColumn(content: @Composable ColumnScope.() -> Unit) {
  Column(
      Modifier.fillMaxSize()
          .verticalScroll(rememberScrollState())
          .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
      content = content,
  )
}

/** A preference's value, which follows the preference as it changes, however it's changed. */
@Composable
fun <T> rememberPreference(
    preferences: Preferences,
    property: KMutableProperty1<Preferences, T>,
): State<T> {
  val state = remember(preferences, property) { mutableStateOf(property.get(preferences)) }
  DisposableEffect(preferences, property) {
    val listener =
        object : Preferences.OnPreferenceChangeListener {
          override fun onPreferenceChanged(properties: Set<String>) {
            if (property.name in properties) state.value = property.get(preferences)
          }
        }
    preferences.registerOnPreferenceChangedListener(listener)
    // It may have changed between being read and the listener going on
    state.value = property.get(preferences)
    onDispose { preferences.unregisterOnPreferenceChangedListener(listener) }
  }
  return state
}

/** A row with a switch, which the whole row toggles. */
@Composable
fun SwitchPreference(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
  ListItem(
      headlineContent = { Text(title) },
      supportingContent = summary?.let { { Text(it) } },
      trailingContent = { Switch(checked = checked, onCheckedChange = null) },
      modifier =
          modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
  )
}

/** A switch for a Boolean preference. */
@Composable
fun SwitchPreference(
    preferences: Preferences,
    property: KMutableProperty1<Preferences, Boolean>,
    @StringRes title: Int,
    @StringRes summary: Int? = null,
) {
  val checked by rememberPreference(preferences, property)
  SwitchPreference(
      title = stringResource(title),
      summary = summary?.let { stringResource(it) },
      checked = checked,
      onCheckedChange = { property.set(preferences, it) },
  )
}
