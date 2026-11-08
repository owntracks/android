package org.owntracks.android.ui.map

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.time.Instant
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.location.LatLng
import org.owntracks.android.preferences.types.MonitoringMode
import org.owntracks.android.support.relativeTimeSpanString
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

object MapTestTags {
  const val MAP = "map"
  const val CONTACT_SHEET = "mapContactSheet"
  const val CONTACT_ROW = "mapContactRow"
  const val CONTACT_NAME = "mapContactName"
  const val CONTACT_LOCATION = "mapContactLocation"
  const val MY_LOCATION = "mapMyLocation"
  const val MAP_LAYERS = "mapLayers"
  const val SHOW_EVERYONE = "mapShowEveryone"
  const val MONITORING_MODE = "mapMonitoringMode"
  const val REPORT = "mapReport"
}

/** What's known about the contact the sheet shows, as it was when the sheet last looked. */
data class ContactSheetDetails(
    val id: String,
    val displayName: String,
    /** The regions it's in, or failing those, its address. */
    val location: String?,
    val locationTimestamp: Long,
    val latLng: LatLng?,
    val accuracy: Int,
    val altitude: Int,
    val battery: Int?,
    val velocity: Int,
    val trackerId: String,
    val face: String?,
)

/** Where this device is relative to the contact, if this device's location is known. */
data class ContactRelation(
    val distanceMetres: Float,
    val bearing: Float,
    /** The bearing relative to the way the device is facing. */
    val relativeBearing: Float,
)

data class MapUiState(
    val monitoringMode: MonitoringMode,
    /** Whether a location can be reported: there's one to report. */
    val canReport: Boolean,
    val myLocationStatus: MyLocationStatus,
    val mapLayerStyle: MapLayerStyle,
    val contact: ContactSheetDetails?,
    val contactRelation: ContactRelation?,
    val sheetHidden: Boolean,
)

/** What the map screen asks for, from the buttons and the contact sheet. */
interface MapActions {
  fun onReport()

  fun onMyLocation()

  /** Bring every contact, and this device, into view. */
  fun onShowEveryone()

  fun onMonitoringModeSelected(mode: MonitoringMode)

  fun onMapLayerStyleSelected(style: MapLayerStyle)

  /** The sheet was swiped away or backed out of, leaving the map free. */
  fun onSheetDismissed()

  /** Whether the sheet is expanded, which is when the device's facing is followed. */
  fun onSheetExpanded(expanded: Boolean)

  /** Centre the map on the contact, and follow it. */
  fun onFollowContact()

  fun onRequestLocation()

  fun onOpenInAnotherApp()

  fun onShareContact()

  /** Forget the contact, here and on the endpoint. */
  fun onClearContact()
}

/** The flavour's map layers, each with the icon and label of its option. */
data class MapLayerOption(
    val style: MapLayerStyle,
    @param:DrawableRes val icon: Int,
    @param:StringRes val label: Int,
)

