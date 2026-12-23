package org.owntracks.android.ui.map.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import org.owntracks.android.R
import org.owntracks.android.data.history.HistoryPoint
import org.owntracks.android.data.history.RecorderResult
import org.owntracks.android.data.history.Stop
import org.owntracks.android.data.history.Track

@Composable
fun HistoryPanel(viewModel: HistoryViewModel) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val address by viewModel.stopAddress.collectAsStateWithLifecycle()
  state?.let {
    BackHandler(onBack = viewModel::close)
    HistoryPanel(
        state = it,
        stopAddress = address,
        onClose = viewModel::close,
        onDate = viewModel::showDate,
        onTime = viewModel::selectTime,
        onStop = viewModel::selectStop,
        onRetry = viewModel::retry,
    )
  }
}

@Composable
fun HistoryPanel(
    state: HistoryUiState,
    stopAddress: String?,
    onClose: () -> Unit,
    onDate: (LocalDate) -> Unit,
    onTime: (Long) -> Unit,
    onStop: (Stop) -> Unit,
    onRetry: () -> Unit,
) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.systemBars.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                ),
            )
            .padding(bottom = 8.dp),
    ) {
      // Always takes up its space, so that the panel doesn't jump when loading finishes
      Box(Modifier.fillMaxWidth().height(4.dp)) {
        if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
      }
      Row(
          Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            state.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        DayPicker(state.date, onDate)
        IconButton(onClick = onClose) {
          Icon(Icons.Default.Close, stringResource(R.string.historyClose))
        }
      }
      if (state.track.points.isNotEmpty()) {
        TrackDetails(state, stopAddress, onTime, onStop)
      } else if (!state.isLoading) {
        Text(
            stringResource(R.string.historyEmpty),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
      }
      RecorderNotice(state, onRetry)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(date: LocalDate, onDate: (LocalDate) -> Unit) {
  val today = LocalDate.now()
  var showDialog by rememberSaveable { mutableStateOf(false) }

  IconButton(onClick = { onDate(date.minusDays(1)) }) {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
        stringResource(R.string.historyPreviousDay),
    )
  }
  TextButton(onClick = { showDialog = true }) {
    Text(
        when (date) {
          today -> stringResource(R.string.historyToday)
          today.minusDays(1) -> stringResource(R.string.historyYesterday)
          else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        },
        maxLines = 1,
    )
  }
  IconButton(onClick = { onDate(date.plusDays(1)) }, enabled = date < today) {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        stringResource(R.string.historyNextDay),
    )
  }

  if (showDialog) {
    // The date picker works in UTC, whatever the timezone
    val pickerState =
        rememberDatePickerState(
            initialSelectedDateMillis =
                date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates =
                object : SelectableDates {
                  override fun isSelectableDate(utcTimeMillis: Long) =
                      utcDate(utcTimeMillis) <= LocalDate.now()

                  override fun isSelectableYear(year: Int) = year <= LocalDate.now().year
                },
        )
    DatePickerDialog(
        onDismissRequest = { showDialog = false },
        confirmButton = {
          TextButton(
              onClick = {
                showDialog = false
                pickerState.selectedDateMillis?.let { onDate(utcDate(it)) }
              },
          ) {
            Text(stringResource(android.R.string.ok))
          }
        },
        dismissButton = {
          TextButton(onClick = { showDialog = false }) {
            Text(stringResource(android.R.string.cancel))
          }
        },
    ) {
      DatePicker(pickerState)
    }
  }
}

