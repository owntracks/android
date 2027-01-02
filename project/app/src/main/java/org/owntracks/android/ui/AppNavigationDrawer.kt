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
import kotlinx.coroutines.launch

/**
 * The app's navigation drawer around a Compose screen.
 *
 * @param current the destination this screen is, highlighted in the drawer
 * @param onNavigate called with the chosen destination, once the drawer has started closing
 * @param swipeToOpen whether swiping across the screen opens the drawer. An open drawer can always
 *   be swiped closed.
 */
@Composable
fun AppNavigationDrawer(
    drawerState: DrawerState,
    current: DrawerDestination?,
    onNavigate: (DrawerDestination) -> Unit,
    swipeToOpen: Boolean = true,
    content: @Composable () -> Unit,
) {
  val scope = rememberCoroutineScope()
  ModalNavigationDrawer(
      drawerState = drawerState,
      drawerContent = {
        AppDrawerSheet(
            current = current,
            onNavigate = { destination ->
              // Already closing for an earlier tap
              if (drawerState.targetValue == DrawerValue.Closed) return@AppDrawerSheet
              // The next screen only starts once the drawer is closed: if this screen were hidden
              // with the drawer part-closed, that's how it would look coming back to it.
              scope.launch {
                drawerState.close()
                onNavigate(destination)
              }
            },
        )
      },
      gesturesEnabled = swipeToOpen || drawerState.isOpen,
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
