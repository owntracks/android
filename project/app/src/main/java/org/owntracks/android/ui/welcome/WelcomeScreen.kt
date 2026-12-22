package org.owntracks.android.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.ui.theme.OwnTracksTheme

/**
 * Test tags for the welcome screen's buttons whose text isn't unique: "Done" is also a heading, and
 * both permission pages say "Request Permission" (the pager composes a page ahead).
 */
object WelcomeTestTags {
  const val NEXT = "welcomeNext"
  const val DONE = "welcomeDone"
  const val LOCATION_PERMISSION_REQUEST = "welcomeLocationPermissionRequest"
  const val NOTIFICATION_PERMISSION_REQUEST = "welcomeNotificationPermissionRequest"
}

/**
 * What the welcome screen's buttons do. The ones that open something outside the app return false
 * when nothing could be opened, for the screen to say so.
 */
data class WelcomeActions(
    val onNext: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onLearnMore: () -> Boolean = { true },
    val onRequestLocationPermission: () -> Unit = {},
    val onRequestBackgroundLocationPermission: () -> Unit = {},
    val onRequestNotificationPermission: () -> Unit = {},
    val onFixPlayServices: () -> Boolean = { true },
    val onOpenPreferences: () -> Unit = {},
)

private val headingStyle = TextStyle(fontSize = 24.sp, textAlign = TextAlign.Center)
private val bodyStyle =
    TextStyle(fontSize = 16.sp, lineHeight = 19.2.sp, textAlign = TextAlign.Center)

/** The first-run setup flow: a page per step, moved through with Next and finished with Done. */
@Composable
fun WelcomeScreen(uiState: WelcomeUiState, actions: WelcomeActions, modifier: Modifier = Modifier) {
  val pagerState = rememberPagerState(initialPage = uiState.currentPageIndex) { uiState.pages.size }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  val showMessage: (Int) -> Unit = { message ->
    scope.launch { snackbarHostState.showSnackbar(context.getString(message)) }
  }

  LaunchedEffect(uiState.currentPageIndex) {
    pagerState.animateScrollToPage(uiState.currentPageIndex)
  }
  // On the first page, back leaves the flow as usual.
  BackHandler(enabled = uiState.currentPageIndex > 0, onBack = actions.onBack)

  Scaffold(
      modifier = modifier,
      containerColor = colorResource(R.color.tk_paper),
      contentColor = colorResource(R.color.tk_ink),
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    Column(Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 24.dp)) {
      // Pages change with Next and back, which check that the user can move on, not by swiping.
      HorizontalPager(
          state = pagerState,
          userScrollEnabled = false,
          modifier = Modifier.weight(1f).padding(bottom = 8.dp),
      ) { index ->
        WelcomePageContent(uiState.pages[index], uiState, actions, showMessage)
      }
      Box(Modifier.fillMaxWidth().height(48.dp)) {
        when {
          uiState.currentPage == WelcomePage.FINISH ->
              WelcomeButton(R.string.done_heading, actions.onDone, WelcomeTestTags.DONE)
          uiState.canProceed -> WelcomeButton(R.string.next, actions.onNext, WelcomeTestTags.NEXT)
        }
      }
      PageIndicator(pageCount = uiState.pages.size, currentPage = uiState.currentPageIndex)
    }
  }
}

@Composable
private fun WelcomeButton(@StringRes label: Int, onClick: () -> Unit, testTag: String) {
  Button(
      onClick = onClick,
      modifier = Modifier.fillMaxWidth().testTag(testTag),
      colors =
          ButtonDefaults.buttonColors(
              containerColor = colorResource(R.color.tk_overprint),
              contentColor = colorResource(R.color.tk_on_overprint),
          ),
  ) {
    Text(stringResource(label))
  }
}

@Composable
private fun PageIndicator(pageCount: Int, currentPage: Int) {
  Row(
      modifier = Modifier.fillMaxWidth().height(48.dp),
      horizontalArrangement = Arrangement.Center,
      verticalAlignment = Alignment.CenterVertically,
  ) {
    repeat(pageCount) { page ->
      Box(
          Modifier.padding(horizontal = 5.dp)
              .size(12.dp)
              .alpha(if (page == currentPage) 1f else 0.5f)
              .background(colorResource(R.color.tk_overprint), CircleShape),
      )
    }
  }
}

