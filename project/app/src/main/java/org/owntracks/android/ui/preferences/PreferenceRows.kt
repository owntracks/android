package org.owntracks.android.ui.preferences

import android.text.Spanned
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import androidx.core.text.toHtml
import kotlin.reflect.KMutableProperty1
import org.owntracks.android.R
import org.owntracks.android.preferences.Preferences

object PreferenceTestTags {
  const val LIST = "preferencesList"
  const val TEXT_FIELD = "preferenceTextField"
}

/** The rows of a preferences screen, scrolling. */
@Composable
fun PreferenceColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(
      modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(PreferenceTestTags.LIST),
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

/** The heading of a group of preferences. */
@Composable
fun PreferenceCategory(@StringRes title: Int, modifier: Modifier = Modifier) {
  Text(
      stringResource(title),
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.primary,
      modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
  )
}

/**
 * A row that does something when tapped, or only says something if [onClick] is null.
 *
 * @param value shown at the row's end, for a short value such as a number
 */
@Composable
fun Preference(
    title: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    summary: String? = null,
    icon: Painter? = null,
    value: String? = null,
    enabled: Boolean = true,
) {
  val alpha = if (enabled) 1f else DISABLED_ALPHA
  ListItem(
      headlineContent = { title?.let { Text(it, color = contentColor(alpha)) } },
      supportingContent = summary?.let { { Text(it, color = supportingColor(alpha)) } },
      leadingContent =
          icon?.let { { Icon(it, contentDescription = null, tint = supportingColor(alpha)) } },
      trailingContent =
          value?.let {
            { Text(it, style = MaterialTheme.typography.bodyLarge, color = supportingColor(alpha)) }
          },
      modifier =
          if (onClick != null) {
            modifier.selectable(
                selected = false,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
          } else {
            modifier
          },
  )
}

/** A row with a switch, which the whole row toggles. */
@Composable
fun SwitchPreference(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
  val alpha = if (enabled) 1f else DISABLED_ALPHA
  ListItem(
      headlineContent = { Text(title, color = contentColor(alpha)) },
      supportingContent = summary?.let { { Text(it, color = supportingColor(alpha)) } },
      trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
      modifier =
          modifier.toggleable(
              value = checked,
              enabled = enabled,
              role = Role.Switch,
              onValueChange = onCheckedChange,
          ),
  )
}

/** A switch for a Boolean preference. */
@Composable
fun SwitchPreference(
    preferences: Preferences,
    property: KMutableProperty1<Preferences, Boolean>,
    @StringRes title: Int,
    @StringRes summary: Int? = null,
    enabled: Boolean = true,
) {
  val checked by rememberPreference(preferences, property)
  SwitchPreference(
      title = stringResource(title),
      summary = summary?.let { stringResource(it) },
      checked = checked,
      onCheckedChange = { property.set(preferences, it) },
      enabled = enabled,
  )
}

/** A row showing which of [options] is chosen, tapped to choose another from a dialog. */
@Composable
fun <T> ListPreference(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
) {
  var choosing by rememberSaveable { mutableStateOf(false) }
  Preference(
      title = title,
      summary = options.firstOrNull { it.first == selected }?.second,
      icon = icon,
      onClick = { choosing = true },
      modifier = modifier,
  )
  if (choosing) {
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(title) },
        text = {
          Column(Modifier.selectableGroup()) {
            options.forEach { (option, label) ->
              Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier =
                      Modifier.fillMaxWidth()
                          .selectable(
                              selected = option == selected,
                              role = Role.RadioButton,
                              onClick = {
                                choosing = false
                                onSelect(option)
                              },
                          )
                          .padding(vertical = 12.dp),
              ) {
                RadioButton(selected = option == selected, onClick = null)
                Text(label, Modifier.padding(start = 16.dp))
              }
            }
          }
        },
        confirmButton = {
          TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }
}

/** A row for an enum preference, its options' labels in [labels], in the enum's order. */
@Composable
inline fun <reified T : Enum<T>> ListPreference(
    preferences: Preferences,
    property: KMutableProperty1<Preferences, T>,
    @StringRes title: Int,
    labels: List<String>,
    icon: Painter? = null,
    noinline onSelect: (T) -> Unit = { property.set(preferences, it) },
) {
  val selected by rememberPreference(preferences, property)
  ListPreference(
      title = stringResource(title),
      options = enumValues<T>().toList().zip(labels),
      selected = selected,
      onSelect = onSelect,
      icon = icon,
  )
}

/**
 * A row for a piece of text, edited in a dialog.
 *
 * @param summary what the row says under its title; with none, it shows the value itself, or for a
 *   [secret] whether it's set
 * @param showValue whether to show the value at the row's end, as well as a [summary]
 * @param validate gives the error to show for a value that can't be saved, or null if it can
 * @param allowedChar the only characters that can be typed, if not all of them
 */
@Composable
fun TextPreference(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    showValue: Boolean = false,
    dialogMessage: String? = null,
    validate: (String) -> String? = { null },
    allowedChar: ((Char) -> Boolean)? = null,
    maxLength: Int? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    enabled: Boolean = true,
) {
  var editing by rememberSaveable { mutableStateOf(false) }
  val notSet = stringResource(R.string.preferencesNotSet)
  val valueSummary =
      when {
        value.isBlank() -> notSet
        secret -> stringResource(R.string.preferencesSet)
        else -> value
      }
  Preference(
      title = title,
      summary = summary ?: valueSummary,
      value = if (summary != null && showValue) valueSummary else null,
      onClick = { editing = true },
      enabled = enabled,
      modifier = modifier,
  )
  if (editing) {
    var text by
        rememberSaveable(stateSaver = TextFieldValue.Saver) {
          mutableStateOf(TextFieldValue(value, TextRange(value.length)))
        }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val save = {
      error = validate(text.text)
      if (error == null) {
        editing = false
        if (text.text != value) onValueChange(text.text)
      }
    }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(title) },
        text = {
          Column {
            dialogMessage?.let { Text(it, Modifier.padding(bottom = 16.dp)) }
            OutlinedTextField(
                value = text,
                onValueChange = { new ->
                  val filtered =
                      new.text
                          .let { s -> allowedChar?.let { s.filter(it) } ?: s }
                          .let { s -> maxLength?.let { s.take(it) } ?: s }
                  text =
                      if (filtered == new.text) new
                      else TextFieldValue(filtered, TextRange(filtered.length))
                  error = null
                },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                visualTransformation =
                    if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = if (secret) KeyboardType.Password else keyboardType,
                        autoCorrectEnabled = false,
                    ),
                modifier = Modifier.fillMaxWidth().testTag(PreferenceTestTags.TEXT_FIELD),
            )
          }
        },
        confirmButton = {
          TextButton(onClick = save) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
          TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }
}

