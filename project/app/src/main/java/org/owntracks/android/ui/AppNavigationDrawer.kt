package org.owntracks.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch

/**
 * The app's navigation drawer around a Compose screen.
 *
 * @param current the destination this screen is, highlighted in the drawer
 * @param onNavigate called with the chosen destination, once the drawer has started closing
 */
@Composable
fun AppNavigationDrawer(
    drawerState: DrawerState,
    current: DrawerDestination?,
    onNavigate: (DrawerDestination) -> Unit,
    content: @Composable () -> Unit,
) {
  val scope = rememberCoroutineScope()
  // Navigating starts the next screen as the drawer animates closed. Once this one is hidden its
  // animation stops, and would only finish, in view, when we come back to it, so it's closed at
  // once instead.
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
    scope.launch { drawerState.snapTo(DrawerValue.Closed) }
  }
  ModalNavigationDrawer(
      drawerState = drawerState,
      drawerContent = {
        AppDrawerSheet(
            current = current,
            onNavigate = {
              scope.launch { drawerState.close() }
              onNavigate(it)
            },
        )
      },
      content = content,
  )
}

/**
 * The drawer's sheet and items, shared by [AppNavigationDrawer] and, through [DrawerProvider], the
 * View screens, which host it in a `DrawerLayout`.
 */
@Composable
fun AppDrawerSheet(
    current: DrawerDestination?,
    onNavigate: (DrawerDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
  ModalDrawerSheet(modifier = modifier.width(DRAWER_WIDTH)) {
    Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
      DrawerDestination.entries.forEachIndexed { index, destination ->
        if (index > 0 && destination.secondary && !DrawerDestination.entries[index - 1].secondary) {
          HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        }
        NavigationDrawerItem(
            label = { Text(stringResource(destination.title)) },
            icon = { Icon(painterResource(destination.icon), contentDescription = null) },
            selected = destination == current,
            onClick = { onNavigate(destination) },
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
      }
    }
  }
}

/** Roughly the width of the Material Components NavigationView the drawer replaced. */
private val DRAWER_WIDTH = 300.dp