/**
 * The map: the map itself, from [map], with its buttons, and the sheet for the contact chosen on
 * it.
 *
 * @param map the map, told how much of it is covered at its edges, so it can keep what it's showing
 *   clear of that
 * @param loadContactImage the chosen contact's picture
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    state: MapUiState,
    actions: MapActions,
    snackbarHostState: SnackbarHostState,
    onNavigate: (DrawerDestination) -> Unit,
    loadContactImage: suspend (ContactSheetDetails) -> ImageBitmap?,
    modifier: Modifier = Modifier,
    map: @Composable (viewportPadding: PaddingValues) -> Unit,
) {
  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  val sheetState =
      rememberStandardBottomSheetState(initialValue = SheetValue.Hidden, skipHiddenState = false)
  val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
  var choosingMode by rememberSaveable { mutableStateOf(false) }
  var choosingLayer by rememberSaveable { mutableStateOf(false) }

  // Swiped away, the contact's let go of, as when the map's tapped
  LaunchedEffect(sheetState) {
    var previous = sheetState.currentValue
    snapshotFlow { sheetState.currentValue }
        .collect { value ->
          if (value == SheetValue.Hidden && previous != SheetValue.Hidden)
              actions.onSheetDismissed()
          actions.onSheetExpanded(value == SheetValue.Expanded)
          previous = value
        }
  }
  // Back folds the sheet away a step at a time, then leaves the map
  BackHandler(enabled = !state.sheetHidden) {
    scope.launch {
      if (sheetState.currentValue == SheetValue.Expanded) sheetState.partialExpand()
      else actions.onSheetDismissed()
    }
  }

  val density = LocalDensity.current
  val layoutDirection = LocalLayoutDirection.current
  val navigationBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  val systemBars = WindowInsets.systemBars.asPaddingValues()
  var peekContentHeight by rememberSaveable { mutableIntStateOf(0) }
  var scaffoldHeight by rememberSaveable { mutableIntStateOf(0) }
  // How much of the screen's bottom the sheet covers
  val sheetVisibleHeight =
      if (state.sheetHidden && sheetState.currentValue == SheetValue.Hidden) 0
      else
          runCatching { scaffoldHeight - sheetState.requireOffset().toInt() }
              .getOrDefault(0)
              .coerceAtLeast(0)
  val peekHeightPx = peekContentHeight

  // The sheet shows when a contact's chosen, and goes when it's not. It can only fold open once
  // what shows folded has been measured: until then, folded and hidden are the same place.
  val peekMeasured = peekHeightPx > 0
  LaunchedEffect(state.sheetHidden, peekMeasured) {
    if (state.sheetHidden) sheetState.hide() else if (peekMeasured) sheetState.partialExpand()
  }

  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.MAP,
      onNavigate = onNavigate,
  ) {
    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        sheetPeekHeight = with(density) { peekHeightPx.toDp() },
        sheetDragHandle = null,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
          TopAppBar(
              title = {},
              navigationIcon = {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              },
              actions = {
                IconButton(
                    onClick = { choosingMode = true },
                    modifier = Modifier.testTag(MapTestTags.MONITORING_MODE),
                ) {
                  Icon(
                      painterResource(state.monitoringMode.icon),
                      contentDescription = stringResource(state.monitoringMode.label),
                  )
                }
                IconButton(
                    onClick = actions::onReport,
                    enabled = state.canReport,
                    modifier = Modifier.testTag(MapTestTags.REPORT),
                ) {
                  Icon(
                      painterResource(R.drawable.ic_baseline_publish_24),
                      contentDescription = stringResource(R.string.publish),
                  )
                }
              },
              colors = ownTracksTopAppBarColors(),
          )
        },
        sheetContent = {
          state.contact?.let { contact ->
            ContactSheet(
                contact = contact,
                relation = state.contactRelation,
                loadImage = loadContactImage,
                actions = actions,
                onExpand = { scope.launch { sheetState.expand() } },
                onPeekHeight = { peekContentHeight = it },
            )
          }
        },
        modifier = modifier.onSizeChanged { scaffoldHeight = it.height },
    ) { padding ->
      Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Box(Modifier.fillMaxSize().testTag(MapTestTags.MAP)) {
          map(
              PaddingValues(
                  start = systemBars.calculateStartPadding(layoutDirection),
                  end = systemBars.calculateEndPadding(layoutDirection),
                  bottom =
                      with(density) { sheetVisibleHeight.toDp() }
                          .coerceAtLeast(navigationBarBottom),
              ),
          )
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier.align(Alignment.TopEnd)
                    .padding(16.dp)
                    .padding(end = systemBars.calculateEndPadding(layoutDirection)),
        ) {
          SmallFloatingActionButton(
              onClick = { choosingLayer = true },
              containerColor = colorResource(R.color.fabMyLocationBackground),
              contentColor = colorResource(R.color.fabMyLocationForegroundInActiveTint),
              modifier = Modifier.testTag(MapTestTags.MAP_LAYERS),
          ) {
            Icon(
                painterResource(R.drawable.ic_baseline_layers_24),
                contentDescription = stringResource(R.string.mapLayerDialogTitle),
            )
          }
          SmallFloatingActionButton(
              onClick = actions::onShowEveryone,
              containerColor = colorResource(R.color.fabMyLocationBackground),
              contentColor = colorResource(R.color.fabMyLocationForegroundInActiveTint),
              modifier = Modifier.testTag(MapTestTags.SHOW_EVERYONE),
          ) {
            Icon(
                painterResource(R.drawable.ic_baseline_zoom_out_map_24),
                contentDescription = stringResource(R.string.fitAllButtonLabel),
            )
          }
        }
        FloatingActionButton(
            onClick = actions::onMyLocation,
            containerColor = colorResource(R.color.fabMyLocationBackground),
            contentColor =
                colorResource(
                    if (state.myLocationStatus == MyLocationStatus.FOLLOWING) {
                      R.color.fabMyLocationForegroundActiveTint
                    } else {
                      R.color.fabMyLocationForegroundInActiveTint
                    },
                ),
            modifier =
                Modifier.align(Alignment.BottomEnd)
                    // Above the sheet's peek, or the navigation bar if there's no sheet
                    .offset {
                      IntOffset(
                          0,
                          -sheetVisibleHeight
                              .coerceAtMost(peekHeightPx)
                              .coerceAtLeast(navigationBarBottom.roundToPx()),
                      )
                    }
                    .padding(16.dp)
                    .padding(end = systemBars.calculateEndPadding(layoutDirection))
                    .testTag(MapTestTags.MY_LOCATION),
        ) {
          Icon(
              painterResource(
                  when (state.myLocationStatus) {
                    MyLocationStatus.DISABLED -> R.drawable.ic_baseline_location_disabled_24
                    MyLocationStatus.AVAILABLE -> R.drawable.ic_baseline_location_searching_24
                    MyLocationStatus.FOLLOWING -> R.drawable.ic_baseline_my_location_24
                  },
              ),
              contentDescription = stringResource(R.string.currentLocationButtonLabel),
          )
        }
      }
    }
  }

  if (choosingMode) {
    MonitoringModeSheet(
        current = state.monitoringMode,
        onSelect = {
          choosingMode = false
          actions.onMonitoringModeSelected(it)
        },
        onDismiss = { choosingMode = false },
    )
  }
  if (choosingLayer) {
    MapLayerSheet(
        current = state.mapLayerStyle,
        onSelect = {
          choosingLayer = false
          actions.onMapLayerStyleSelected(it)
        },
        onDismiss = { choosingLayer = false },
    )
  }
}

/** The monitoring mode's icon in the top bar, and in the sheet to choose it. */
@get:DrawableRes
val MonitoringMode.icon: Int
  get() =
      when (this) {
        MonitoringMode.Quiet -> R.drawable.ic_baseline_stop_36
        MonitoringMode.Manual -> R.drawable.ic_baseline_pause_36
        MonitoringMode.Significant -> R.drawable.ic_baseline_play_arrow_36
        MonitoringMode.Move -> R.drawable.ic_step_forward_2
      }