private fun utcDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
private fun TrackDetails(
    state: HistoryUiState,
    stopAddress: String?,
    onTime: (Long) -> Unit,
    onStop: (Stop) -> Unit,
) {
  val track = state.track
  val time = rememberTimeFormatter()
  val selected = state.selected ?: return
  val first = track.points.first().timestamp
  val last = track.points.last().timestamp

  Text(
      summary(track),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 16.dp),
  )

  if (last > first) {
    val description = stringResource(R.string.historyTimeSlider)
    val selectedTime = time(selected.timestamp)
    Slider(
        value = ((state.time ?: last) - first).toFloat() / (last - first),
        onValueChange = { onTime(first + ((last - first) * it.toDouble()).toLong()) },
        modifier =
            Modifier.padding(horizontal = 16.dp).semantics {
              contentDescription = description
              stateDescription = selectedTime
            },
    )
  }

  Text(
      pointDescription(selected, time),
      style = MaterialTheme.typography.bodyLarge,
      modifier = Modifier.padding(horizontal = 16.dp),
  )
  if (stopAddress != null) {
    Text(
        stopAddress,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
  }

  if (track.stops.isNotEmpty()) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
      itemsIndexed(track.stops) { index, stop ->
        FilterChip(
            selected = stop == state.selectedStop,
            onClick = { onStop(stop) },
            label = {
              Text(
                  stringResource(
                      R.string.historyStop,
                      index + 1,
                      time(stop.arrived),
                      time(stop.left),
                      duration(stop.durationSeconds),
                  ),
              )
            },
        )
      }
    }
  }
}

@Composable
private fun RecorderNotice(state: HistoryUiState, onRetry: () -> Unit) {
  val message =
      when (val recorder = state.recorder) {
        null,
        is RecorderResult.Success -> return
        // The phone's own history is all there is, which only needs explaining if it has nothing
        RecorderResult.Unavailable ->
            if (state.track.points.isEmpty()) stringResource(R.string.historyNoRecorder) else return
        is RecorderResult.HttpError ->
            if (recorder.code == 401 || recorder.code == 403) {
              stringResource(R.string.historyRecorderUnauthorized)
            } else {
              stringResource(R.string.historyRecorderHttpError, recorder.code)
            }
        RecorderResult.Unreachable -> stringResource(R.string.historyRecorderUnreachable)
        RecorderResult.NotARecorder -> stringResource(R.string.historyRecorderInvalid)
      }
  Row(
      Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    val isFailure = state.recorder is RecorderResult.Failure
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color =
            if (isFailure) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
    )
    if (isFailure) {
      TextButton(onClick = onRetry) { Text(stringResource(R.string.historyRetry)) }
    }
  }
}

@Composable
private fun summary(track: Track): String =
    listOf(
            if (track.distanceMetres >= 1000) {
              stringResource(R.string.historyKilometres, track.distanceMetres / 1000)
            } else {
              stringResource(R.string.historyMetres, track.distanceMetres.toInt())
            },
            pluralStringResource(R.plurals.historyStops, track.stops.size, track.stops.size),
            pluralStringResource(R.plurals.historyPoints, track.points.size, track.points.size),
        )
        .joinToString(SEPARATOR)

@Composable
private fun pointDescription(point: HistoryPoint, time: (Long) -> String): String =
    listOfNotNull(
            time(point.timestamp),
            point.velocity.takeIf { it > 0 }?.let { stringResource(R.string.historySpeed, it) },
            point.accuracy.takeIf { it > 0 }?.let { stringResource(R.string.historyAccuracy, it) },
            point.battery?.let { stringResource(R.string.historyBattery, it) },
        )
        .joinToString(SEPARATOR)

@Composable
private fun duration(seconds: Long): String {
  val hours = (seconds / 3600).toInt()
  val minutes = (seconds % 3600 / 60).toInt()
  return if (hours > 0) stringResource(R.string.historyHoursMinutes, hours, minutes)
  else stringResource(R.string.historyMinutes, minutes)
}

/** Follows the device's 12 or 24 hour setting, which java.time's formatters don't. */
@Composable
private fun rememberTimeFormatter(): (Long) -> String {
  val context = LocalContext.current
  val zone = ZoneId.systemDefault()
  return remember(context, zone) {
    val format = android.text.format.DateFormat.getTimeFormat(context)
    return@remember { epochSeconds: Long -> format.format(Date(epochSeconds * 1000)) }
  }
}

private const val SEPARATOR = " · "