/** A row for a whole number preference, edited in a dialog. */
@Composable
fun IntPreference(
    preferences: Preferences,
    property: KMutableProperty1<Preferences, Int>,
    @StringRes title: Int,
    modifier: Modifier = Modifier,
    @StringRes summary: Int? = null,
    @StringRes dialogMessage: Int? = null,
    range: IntRange = 0..Int.MAX_VALUE,
    validationError: String = stringResource(R.string.preferencesNumberValidationError),
) {
  val value by rememberPreference(preferences, property)
  TextPreference(
      title = stringResource(title),
      value = value.toString(),
      onValueChange = { property.set(preferences, it.toInt()) },
      summary = summary?.let { stringResource(it) },
      showValue = true,
      dialogMessage = dialogMessage?.let { stringResource(it) },
      validate = { if (it.toIntOrNull() in range) null else validationError },
      allowedChar = Char::isDigit,
      keyboardType = KeyboardType.Number,
      modifier = modifier,
  )
}

/** A string resource with HTML in it, such as links, as text Compose can show. */
@Composable
fun htmlStringResource(@StringRes id: Int): AnnotatedString {
  val text = LocalResources.current.getText(id)
  return if (text is Spanned) {
    AnnotatedString.fromHtml(
        text.toHtml(HtmlCompat.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE),
    )
  } else {
    AnnotatedString(text.toString())
  }
}

private const val DISABLED_ALPHA = 0.38f

@Composable
private fun contentColor(alpha: Float) = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)

@Composable
private fun supportingColor(alpha: Float) =
    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
