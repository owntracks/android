package org.owntracks.android.ui.map.history

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
      } else {
        // Takes up as much space as a track, so that going through the days doesn't move anything
        Box {
          TrackSkeleton(isVisible = state.isLoading)
          if (!state.isLoading) NoTrack(state.recorder)
        }
      }
      RecorderNotice(state.recorder, onRetry)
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
  // Wide enough for a date, so that the arrow stays put when going back a few days
  TextButton(onClick = { showDialog = true }, modifier = Modifier.widthIn(min = 128.dp)) {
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

  // Every row is always there, and as tall as in the skeleton
  SingleLine(
      stopAddress ?: summary(track),
      MaterialTheme.typography.bodyMedium,
      MaterialTheme.colorScheme.onSurfaceVariant,
  )

  Box(Modifier.fillMaxWidth().height(SLIDER_HEIGHT).padding(horizontal = 16.dp)) {
    if (last > first) {
      val description = stringResource(R.string.historyTimeSlider)
      val selectedTime = time(selected.timestamp)
      Slider(
          value = ((state.time ?: last) - first).toFloat() / (last - first),
          onValueChange = { onTime(first + ((last - first) * it.toDouble()).toLong()) },
          modifier =
              Modifier.align(Alignment.Center).semantics {
                contentDescription = description
                stateDescription = selectedTime
              },
      )
    }
  }

  SingleLine(pointDescription(selected, time), MaterialTheme.typography.bodyLarge)

  LazyRow(
      contentPadding = PaddingValues(horizontal = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = STOPS_HEIGHT),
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

/** Text that scrolls if it's too long, rather than wrapping and making the panel taller. */
@Composable
private fun SingleLine(text: String, style: TextStyle, color: Color = Color.Unspecified) {
  Text(
      text,
      style = style,
      color = color,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = 16.dp).basicMarquee(),
  )
}

/** The outline of [TrackDetails], or only the space it needs if it isn't visible. */
@Composable
private fun TrackSkeleton(isVisible: Boolean) {
  val alpha =
      if (isVisible) {
        rememberInfiniteTransition()
            .animateFloat(
                initialValue = 0.12f,
                targetValue = 0.04f,
                animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            )
            .value
      } else {
        0f
      }
  val color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)

  Column(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
    SkeletonLine(MaterialTheme.typography.bodyMedium, 200.dp, color)
    Box(
        Modifier.fillMaxWidth().height(SLIDER_HEIGHT).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
      Box(Modifier.fillMaxWidth().height(16.dp).background(color, CircleShape))
    }
    SkeletonLine(MaterialTheme.typography.bodyLarge, 240.dp, color)
    Row(
        Modifier.padding(start = 16.dp, top = 4.dp).height(STOPS_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      repeat(2) {
        Box(
            Modifier.size(width = 140.dp, height = FilterChipDefaults.Height)
                .background(color, FilterChipDefaults.shape),
        )
      }
    }
  }
}

/** As tall as a line of text in [style], whatever the font size is set to. */
@Composable
private fun SkeletonLine(style: TextStyle, width: Dp, color: Color) {
  Box(Modifier.padding(horizontal = 16.dp).width(width)) {
    Text("", style = style, maxLines = 1)
    Box(Modifier.matchParentSize().padding(vertical = 3.dp).background(color, CircleShape))
  }
}

@Composable
private fun NoTrack(recorder: RecorderResult?) {
  Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
    Text(stringResource(R.string.historyEmpty), style = MaterialTheme.typography.bodyMedium)
    // The phone's own history is all there is, which only needs explaining if it has nothing
    if (recorder == RecorderResult.Unavailable) {
      Text(
          stringResource(R.string.historyNoRecorder),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(top = 8.dp),
      )
    }
  }
}

/** Says why the Recorder's history is missing. */
@Composable
private fun RecorderNotice(recorder: RecorderResult?, onRetry: () -> Unit) {
  // Leaves the space for it while loading, as it's likely to be back for the next day too
  var last by remember { mutableStateOf<RecorderResult?>(null) }
  if (recorder != null) last = recorder
  val failure = last as? RecorderResult.Failure ?: return
  val isLoading = recorder == null
  val message =
      when (failure) {
        is RecorderResult.HttpError ->
            if (failure.code == 401 || failure.code == 403) {
              stringResource(R.string.historyRecorderUnauthorized)
            } else {
              stringResource(R.string.historyRecorderHttpError, failure.code)
            }
        RecorderResult.Unreachable -> stringResource(R.string.historyRecorderUnreachable)
        RecorderResult.NotARecorder -> stringResource(R.string.historyRecorderInvalid)
      }
  Row(
      Modifier.fillMaxWidth()
          .padding(start = 16.dp, end = 4.dp)
          .then(if (isLoading) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
    )
    TextButton(onClick = onRetry, enabled = !isLoading) {
      Text(stringResource(R.string.historyRetry))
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
private val SLIDER_HEIGHT = 48.dp
private val STOPS_HEIGHT = 48.dp
