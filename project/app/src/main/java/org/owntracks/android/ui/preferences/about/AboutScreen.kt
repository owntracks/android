package org.owntracks.android.ui.preferences.about

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.owntracks.android.R
import org.owntracks.android.ui.AppNavigationDrawer
import org.owntracks.android.ui.DrawerDestination
import org.owntracks.android.ui.theme.OwnTracksTheme
import org.owntracks.android.ui.theme.ownTracksTopAppBarColors

/** What the About screen says about this build. */
data class AboutInfo(
    val versionName: String?,
    val versionCode: Long?,
    val flavor: String,
    val commit: String,
    val translationCount: Int,
)

/** A library the app is built with, and who to thank for it. */
data class Library(val name: String, val author: String, val url: String)

/** The libraries credited on the About screen. */
val LIBRARIES =
    listOf(
        Library("Conscrypt", "Google", "https://github.com/google/conscrypt"),
        Library("OSMDroid", "OSM Map Provider", "https://github.com/osmdroid/osmdroid"),
        Library("Dagger Hilt", "Google", "https://dagger.dev/hilt/"),
        Library(
            "Paho MQTTv3.1 Java Client",
            "Eclipse Foundation",
            "https://github.com/eclipse/paho.mqtt.java",
        ),
        Library("Okhttp3", "Square", "https://github.com/square/okhttp"),
        Library("Tape", "Square", "https://square.github.io/tape/"),
        Library("Timber", "Jake Wharton", "https://github.com/JakeWharton/timber"),
        Library(
            "HTTP Components Core 5",
            "Apache",
            "https://hc.apache.org/httpcomponents-core-5.1.x/",
        ),
        Library("MaterialDrawer", "Mikepenz", "https://github.com/mikepenz/MaterialDrawer"),
        Library("Materialize", "Mikepenz", "https://github.com/mikepenz/Materialize"),
        Library("OpenCage Geocoder", "Reverse Geocoding API", "https://opencagedata.com/credits"),
    )

/** Test tags for the About screen. */
object AboutTestTags {
  const val LIST = "aboutList"
  const val VERSION = "aboutVersion"
  const val COMMIT = "aboutCommit"
}

/** The About screen: what this build is, where to find out more, and who to thank. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    info: AboutInfo,
    onNavigate: (DrawerDestination) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val drawerState = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  AppNavigationDrawer(
      drawerState = drawerState,
      current = DrawerDestination.ABOUT,
      onNavigate = onNavigate,
  ) {
    Scaffold(
        modifier = modifier,
        topBar = {
          TopAppBar(
              title = { Text(stringResource(R.string.title_activity_about)) },
              navigationIcon = {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                  Icon(
                      Icons.Filled.Menu,
                      contentDescription = stringResource(R.string.navigation_drawer_open),
                  )
                }
              },
              colors = ownTracksTopAppBarColors(),
          )
        },
    ) { padding ->
      LazyColumn(
          contentPadding =
              PaddingValues(
                  start = 16.dp,
                  end = 16.dp,
                  top = padding.calculateTopPadding(),
                  bottom = padding.calculateBottomPadding() + 16.dp,
              ),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.testTag(AboutTestTags.LIST),
      ) {
        item { Header(info, onCopyCommit) }
        group(
            listOf(
                Link(
                    R.drawable.ic_baseline_refresh_24,
                    R.string.preferencesChangelog,
                    R.string.changelogUrl,
                ),
                Link(
                    R.drawable.ic_baseline_insert_drive_file_24,
                    R.string.preferencesDocumentation,
                    R.string.documentationUrl,
                    summary = { stringResource(R.string.documentationUrl) },
                ),
                Link(
                    R.drawable.ic_baseline_code_24,
                    R.string.preferencesRepository,
                    R.string.repoUrl,
                    summary = { stringResource(R.string.aboutSourceCodeSummary) },
                ),
                Link(
                    R.drawable.ic_baseline_domain_verification_24,
                    R.string.aboutLicense,
                    R.string.licenseUrl,
                    summary = { "Eclipse Public License 1.0 (EPL 1.0)" },
                ),
                Link(
                    R.drawable.ic_baseline_translate_24,
                    R.string.aboutTranslations,
                    R.string.translationContributionUrl,
                    summary = {
                      pluralStringResource(
                          R.plurals.aboutTranslationsSummary,
                          info.translationCount,
                          info.translationCount,
                      )
                    },
                ),
            ),
            onOpenUrl,
        )
        sectionTitle(R.string.aboutFeedbackCategoryTitle)
        group(
            listOf(
                Link(
                    R.drawable.ic_baseline_bug_report_24,
                    R.string.aboutIssuesTitle,
                    R.string.issueUrl,
                    summary = { stringResource(R.string.aboutIssuesSummary) },
                ),
                Link(
                    R.drawable.mastodon_24,
                    R.string.preferencesMastodon,
                    R.string.mastodonUrl,
                    summary = { stringResource(R.string.mastodonUrl) },
                ),
            ),
            onOpenUrl,
        )
        sectionTitle(R.string.preferencesLicenses, R.string.preferencesLicensesSummary)
        item {
          Card(Modifier.fillMaxWidth()) {
            LIBRARIES.forEachIndexed { index, library ->
              if (index > 0) HorizontalDivider()
              ListItem(
                  headlineContent = { Text(library.name) },
                  supportingContent = { Text(library.author) },
                  colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                  modifier = Modifier.clickable { onOpenUrl(library.url) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun Header(info: AboutInfo, onCopyCommit: () -> Unit) {
  Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
  ) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
      Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_owntracks_80),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(64.dp),
        )
      }
    }
    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
    Text(
        listOfNotNull(
                info.versionName?.let { "${stringResource(R.string.version)} $it" }
                    ?: stringResource(R.string.na),
                info.versionCode?.let { "($it)" },
            )
            .joinToString(" ") + " · ${info.flavor}",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag(AboutTestTags.VERSION),
    )
    Spacer(Modifier.height(8.dp))
    AssistChip(
        onClick = onCopyCommit,
        label = { Text("${stringResource(R.string.aboutCommit)} ${info.commit}") },
        leadingIcon = {
          Icon(
              painterResource(R.drawable.ic_outline_label_24),
              contentDescription = null,
              modifier = Modifier.size(18.dp),
          )
        },
        modifier = Modifier.testTag(AboutTestTags.COMMIT),
    )
  }
}

private class Link(
    @DrawableRes val icon: Int,
    @StringRes val title: Int,
    @StringRes val url: Int,
    val summary: (@Composable () -> String)? = null,
)

private fun LazyListScope.sectionTitle(title: Int, summary: Int? = null) {
  item {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
      Text(
          stringResource(title),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
      )
      summary?.let {
        Text(
            stringResource(it),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

private fun LazyListScope.group(links: List<Link>, onOpenUrl: (String) -> Unit) {
  item {
    Card(Modifier.fillMaxWidth()) {
      links.forEachIndexed { index, link ->
        if (index > 0) HorizontalDivider()
        val url = stringResource(link.url)
        ListItem(
            headlineContent = { Text(stringResource(link.title)) },
            supportingContent = link.summary?.let { summary -> { Text(summary()) } },
            leadingContent = { Icon(painterResource(link.icon), contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { onOpenUrl(url) },
        )
      }
    }
  }
}

@Preview
@Composable
private fun AboutScreenPreview() {
  OwnTracksTheme {
    AboutScreen(
        info = AboutInfo("2.5.4", 420504000, "Google Play", "1a15654b", 31),
        onNavigate = {},
        onOpenUrl = {},
        onCopyCommit = {},
    )
  }
}