@Composable
private fun WelcomePageContent(
    page: WelcomePage,
    uiState: WelcomeUiState,
    actions: WelcomeActions,
    showMessage: (Int) -> Unit,
) {
  when (page) {
    WelcomePage.INTRO ->
        WelcomePageLayout(
            image = R.drawable.ic_owntracks_80,
            imageDescription = R.string.icon_description_owntracks,
            heading = R.string.welcome_heading,
        ) {
          BodyText(R.string.welcome_description)
        }
    WelcomePage.CONNECTION_SETUP ->
        WelcomePageLayout(
            image = R.drawable.ic_baseline_miscellaneous_services_24,
            imageDescription = R.string.welcome_connection_setup_title,
            heading = R.string.welcome_connection_setup_title,
            action = {
              WelcomeOutlinedButton(R.string.welcome_connection_setup_learn_more_button_label) {
                if (!actions.onLearnMore()) showMessage(R.string.noBrowserInstalled)
              }
            },
        ) {
          BodyText(R.string.welcome_connection_setup_description)
        }
    WelcomePage.LOCATION_PERMISSION ->
        WelcomePageLayout(
            image = R.drawable.ic_baseline_not_listed_location_24,
            imageDescription = R.string.welcome_location_permission_title,
            heading = R.string.welcome_location_permission_title,
            action =
                when (uiState.locationAccess) {
                  LocationAccess.NONE -> {
                    {
                      WelcomeOutlinedButton(
                          R.string.welcome_location_permission_request,
                          WelcomeTestTags.LOCATION_PERMISSION_REQUEST,
                          actions.onRequestLocationPermission,
                      )
                    }
                  }
                  LocationAccess.FOREGROUND_ONLY -> {
                    {
                      WelcomeOutlinedButton(
                          R.string.welcome_background_location_permission_request,
                          onClick = actions.onRequestBackgroundLocationPermission,
                      )
                    }
                  }
                  LocationAccess.FOREGROUND_AND_BACKGROUND -> null
                },
        ) {
          BodyText(R.string.welcome_location_permission_description)
          if (uiState.locationAccess == LocationAccess.FOREGROUND_AND_BACKGROUND) {
            BodyText(R.string.welcome_location_permission_granted)
          }
        }
    WelcomePage.NOTIFICATION_PERMISSION ->
        WelcomePageLayout(
            image = R.drawable.ic_baseline_notifications_48,
            imageDescription = R.string.welcome_notification_permission_title,
            heading = R.string.welcome_notification_permission_title,
            action =
                if (uiState.notificationPermissionGranted) {
                  null
                } else {
                  {
                    WelcomeOutlinedButton(
                        R.string.welcome_notification_permission_request,
                        WelcomeTestTags.NOTIFICATION_PERMISSION_REQUEST,
                        actions.onRequestNotificationPermission,
                    )
                  }
                },
        ) {
          BodyText(R.string.welcome_notification_permission_description)
          if (uiState.notificationPermissionGranted) {
            BodyText(R.string.welcome_notification_permission_granted)
          }
        }
    WelcomePage.PLAY_SERVICES ->
        WelcomePageLayout(
            image = R.drawable.ic_baseline_assignment_late_48,
            imageDescription = R.string.icon_description_warning,
            heading = R.string.welcome_play_heading,
            action =
                if (uiState.playServices.fixAvailable) {
                  {
                    WelcomeOutlinedButton(R.string.welcomeFixIssue) {
                      if (!actions.onFixPlayServices()) {
                        showMessage(R.string.play_services_not_available)
                      }
                    }
                  }
                } else {
                  null
                },
        ) {
          BodyText(R.string.welcome_play_description)
          uiState.playServices.message?.let { BodyText(it) }
        }
    WelcomePage.FINISH ->
        WelcomePageLayout(
            image = R.drawable.ic_baseline_done_all_48,
            imageDescription = R.string.icon_description_done,
            heading = R.string.done_heading,
            action = {
              WelcomeOutlinedButton(
                  R.string.welcome_finish_open_preferences_button_label,
                  onClick = actions.onOpenPreferences,
              )
            },
        ) {
          BodyText(R.string.enjoy_description)
        }
  }
}

/** A page: an image and heading, then text that scrolls if it must, then an optional button. */
@Composable
private fun WelcomePageLayout(
    @DrawableRes image: Int,
    @StringRes imageDescription: Int,
    @StringRes heading: Int,
    action: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
  Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
    Image(
        painterResource(image),
        contentDescription = stringResource(imageDescription),
        modifier = Modifier.padding(vertical = 16.dp),
    )
    Text(
        stringResource(heading),
        style = headingStyle,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).semantics { heading() },
    )
    Column(
        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = body,
    )
    if (action != null) {
      Box(Modifier.padding(top = 8.dp)) { action() }
    }
  }
}

@Composable
private fun BodyText(@StringRes text: Int) {
  Text(stringResource(text), style = bodyStyle, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun WelcomeOutlinedButton(
    @StringRes label: Int,
    testTag: String? = null,
    onClick: () -> Unit,
) {
  OutlinedButton(
      onClick = onClick,
      modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
      border = BorderStroke(1.dp, colorResource(R.color.tk_line_strong)),
      colors = ButtonDefaults.outlinedButtonColors(contentColor = colorResource(R.color.tk_ink)),
  ) {
    Text(stringResource(label))
  }
}

private val previewPages = welcomePages(sdkInt = 33, playServicesAvailable = false)

@Preview(name = "Intro")
@Composable
private fun WelcomeIntroPreview() {
  OwnTracksTheme { WelcomeScreen(WelcomeUiState(pages = previewPages), WelcomeActions()) }
}

@Preview(name = "Location, foreground only")
@Composable
private fun WelcomeLocationPreview() {
  OwnTracksTheme {
    WelcomeScreen(
        WelcomeUiState(
            pages = previewPages,
            currentPageIndex = previewPages.indexOf(WelcomePage.LOCATION_PERMISSION),
            locationAccess = LocationAccess.FOREGROUND_ONLY,
        ),
        WelcomeActions(),
    )
  }
}

@Preview(name = "Play Services needs an update")
@Composable
private fun WelcomePlayServicesPreview() {
  OwnTracksTheme {
    WelcomeScreen(
        WelcomeUiState(
            pages = previewPages,
            currentPageIndex = previewPages.indexOf(WelcomePage.PLAY_SERVICES),
            playServices =
                PlayServicesStatus(
                    available = false,
                    fixAvailable = true,
                    message = R.string.play_services_update_required,
                ),
            canProceed = false,
        ),
        WelcomeActions(),
    )
  }
}

@Preview(name = "Finish")
@Composable
private fun WelcomeFinishPreview() {
  OwnTracksTheme {
    WelcomeScreen(
        WelcomeUiState(
            pages = previewPages,
            currentPageIndex = previewPages.indexOf(WelcomePage.FINISH),
            canProceed = false,
        ),
        WelcomeActions(),
    )
  }
}
