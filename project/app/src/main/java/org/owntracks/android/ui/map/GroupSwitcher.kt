package org.owntracks.android.ui.map

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.owntracks.android.R
import org.owntracks.android.net.trailkeep.TrailkeepApi
import org.owntracks.android.net.trailkeep.TrailkeepGroup
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode

/**
 * The "Family ▾" pill at the top of the map (Life360's circle switcher): pick which
 * group's people show on the map and list, start a group, leave one. Hidden when the app is not
 * connected to a Trailkeep server (e.g. a stock OwnTracks recorder), so the app stays compatible.
 */
class GroupSwitcher(
    private val activity: AppCompatActivity,
    private val preferences: Preferences,
    private val button: TextView,
    private val inviteButton: View,
    private val onScan: () -> Unit,
    private val onSelection: (Set<String>?) -> Unit,
) {
  private val client = OkHttpClient()
  private val store = activity.getSharedPreferences("trailkeep_ui", Context.MODE_PRIVATE)
  private var groups: List<TrailkeepGroup> = emptyList()
  private var selectedId: Long? = store.getLong(KEY_GROUP, NONE).takeIf { it != NONE }

  val selectedGroupId: Long?
    get() = selectedId

  init {
    button.setOnClickListener { showMenu() }
  }

  private fun api(): TrailkeepApi? =
      if (preferences.mode == ConnectionMode.HTTP && preferences.url.isNotBlank()) {
        TrailkeepApi(client, preferences.url, preferences.username, preferences.password)
      } else {
        null
      }

  /** Reload groups from the server; hides the Trailkeep extras when the server isn't Trailkeep. */
  fun refresh() {
    val api = api() ?: return setTrailkeep(false)
    activity.lifecycleScope.launch {
      val result = withContext(Dispatchers.IO) { runCatching { api.myGroups() } }
      result
          .onSuccess {
            groups = it
            if (selectedId != null && groups.none { g -> g.id == selectedId }) select(null)
            setTrailkeep(true)
            apply()
          }
          .onFailure { setTrailkeep(false) } // a plain recorder has no /api/groups
    }
  }

  private fun setTrailkeep(enabled: Boolean) {
    inviteButton.visibility = if (enabled) View.VISIBLE else View.GONE
    button.visibility = if (enabled) View.VISIBLE else View.GONE
    if (!enabled) onSelection(null)
  }

  private fun select(id: Long?) {
    selectedId = id
    store.edit { putLong(KEY_GROUP, id ?: NONE) }
    apply()
  }

  private fun apply() {
    val group = groups.firstOrNull { it.id == selectedId }
    button.text = group?.name ?: activity.getString(R.string.group_all)
    button.contentDescription = activity.getString(R.string.group_switch_hint, button.text)
    onSelection(group?.members?.map { it.username }?.toSet())
  }

  private fun showMenu() {
    val popup = PopupMenu(activity, button)
    popup.menu.add(0, MENU_EVERYONE, 0, R.string.group_all)
    groups.forEachIndexed { i, g ->
      popup.menu.add(0, MENU_GROUP_BASE + i, i + 1, activity.resources.getQuantityString(R.plurals.group_with_count, g.members.size, g.name, g.members.size))
    }
    popup.menu.add(1, MENU_NEW, 100, R.string.group_new)
    popup.menu.add(1, MENU_SCAN, 102, R.string.qr_scan)
    groups.firstOrNull { it.id == selectedId }?.let {
      popup.menu.add(1, MENU_LEAVE, 101, activity.getString(R.string.group_leave, it.name))
    }
    popup.setOnMenuItemClickListener { item ->
      when (item.itemId) {
        MENU_EVERYONE -> select(null)
        MENU_NEW -> askNewGroup()
        MENU_LEAVE -> confirmLeave()
        MENU_SCAN -> onScan()
        else -> groups.getOrNull(item.itemId - MENU_GROUP_BASE)?.let { select(it.id) }
      }
      true
    }
    popup.show()
  }

  /** Invite into the selected group; on "Everyone" with several groups, ask which one first. */
  fun invite() {
    val chosen = selectedId
    if (chosen != null || groups.size <= 1) {
      InviteDialog.show(activity, preferences, chosen ?: groups.firstOrNull()?.id)
      return
    }
    MaterialAlertDialogBuilder(activity)
        .setTitle(R.string.invite_which_group)
        .setItems(groups.map { it.name }.toTypedArray()) { _, i ->
          InviteDialog.show(activity, preferences, groups[i].id)
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
  }

  private fun askNewGroup() {
    val pad = (20 * activity.resources.displayMetrics.density).toInt()
    val input = EditText(activity).apply { setHint(R.string.group_name_hint) }
    val box = FrameLayout(activity).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
    MaterialAlertDialogBuilder(activity)
        .setTitle(R.string.group_new_title)
        .setView(box)
        .setPositiveButton(R.string.group_create) { _, _ ->
          val name = input.text.toString().trim()
          activity.lifecycleScope.launch {
            val created = serverCall { api -> api.createGroup(name) to api.myGroups() } ?: return@launch
            groups = created.second
            select(created.first)
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.group_created, name))
                .setMessage(R.string.group_created_next)
                .setPositiveButton(R.string.invite) { _, _ -> InviteDialog.show(activity, preferences, created.first) }
                .setNegativeButton(R.string.invite_done, null)
                .show()
          }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
  }

  private fun confirmLeave() {
    val group = groups.firstOrNull { it.id == selectedId } ?: return
    MaterialAlertDialogBuilder(activity)
        .setTitle(activity.getString(R.string.group_leave_title, group.name))
        .setMessage(R.string.group_leave_body)
        .setPositiveButton(R.string.group_leave_confirm) { _, _ ->
          activity.lifecycleScope.launch {
            val remaining = serverCall { api -> api.leaveGroup(group.id).let { api.myGroups() } } ?: return@launch
            groups = remaining
            select(null)
          }
        }
        .setNegativeButton(R.string.group_stay, null)
        .show()
  }

  /** Runs a server call off the main thread; on failure shows the server's sentence and returns null. */
  private suspend fun <T> serverCall(block: (TrailkeepApi) -> T): T? {
    val api = api() ?: return null
    return withContext(Dispatchers.IO) { runCatching { block(api) } }
        .onFailure {
          MaterialAlertDialogBuilder(activity)
              .setMessage(if (it is IOException) it.message else activity.getString(R.string.invite_failed))
              .setPositiveButton(R.string.invite_done, null)
              .show()
        }
        .getOrNull()
  }

  companion object {
    private const val KEY_GROUP = "selected_group"
    private const val NONE = -1L
    private const val MENU_EVERYONE = 1
    private const val MENU_NEW = 2
    private const val MENU_LEAVE = 3
    private const val MENU_SCAN = 4
    private const val MENU_GROUP_BASE = 100
  }
}