@get:StringRes
val MonitoringMode.label: Int
  get() =
      when (this) {
        MonitoringMode.Quiet -> R.string.monitoring_quiet
        MonitoringMode.Manual -> R.string.monitoring_manual
        MonitoringMode.Significant -> R.string.monitoring_significant
        MonitoringMode.Move -> R.string.monitoring_move
      }

/** The monitoring mode's name where it's chosen. */
@get:StringRes
val MonitoringMode.optionTitle: Int
  get() =
      when (this) {
        MonitoringMode.Quiet -> R.string.monitoringModeDialogQuietTitle
        MonitoringMode.Manual -> R.string.monitoringModeDialogManualTitle
        MonitoringMode.Significant -> R.string.monitoringModeDialogSignificantTitle
        MonitoringMode.Move -> R.string.monitoringModeDialogMoveTitle
      }

@get:StringRes
private val MonitoringMode.optionDescription: Int
  get() =
      when (this) {
        MonitoringMode.Quiet -> R.string.monitoringModeDialogQuietDescription
        MonitoringMode.Manual -> R.string.monitoringModeDialogManualDescription
        MonitoringMode.Significant -> R.string.monitoringModeDialogSignificantDescription
        MonitoringMode.Move -> R.string.monitoringModeDialogMoveDescription
      }

