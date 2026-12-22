package org.owntracks.android.ui.map

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.fragment.app.activityViewModels
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import org.owntracks.android.R
import org.owntracks.android.databinding.ModeBottomSheetDialogBinding
import org.owntracks.android.preferences.types.MonitoringMode

class MonitoringModeBottomSheetDialog : BottomSheetDialogFragment() {
  private val viewModel: MapViewModel by activityViewModels()
  private lateinit var binding: ModeBottomSheetDialogBinding

  override fun onCreateView(
      inflater: LayoutInflater,
      container: ViewGroup?,
      savedInstanceState: Bundle?,
  ): View {
    binding = ModeBottomSheetDialogBinding.inflate(inflater, container, false)
    val current = viewModel.currentMonitoringMode.value
    val subModeButtons =
        mapOf(
            binding.buttonTrackingSignificantChanges to MonitoringMode.SignificantChanges,
            binding.buttonTrackingEvery15Minutes to MonitoringMode.Every15Minutes,
            binding.buttonTrackingPaused to MonitoringMode.Paused,
        )
    fun select(mode: MonitoringMode) {
      viewModel.setMonitoringMode(mode)
      dismiss()
    }
    binding.rowTrackingAuto.setOnClickListener { select(MonitoringMode.Auto) }
    binding.rowTrackingManual.setOnClickListener { select(MonitoringMode.Manual) }
    // Keeps the current sub-mode if already in Battery saver
    binding.rowTrackingBatterySaver.setOnClickListener {
      select(if (current.isBatterySaver) current else MonitoringMode.SignificantChanges)
    }
    subModeButtons.forEach { (button, mode) -> button.setOnClickListener { select(mode) } }

    when {
      current == MonitoringMode.Auto -> binding.fabTrackingAuto
      current == MonitoringMode.Manual -> binding.fabTrackingManual
      else -> binding.fabTrackingBatterySaver
    }.showAsSelected()
    subModeButtons.entries
        .firstOrNull { it.value == current }
        ?.key
        ?.let { binding.batterySaverSubModes.check(it.id) }
    return insetAwareMapBottomSheetContent(binding.root)
  }
}

/** Short label for the toolbar and the ongoing notification */
@get:StringRes
val MonitoringMode.labelRes: Int
  get() =
      when (this) {
        MonitoringMode.Auto -> R.string.trackingAuto
        MonitoringMode.Manual -> R.string.trackingManual
        MonitoringMode.SignificantChanges -> R.string.trackingLabelSignificantChanges
        MonitoringMode.Every15Minutes -> R.string.trackingLabelEvery15Minutes
        MonitoringMode.Paused -> R.string.trackingLabelPaused
      }
