package org.owntracks.android.ui.tours

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.model.messages.Tour
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

object ToursTestTags {
  const val LIST = "toursList"
  const val NEW = "toursNew"
  const val LABEL = "toursLabel"

  /** Each tour's row is tagged with this followed by its uuid. */
  const val ROW_PREFIX = "tourRow_"
}

/** What can be done with a tour, from its row. */
interface TourActions {
  fun onShare(tour: Tour)

  fun onOpen(tour: Tour)

  fun onCopyLink(tour: Tour)

  fun onDelete(tour: Tour)
}

/**
 * This device's tours, as the server last listed them, and making new ones.
 *
 * @param tours the tours, or null if the server hasn't listed them
 * @param waiting whether a request is waiting for the server's answer
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToursScreen(
    tours: List<Tour>?,
    waiting: Boolean,
    snackbarHostState: SnackbarHostState,
    onNavigate: (DrawerDestination) -> Unit,
    onRefresh: () -> Unit,
    onCreate: (label: String, from: Instant, to: Instant) -> Unit,
    actions: TourActions,
    modifier: Modifier = Modifier,
    now: () -> Instant = Instant::now,
) {
  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  var creating by rememberSaveable { mutableStateOf(false) }
  var deleting by remember { mutableStateOf<Tour?>(null) }

  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.TOURS,
      onNavigate = onNavigate,
  ) {
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
          TopAppBar(
              title = { Text(stringResource(R.string.title_activity_tours)) },
              navigationIcon = {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              },
              actions = {
                IconButton(onClick = onRefresh) {
                  Icon(
                      painterResource(R.drawable.ic_baseline_refresh_24),
                      contentDescription = stringResource(R.string.toursRefresh),
                  )
                }
              },
              colors = ownTracksTopAppBarColors(),
          )
        },
        floatingActionButton = {
          ExtendedFloatingActionButton(
              onClick = { creating = true },
              icon = {
                Icon(painterResource(R.drawable.ic_baseline_add_24), contentDescription = null)
              },
              text = { Text(stringResource(R.string.toursNew)) },
              modifier = Modifier.testTag(ToursTestTags.NEW),
          )
        },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(padding)) {
        if (waiting) {
          LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
          Spacer(Modifier.height(4.dp))
        }
        when {
          tours.isNullOrEmpty() ->
              Placeholder(
                  when {
                    tours != null -> R.string.toursEmpty
                    waiting -> R.string.toursAsking
                    else -> R.string.toursNotListed
                  },
              )
          else ->
              LazyColumn(Modifier.fillMaxSize().testTag(ToursTestTags.LIST)) {
                items(tours, key = { it.uuid ?: it.hashCode() }) { tour ->
                  TourRow(
                      tour = tour,
                      now = now(),
                      actions = actions,
                      onDelete = { deleting = tour },
                  )
                }
              }
        }
      }
    }
  }

  if (creating) {
    NewTourDialog(
        now = now(),
        onCreate = { label, from, to ->
          creating = false
          onCreate(label, from, to)
        },
        onDismiss = { creating = false },
    )
  }

  deleting?.let { tour ->
    AlertDialog(
        onDismissRequest = { deleting = null },
        title = { Text(stringResource(R.string.toursDeleteTitle)) },
        text = { Text(stringResource(R.string.toursDeleteMessage)) },
        confirmButton = {
          TextButton(
              onClick = {
                deleting = null
                actions.onDelete(tour)
              },
          ) {
            Text(stringResource(R.string.deleteWaypointConfirmationButtonLabel))
          }
        },
        dismissButton = {
          TextButton(onClick = { deleting = null }) {
            Text(stringResource(android.R.string.cancel))
          }
        },
    )
  }
}

@Composable
private fun Placeholder(text: Int) {
  Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.fillMaxSize().padding(32.dp),
  ) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    Text(
        stringResource(R.string.toursExplanation),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp),
    )
  }
}

private val dateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun Instant.formatted(): String = dateTimeFormatter.format(atZone(ZoneId.systemDefault()))

@Composable
private fun TourRow(tour: Tour, now: Instant, actions: TourActions, onDelete: () -> Unit) {
  var menuExpanded by remember { mutableStateOf(false) }
  val from = tour.fromInstant
  val to = tour.toInstant
  val label = tour.label.ifBlank { stringResource(R.string.toursUntitled) }

  ListItem(
      overlineContent = {
        Text(
            stringResource(
                when {
                  to != null && now >= to -> R.string.toursEnded
                  from != null && now < from -> R.string.toursUpcoming
                  else -> R.string.toursNow
                },
            ),
        )
      },
      headlineContent = { Text(label) },
      supportingContent = {
        Text(
            listOf(from?.formatted() ?: tour.from, to?.formatted() ?: tour.to).joinToString(" – "),
        )
      },
      trailingContent = {
        Row {
          if (tour.url != null) {
            IconButton(onClick = { actions.onShare(tour) }) {
              Icon(
                  painterResource(R.drawable.ic_baseline_share_24),
                  contentDescription = stringResource(R.string.shareContact),
              )
            }
          }
          Box {
            IconButton(onClick = { menuExpanded = true }) {
              Icon(
                  Icons.Filled.MoreVert,
                  contentDescription = stringResource(R.string.toursMoreOptions, label),
              )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
              if (tour.url != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.toursOpen)) },
                    onClick = {
                      menuExpanded = false
                      actions.onOpen(tour)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.toursCopyLink)) },
                    onClick = {
                      menuExpanded = false
                      actions.onCopyLink(tour)
                    },
                )
              }
              if (tour.uuid != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.deleteWaypointConfirmationButtonLabel)) },
                    onClick = {
                      menuExpanded = false
                      onDelete()
                    },
                )
              }
            }
          }
        }
      },
      modifier =
          Modifier.clickable(enabled = tour.url != null) { actions.onOpen(tour) }
              .testTag(ToursTestTags.ROW_PREFIX + tour.uuid),
  )
}

private enum class Picking {
  FROM_DATE,
  FROM_TIME,
  TO_DATE,
  TO_TIME,
}

/** Choosing a new tour's name, and when it starts and ends: from now, for an hour, at first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewTourDialog(
    now: Instant,
    onCreate: (label: String, from: Instant, to: Instant) -> Unit,
    onDismiss: () -> Unit,
) {
  val zone = ZoneId.systemDefault()
  var label by rememberSaveable { mutableStateOf("") }
  var from by rememberSaveable { mutableStateOf(now.truncatedTo(ChronoUnit.MINUTES)) }
  var to by rememberSaveable { mutableStateOf(from.plus(Duration.ofHours(1))) }
  var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
  val valid = to.isAfter(from)

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text(stringResource(R.string.toursNew)) },
      text = {
        Column {
          OutlinedTextField(
              value = label,
              onValueChange = { label = it },
              label = { Text(stringResource(R.string.contactCardName)) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag(ToursTestTags.LABEL),
          )
          TimeRow(
              title = R.string.toursStarts,
              instant = from,
              onPickDate = { picking = Picking.FROM_DATE },
              onPickTime = { picking = Picking.FROM_TIME },
          )
          TimeRow(
              title = R.string.toursEnds,
              instant = to,
              onPickDate = { picking = Picking.TO_DATE },
              onPickTime = { picking = Picking.TO_TIME },
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                    R.string.toursForAnHour to Duration.ofHours(1),
                    R.string.toursForADay to Duration.ofDays(1),
                    R.string.toursForAWeek to Duration.ofDays(7),
                )
                .forEach { (text, duration) ->
                  SuggestionChip(
                      onClick = { to = from.plus(duration) },
                      label = { Text(stringResource(text)) },
                  )
                }
          }
          if (!valid) {
            Text(
                stringResource(R.string.toursEndsBeforeStart),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { onCreate(label, from, to) }, enabled = valid) {
          Text(stringResource(R.string.toursCreate))
        }
      },
      dismissButton = {
        TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
      },
  )

  when (picking) {
    Picking.FROM_DATE ->
        PickDate(from, zone, onDismiss = { picking = null }) {
          from = it
          picking = null
        }
    Picking.TO_DATE ->
        PickDate(to, zone, onDismiss = { picking = null }) {
          to = it
          picking = null
        }
    Picking.FROM_TIME ->
        PickTime(from, zone, onDismiss = { picking = null }) {
          from = it
          picking = null
        }
    Picking.TO_TIME ->
        PickTime(to, zone, onDismiss = { picking = null }) {
          to = it
          picking = null
        }
    null -> {}
  }
}

@Composable
private fun TimeRow(title: Int, instant: Instant, onPickDate: () -> Unit, onPickTime: () -> Unit) {
  val local = instant.atZone(ZoneId.systemDefault())
  Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
  ) {
    Text(stringResource(title), modifier = Modifier.weight(1f))
    TextButton(onClick = onPickDate) {
      Text(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(local))
    }
    TextButton(onClick = onPickTime) {
      Text(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(local))
    }
  }
}

/** Choosing another day for [instant], keeping its time of day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDate(
    instant: Instant,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onPicked: (Instant) -> Unit,
) {
  val local = instant.atZone(zone)
  // The date picker works in UTC midnights
  val state =
      rememberDatePickerState(
          initialSelectedDateMillis =
              local.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
      )
  DatePickerDialog(
      onDismissRequest = onDismiss,
      confirmButton = {
        TextButton(
            onClick = {
              val millis = state.selectedDateMillis ?: return@TextButton onDismiss()
              val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
              onPicked(ZonedDateTime.of(date, local.toLocalTime(), zone).toInstant())
            },
        ) {
          Text(stringResource(android.R.string.ok))
        }
      },
      dismissButton = {
        TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
      },
  ) {
    DatePicker(state)
  }
}

/** Choosing another time of day for [instant], keeping its day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickTime(
    instant: Instant,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onPicked: (Instant) -> Unit,
) {
  val local = instant.atZone(zone)
  val state = rememberTimePickerState(initialHour = local.hour, initialMinute = local.minute)
  AlertDialog(
      onDismissRequest = onDismiss,
      text = { TimePicker(state) },
      confirmButton = {
        TextButton(
            onClick = {
              val date: LocalDate = local.toLocalDate()
              onPicked(
                  ZonedDateTime.of(date, LocalTime.of(state.hour, state.minute), zone).toInstant(),
              )
            },
        ) {
          Text(stringResource(android.R.string.ok))
        }
      },
      dismissButton = {
        TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
      },
  )
}