/**
 * The chosen contact. Its first row, under the handle, is what shows when the sheet's folded:
 * tapped it unfolds the rest, held it centres the map on the contact.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ContactSheet(
    contact: ContactSheetDetails,
    relation: ContactRelation?,
    loadImage: suspend (ContactSheetDetails) -> ImageBitmap?,
    actions: MapActions,
    onExpand: () -> Unit,
    onPeekHeight: (Int) -> Unit,
) {
  val image by
      produceState<ImageBitmap?>(null, contact.id, contact.face, contact.trackerId) {
        value = loadImage(contact)
      }
  Column(
      Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .navigationBarsPadding()
          .testTag(MapTestTags.CONTACT_SHEET),
  ) {
    // What shows when the sheet's folded, clear of the navigation bar under it
    Column(Modifier.onSizeChanged { onPeekHeight(it.height) }) {
      BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
      Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier =
              Modifier.fillMaxWidth()
                  .combinedClickable(onClick = onExpand, onLongClick = actions::onFollowContact)
                  .padding(horizontal = 16.dp, vertical = 8.dp)
                  .testTag(MapTestTags.CONTACT_ROW),
      ) {
        Box(Modifier.size(48.dp)) {
          image?.let {
            Image(
                it,
                contentDescription = stringResource(R.string.contact_image),
                Modifier.size(48.dp),
            )
          }
        }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
          Text(
              contact.displayName,
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag(MapTestTags.CONTACT_NAME),
          )
          Text(
              contact.location ?: stringResource(R.string.na),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag(MapTestTags.CONTACT_LOCATION),
          )
        }
        if (contact.locationTimestamp > 0) {
          Text(
              relativeTimeSpanString(Instant.ofEpochSecond(contact.locationTimestamp)),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }

    val details = buildList {
      if (contact.latLng != null) {
        add(
            Detail(
                R.drawable.ic_baseline_my_location_24,
                R.string.contactDetailsAccuracy,
                stringResource(R.string.contactDetailsAccuracyValue, contact.accuracy),
            ),
        )
        add(
            Detail(
                R.drawable.ic_baseline_airplanemode_active_24,
                R.string.contactDetailsAltitude,
                stringResource(R.string.contactDetailsAltitudeValue, contact.altitude),
            ),
        )
        add(
            Detail(
                R.drawable.ic_baseline_battery_std_24,
                R.string.contactDetailsBattery,
                contact.battery?.let { stringResource(R.string.contactDetailsBatteryValue, it) }
                    ?: stringResource(R.string.na),
            ),
        )
        add(
            Detail(
                R.drawable.ic_baseline_speed_24,
                R.string.contactDetailsSpeed,
                stringResource(R.string.contactDetailsSpeedValue, contact.velocity),
            ),
        )
        relation?.let {
          val kilometres = it.distanceMetres > 1000f
          add(
              Detail(
                  R.drawable.ic_baseline_architecture_24,
                  R.string.contactDetailsDistance,
                  stringResource(
                      R.string.contactDetailsDistanceValue,
                      if (kilometres) it.distanceMetres / 1000 else it.distanceMetres,
                      stringResource(
                          if (kilometres) R.string.contactDetailsDistanceUnitKilometres
                          else R.string.contactDetailsDistanceUnitMeters,
                      ),
                  ),
              ),
          )
          add(
              Detail(
                  R.drawable.ic_baseline_arrow_upward_24,
                  R.string.contactDetailsBearing,
                  stringResource(R.string.contactDetailsBearingValue, it.bearing),
                  iconRotation = it.relativeBearing,
              ),
          )
        }
      }
      add(
          Detail(
              R.drawable.ic_outline_label_24,
              R.string.contactDetailsTrackerId,
              contact.trackerId,
          ),
      )
      add(Detail(R.drawable.ic_baseline_perm_identity_24, R.string.contactDetailsTopic, contact.id))
      contact.latLng?.let {
        add(
            Detail(
                R.drawable.outline_location_on_24,
                R.string.contactDetailsCoordinates,
                it.toDisplayString(),
            ),
        )
      }
    }
    FlowRow(maxItemsInEachRow = 2, modifier = Modifier.padding(horizontal = 8.dp)) {
      details.forEach { DetailItem(it, Modifier.weight(1f)) }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
      OutlinedButton(onClick = actions::onRequestLocation) {
        Text(stringResource(R.string.menuContactRequestLocation))
      }
      if (contact.latLng != null) {
        OutlinedButton(onClick = actions::onOpenInAnotherApp) {
          Text(stringResource(R.string.openInAnotherApp))
        }
        OutlinedButton(onClick = actions::onShareContact) {
          Icon(
              painterResource(R.drawable.ic_baseline_share_24),
              contentDescription = null,
              modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(stringResource(R.string.shareContact))
        }
      }
      TextButton(onClick = actions::onClearContact) { Text(stringResource(R.string.menuClear)) }
    }
  }
}

private data class Detail(
    @param:DrawableRes val icon: Int,
    @param:StringRes val title: Int,
    val value: String,
    val iconRotation: Float = 0f,
)

@Composable
private fun DetailItem(detail: Detail, modifier: Modifier = Modifier) {
  Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.padding(8.dp)) {
    Icon(
        painterResource(detail.icon),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(24.dp).rotate(detail.iconRotation),
    )
    Column(Modifier.padding(start = 16.dp)) {
      Text(
          detail.value,
          style = MaterialTheme.typography.bodyLarge,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
      )
      Text(
          stringResource(detail.title),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/** Choosing how the app tracks the device's location. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonitoringModeSheet(
    current: MonitoringMode,
    onSelect: (MonitoringMode) -> Unit,
    onDismiss: () -> Unit,
) {
  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(Modifier.selectableGroup().padding(bottom = 16.dp)) {
      Text(
          stringResource(R.string.monitoringModeDialogTitle),
          style = MaterialTheme.typography.titleLarge,
          modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
      )
      listOf(
              MonitoringMode.Significant,
              MonitoringMode.Move,
              MonitoringMode.Manual,
              MonitoringMode.Quiet,
          )
          .forEach { mode ->
            OptionRow(
                icon = mode.icon,
                title = stringResource(mode.optionTitle),
                description = stringResource(mode.optionDescription),
                selected = mode == current,
                onClick = { onSelect(mode) },
            )
          }
    }
  }
}

/** Choosing what the map is drawn from, and how. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MapLayerSheet(
    current: MapLayerStyle,
    onSelect: (MapLayerStyle) -> Unit,
    onDismiss: () -> Unit,
) {
  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(Modifier.padding(bottom = 16.dp)) {
      Text(
          stringResource(R.string.mapLayerDialogTitle),
          style = MaterialTheme.typography.titleLarge,
          modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
      )
      FlowRow(
          maxItemsInEachRow = 3,
          modifier = Modifier.selectableGroup().padding(horizontal = 16.dp),
      ) {
        mapLayerOptions.forEach { option ->
          val selected = option.style == current
          Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              modifier =
                  Modifier.weight(1f)
                      .clip(MaterialTheme.shapes.medium)
                      .selectable(selected = selected, onClick = { onSelect(option.style) })
                      .padding(8.dp),
          ) {
            OptionIcon(option.icon, selected)
            Text(
                stringResource(option.label),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                modifier = Modifier.padding(top = 8.dp),
            )
          }
        }
        // Keep the last row's options the width of the others
        repeat((3 - mapLayerOptions.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

@Composable
private fun OptionRow(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
  Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier =
          Modifier.fillMaxWidth()
              .selectable(selected = selected, onClick = onClick)
              .padding(horizontal = 24.dp, vertical = 12.dp),
  ) {
    OptionIcon(icon, selected)
    Column(Modifier.padding(start = 16.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      Text(
          description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/** An option's icon, in a circle filled in when it's the chosen one. */
@Composable
private fun OptionIcon(@DrawableRes icon: Int, selected: Boolean) {
  Box(
      contentAlignment = Alignment.Center,
      modifier =
          Modifier.size(56.dp)
              .clip(CircleShape)
              .background(
                  if (selected) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.surfaceContainerHighest,
              ),
  ) {
    Icon(
        painterResource(icon),
        contentDescription = null,
        tint =
            if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(28.dp),
    )
  }
}
