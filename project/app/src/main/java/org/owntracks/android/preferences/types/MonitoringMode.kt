package org.owntracks.android.preferences.types

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/**
 * Trailkeep tracking modes. Stored under the OwnTracks `monitoring` key with the OwnTracks ints, so
 * existing installs migrate in place: Move(2) is now [Auto], Significant(1) is Battery saver
 * [SignificantChanges], Quiet(-1) is Battery saver [Paused], Manual(0) stays [Manual].
 * [Every15Minutes] is new and never sent on the wire (see [legacy]).
 */
@Serializable(with = MonitoringMode.MonitoringModeSerializer::class)
enum class MonitoringMode(val value: Int) {
  Paused(-1),
  Manual(0),
  SignificantChanges(1),
  Auto(2),
  Every15Minutes(3);

  val isBatterySaver: Boolean
    get() = this == SignificantChanges || this == Every15Minutes || this == Paused

  /** Closest mode stock OwnTracks clients understand in the `m` field (-1..2). */
  val legacy: MonitoringMode
    get() = if (this == Every15Minutes) SignificantChanges else this

  fun next(): MonitoringMode =
      when (this) {
        Auto -> SignificantChanges
        SignificantChanges -> Every15Minutes
        Every15Minutes -> Paused
        Paused -> Manual
        Manual -> Auto
      }

  companion object {
    // Names OwnTracks configs may still carry
    private val legacyNames =
        mapOf("quiet" to Paused, "significant" to SignificantChanges, "move" to Auto)

    @JvmStatic
    @FromConfiguration
    fun getByValue(value: Int): MonitoringMode = entries.firstOrNull { it.value == value } ?: Auto

    @JvmStatic
    @FromConfiguration
    fun getByValue(value: String): MonitoringMode =
        value.toIntOrNull()?.run(::getByValue)
            ?: entries.firstOrNull { it.name.equals(value, true) }
            ?: legacyNames[value.lowercase()]
            ?: Auto
  }

  object MonitoringModeSerializer :
      KSerializer<MonitoringMode> by intValueEnumSerializer(
          "MonitoringMode",
          entries,
          { it.value },
          Auto,
      )
}
