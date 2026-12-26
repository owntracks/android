package org.owntracks.android.ui.mixins

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.drawerlayout.widget.DrawerLayout

/**
 * Mixin interface for handling edge-to-edge window insets on activities with drawer navigation.
 * Provides default implementation for applying system bar insets to the appbar.
 */
interface AppBarInsetHandler {

  /**
   * Applies window insets to the appbar for edge-to-edge display. The drawer sheet, being Compose,
   * insets itself.
   *
   * @param drawerLayout The root drawer layout
   * @param appBarView The app bar view to receive top insets (must be an AppBarLayout)
   */
  fun AppCompatActivity.applyAppBarEdgeToEdgeInsets(
      drawerLayout: DrawerLayout,
      appBarView: View,
  ) {
    val appBarBasePaddingLeft = appBarView.paddingLeft
    val appBarBasePaddingTop = appBarView.paddingTop
    val appBarBasePaddingRight = appBarView.paddingRight
    val appBarBasePaddingBottom = appBarView.paddingBottom

    ViewCompat.setOnApplyWindowInsetsListener(drawerLayout) { _, windowInsets ->
      val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())

      appBarView.updatePadding(
          left = appBarBasePaddingLeft + insets.left,
          top = appBarBasePaddingTop + insets.top,
          right = appBarBasePaddingRight + insets.right,
          bottom = appBarBasePaddingBottom,
      )

      windowInsets
    }
  }

  /** Default implementation that can be used by activities */
  class Impl : AppBarInsetHandler
}
