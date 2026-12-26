package org.owntracks.android.ui.contacts

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.owntracks.android.ui.DrawerProvider
import org.owntracks.android.ui.map.MapActivity
import org.owntracks.android.ui.mixins.ServiceStarter
import org.owntracks.android.ui.theme.OwnTracksTheme

@AndroidEntryPoint
class ContactsActivity : AppCompatActivity(), ServiceStarter by ServiceStarter.Impl() {
  @Inject lateinit var drawerProvider: DrawerProvider

  private val viewModel: ContactsViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    startService(this)
    super.onCreate(savedInstanceState)
    setContent {
      OwnTracksTheme {
        val contacts by viewModel.contacts.collectAsStateWithLifecycle()
        ContactsScreen(
            contacts = contacts,
            onNavigate = drawerProvider::navigate,
            onContactClick = ::showOnMap,
            loadImage = viewModel::image,
            encodeFace = viewModel::encodeFace,
            onPublishCard = viewModel::publishCard,
        )
      }
    }
  }

  private fun showOnMap(contact: ContactRow) {
    startActivity(
        Intent(this, MapActivity::class.java)
            .putExtra(
                "_args",
                Bundle().apply { putString(MapActivity.BUNDLE_KEY_CONTACT_ID, contact.id) },
            ),
    )
  }
}
