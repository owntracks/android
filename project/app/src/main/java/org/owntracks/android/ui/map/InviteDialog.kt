package org.owntracks.android.ui.map

import android.content.Intent
import android.graphics.Color
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.createBitmap
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.owntracks.android.R
import org.owntracks.android.net.trailkeep.TrailkeepApi
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode

/**
 * "Invite someone": asks the Trailkeep server for a one-time invite link (signing in with this
 * phone's own username and password), then shows it as a QR code with a Share button.
 */
object InviteDialog {
  fun show(activity: AppCompatActivity, preferences: Preferences, groupId: Long? = null) {
    if (preferences.mode != ConnectionMode.HTTP || preferences.url.isBlank()) {
      MaterialAlertDialogBuilder(activity)
          .setTitle(R.string.invite_title)
          .setMessage(R.string.invite_needs_http)
          .setPositiveButton(R.string.invite_done, null)
          .show()
      return
    }
    val waiting =
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.invite_title)
            .setMessage(R.string.invite_making)
            .show()
    activity.lifecycleScope.launch {
      val result =
          withContext(Dispatchers.IO) {
            runCatching {
              TrailkeepApi(OkHttpClient(), preferences.url, preferences.username, preferences.password)
                  .createInvite(groupId)
            }
          }
      waiting.dismiss()
      result
          .onSuccess { showQr(activity, it) }
          .onFailure {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.invite_title)
                .setMessage(it.message ?: activity.getString(R.string.invite_failed))
                .setPositiveButton(R.string.invite_done, null)
                .show()
          }
    }
  }

  private fun showQr(activity: AppCompatActivity, url: String) {
    val density = activity.resources.displayMetrics.density
    val size = (240 * density).toInt()
    val matrix =
        QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
    val qr = createBitmap(size, size).apply { setPixels(pixels, 0, size, 0, 0, size, size) }

    val pad = (24 * density).toInt()
    val content =
        LinearLayout(activity).apply {
          orientation = LinearLayout.VERTICAL
          setPadding(pad, pad / 2, pad, 0)
          addView(
              TextView(activity).apply {
                setText(R.string.invite_explainer)
                setTextAppearance(R.style.TkMeta)
              },
          )
          addView(
              ImageView(activity).apply {
                setImageBitmap(qr)
                setBackgroundColor(Color.WHITE) // black on white even in dark mode, for every camera
                contentDescription = activity.getString(R.string.invite_qr_description)
                setPadding(pad / 3, pad / 3, pad / 3, pad / 3)
              },
              LinearLayout.LayoutParams(size + pad, size + pad).apply {
                topMargin = pad / 2
                gravity = android.view.Gravity.CENTER_HORIZONTAL
              },
          )
        }
    MaterialAlertDialogBuilder(activity)
        .setTitle(R.string.invite_title)
        .setView(content)
        .setPositiveButton(R.string.invite_share) { _, _ ->
          activity.startActivity(
              Intent.createChooser(
                  Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, activity.getString(R.string.invite_share_text, url))
                  },
                  activity.getString(R.string.invite_title),
              ),
          )
        }
        .setNegativeButton(R.string.invite_done, null)
        .show()
  }
}
