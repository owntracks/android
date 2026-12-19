package org.owntracks.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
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
 * The app's navigation drawer for Compose screens: the same items as the View drawer, which
 * [DrawerProvider] attaches to the XML screens.
 *
 * @param current the destination this screen is, highlighted in the drawer
 * @param onNavigate called with the chosen destination, once the drawer has started closing
 */
@Composable
fun AppNavigationDrawer(
    drawerState: DrawerState,
    current: DrawerDestination,
    onNavigate: (DrawerDestination) -> Unit,
    content: @Composable () -> Unit,
) {
  val scope = rememberCoroutineScope()
  ModalNavigationDrawer(
      drawerState = drawerState,
      drawerContent = {
        ModalDrawerSheet(modifier = Modifier.width(DRAWER_WIDTH)) {
          Column(
              modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
          ) {
            DrawerDestination.entries.forEachIndexed { index, destination ->
              if (
                  index > 0 &&
                      destination.secondary &&
                      !DrawerDestination.entries[index - 1].secondary
              ) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
              }
              NavigationDrawerItem(
                  label = { Text(stringResource(destination.title)) },
                  icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                  selected = destination == current,
                  onClick = {
                    scope.launch { drawerState.close() }
                    onNavigate(destination)
                  },
                  modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
              )
            }
          }
        }
      },
      content = content,
  )
}

/** Roughly the width of the Material Components NavigationView the XML screens use. */
private val DRAWER_WIDTH = 300.dp
